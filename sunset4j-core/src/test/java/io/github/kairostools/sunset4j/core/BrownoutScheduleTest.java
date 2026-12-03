package io.github.kairostools.sunset4j.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.time.Duration;
import java.time.Instant;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;

class BrownoutScheduleTest {

    private static final Duration WINDOW = Duration.ofMinutes(5);
    private static final Map<Duration, Double> STEPS =
            Map.of(Duration.ofDays(30), 0.01, Duration.ofDays(14), 0.05, Duration.ofDays(7), 0.25);

    private final BrownoutSchedule schedule = new BrownoutSchedule(STEPS, WINDOW);
    private final SunsetEndpoint endpoint = endpoint("GET /v1/users/{id}", "2026-12-01");

    @ParameterizedTest
    @CsvSource({
            "2027-01-29T23:59:59.999Z, 0",
            "2027-01-30T00:00:00Z, 0.01",
            "2027-02-14T23:59:59.999Z, 0.01",
            "2027-02-15T00:00:00Z, 0.05",
            "2027-02-21T23:59:59.999Z, 0.05",
            "2027-02-22T00:00:00Z, 0.25",
            "2027-02-28T23:59:59.999Z, 0.25",
            "2027-03-01T00:00:00Z, 0",
    })
    void shareRisesTowardsTheSunsetDate(Instant now, double share) {
        assertThat(schedule.share(endpoint.policy(), now)).isEqualTo(share);
    }

    @Test
    void neverStartsBeforeTheDeprecationDate() {
        SunsetPolicy late = endpoint("GET /late", "2027-02-20").policy();
        assertThat(schedule.start(late)).isEqualTo("2027-02-20T00:00:00Z");
        assertThat(schedule.share(late, Instant.parse("2027-02-19T23:59:59Z"))).isZero();
        assertThat(schedule.share(late, Instant.parse("2027-02-20T00:00:00Z"))).isEqualTo(0.05);
        assertThat(schedule.start(endpoint("GET /undated", null).policy())).isEqualTo("2027-01-30T00:00:00Z");
    }

    @Test
    void decidesOncePerCallerAndWindow() {
        BrownoutSchedule otherInstance = new BrownoutSchedule(STEPS, WINDOW);
        Instant window = Instant.parse("2027-02-22T00:00:00Z");
        for (int w = 0; w < 200; w++, window = window.plus(WINDOW)) {
            boolean first = schedule.isBrownedOut(endpoint, "billing-svc", window);
            assertThat(schedule.windowEnd(window)).isEqualTo(window.plus(WINDOW));
            for (Duration offset : new Duration[] {Duration.ofSeconds(1), Duration.ofSeconds(150), WINDOW.minusMillis(1)}) {
                assertThat(otherInstance.isBrownedOut(endpoint, "billing-svc", window.plus(offset))).isEqualTo(first);
            }
        }
    }

    @ParameterizedTest
    @CsvSource({"2027-01-30T00:00:00Z, 14, 0.01", "2027-02-15T00:00:00Z, 6, 0.05", "2027-02-22T00:00:00Z, 6, 0.25"})
    void refusesTheConfiguredShare(Instant from, int days, double share) {
        int windows = days * 288;
        int refused = 0;
        for (int caller = 0; caller < 100; caller++) {
            for (int w = 0; w < windows; w++) {
                refused += schedule.isBrownedOut(endpoint, "svc-" + caller, from.plus(WINDOW.multipliedBy(w))) ? 1 : 0;
            }
        }
        assertThat(refused / (100.0 * windows)).isCloseTo(share, within(share * 0.1));
    }

    @Test
    void callersAndRoutesAreRefusedAtDifferentTimes() {
        SunsetEndpoint other = endpoint("GET /v1/orders/{id}", null);
        int both = 0;
        int bothRoutes = 0;
        for (int w = 0; w < 1700; w++) {
            Instant now = Instant.parse("2027-02-22T00:00:00Z").plus(WINDOW.multipliedBy(w));
            boolean refused = schedule.isBrownedOut(endpoint, "billing-svc", now);
            both += refused && schedule.isBrownedOut(endpoint, "billing-svd", now) ? 1 : 0;
            bothRoutes += refused && schedule.isBrownedOut(other, "billing-svc", now) ? 1 : 0;
        }
        // Independent decisions at 25% coincide in about 6% of windows.
        assertThat(both / 1700.0).isCloseTo(0.0625, within(0.03));
        assertThat(bothRoutes / 1700.0).isCloseTo(0.0625, within(0.03));
    }

    @Test
    void shareOfOneRefusesEveryone() {
        BrownoutSchedule all = new BrownoutSchedule(Map.of(Duration.ofDays(1), 1.0), WINDOW);
        for (int i = 0; i < 1000; i++) {
            assertThat(all.isBrownedOut(endpoint, "svc-" + i, Instant.parse("2027-02-28T12:00:00Z"))).isTrue();
        }
    }

    @Test
    void decisionsStayTheSameAcrossReleases() {
        StringBuilder pattern = new StringBuilder();
        for (int w = 0; w < 24; w++) {
            Instant now = Instant.parse("2027-02-22T00:00:00Z").plus(WINDOW.multipliedBy(w));
            pattern.append(schedule.isBrownedOut(endpoint, "billing-svc", now) ? 'x' : '.');
        }
        assertThat(pattern).hasToString("..x..xx.x..xx....x......");
    }

    @Test
    void rejectsImpossibleSchedules() {
        assertInvalid(Map.of(), WINDOW, "at least one step");
        assertInvalid(STEPS, Duration.ZERO, "window must be at least 1ms");
        assertInvalid(Map.of(Duration.ZERO, 0.5), WINDOW, "must be longer than zero");
        assertInvalid(Map.of(Duration.ofDays(1), 25.0), WINDOW, "25.0 is not between 0 and 1");
        assertInvalid(Map.of(Duration.ofDays(1), Double.NaN), WINDOW, "NaN is not between 0 and 1");
        assertInvalid(Map.of(Duration.ofDays(30), 0.5, Duration.ofDays(7), 0.1), WINDOW, "higher than the 0.1 that follows");
    }

    private static void assertInvalid(Map<Duration, Double> steps, Duration window, String message) {
        assertThatThrownBy(() -> new BrownoutSchedule(steps, window))
                .isInstanceOf(IllegalArgumentException.class).hasMessageContaining(message);
    }

    private static SunsetEndpoint endpoint(String route, String since) {
        return new SunsetEndpoint(route, SunsetPolicy.parse("2027-03-01", since, null, null));
    }
}
