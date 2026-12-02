package io.github.itsmykairos.sunset4j.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.tuple;

import io.github.itsmykairos.sunset4j.core.UsageCounter.CallerUsage;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.TimeUnit;
import org.junit.jupiter.api.Test;

class UsageCounterTest {

    private static final Instant T0 = Instant.parse("2026-12-01T09:00:00Z");
    private static final SunsetPolicy POLICY = SunsetPolicy.parse("2027-03-01", "", "", "");
    private static final SunsetEndpoint USERS = new SunsetEndpoint("GET /v1/users/{id}", POLICY);
    private static final SunsetEndpoint ORDERS = new SunsetEndpoint("GET /v1/orders", POLICY);

    private final UsageCounter counter = new UsageCounter(1000, 10_000);

    @Test
    void countsPerCallerBusiestFirst() {
        counter.record(USERS, "mobile", Outcome.SERVED, T0);
        counter.record(USERS, "billing", Outcome.SERVED, T0);
        counter.record(USERS, "billing", Outcome.GONE, T0.plusSeconds(5));
        counter.record(USERS, "billing", Outcome.BROWNOUT, T0.plusSeconds(3));

        assertThat(counter.usage(USERS)).containsExactly(
                new CallerUsage("billing", 3, 2, T0, T0.plusSeconds(5)),
                new CallerUsage("mobile", 1, 0, T0, T0));
        assertThat(counter.usage(ORDERS)).isEmpty();
    }

    @Test
    void groupsCallersBeyondTheEndpointCap() {
        UsageCounter capped = new UsageCounter(2, 100);
        for (String caller : List.of("a", "b", "c", "d", "a", CallerId.UNKNOWN)) {
            capped.record(USERS, caller, Outcome.SERVED, T0);
        }
        capped.record(ORDERS, "c", Outcome.SERVED, T0);

        assertThat(capped.usage(USERS)).extracting(CallerUsage::caller, CallerUsage::calls).containsExactlyInAnyOrder(
                tuple("a", 2L), tuple("b", 1L), tuple("other", 2L), tuple("unknown", 1L));
        assertThat(capped.usage(ORDERS)).extracting(CallerUsage::caller).containsExactly("c");
    }

    @Test
    void groupsCallersBeyondTheGlobalCap() {
        UsageCounter capped = new UsageCounter(10, 1);
        capped.record(USERS, "a", Outcome.SERVED, T0);
        capped.record(ORDERS, "a", Outcome.SERVED, T0);
        assertThat(capped.usage(ORDERS)).extracting(CallerUsage::caller).containsExactly("other");
    }

    @Test
    void rejectsUselessCaps() {
        assertThatThrownBy(() -> new UsageCounter(0, 1)).isInstanceOf(IllegalArgumentException.class);
        assertThatThrownBy(() -> new UsageCounter(1, 0)).isInstanceOf(IllegalArgumentException.class);
    }

    @Test
    void eachCursorSeesEachCallOnce() {
        UsageCounter.Cursor first = counter.newCursor();
        UsageCounter.Cursor second = counter.newCursor();
        counter.record(USERS, "a", Outcome.SERVED, T0);
        counter.record(USERS, "a", Outcome.SERVED, T0);

        assertThat(drain(first)).containsExactly(
                new UsageEvent("GET /v1/users/{id}", "a", POLICY.sunset(), Outcome.SERVED, 2, T0));
        assertThat(drain(first)).isEmpty();

        counter.record(USERS, "a", Outcome.SERVED, T0);
        assertThat(drain(first)).extracting(UsageEvent::count).containsExactly(1L);
        assertThat(drain(second)).extracting(UsageEvent::count).containsExactly(3L);
    }

    @Test
    void redeliversFailedEvents() {
        UsageCounter.Cursor cursor = counter.newCursor();
        counter.record(USERS, "a", Outcome.SERVED, T0);
        assertThat(cursor.flush(event -> {
            throw new IllegalStateException("down");
        })).hasSize(1);

        counter.record(USERS, "a", Outcome.SERVED, T0);
        assertThat(drain(cursor)).extracting(UsageEvent::count).containsExactly(2L);
    }

    @Test
    void stopsCallingASinkThatIsDown() {
        for (int i = 0; i < 50; i++) {
            counter.record(USERS, "caller-" + i, Outcome.SERVED, T0);
        }
        assertThat(counter.newCursor().flush(event -> {
            throw new IllegalStateException("down");
        })).hasSize(10);
    }

    @Test
    void losesNothingUnderConcurrency() throws Exception {
        UsageCounter capped = new UsageCounter(5, 100);
        ExecutorService pool = Executors.newFixedThreadPool(8);
        for (int t = 0; t < 8; t++) {
            pool.execute(() -> {
                for (int i = 0; i < 10_000; i++) {
                    capped.record(USERS, "caller-" + i % 20, Outcome.SERVED, T0);
                }
            });
        }
        pool.shutdown();
        assertThat(pool.awaitTermination(30, TimeUnit.SECONDS)).isTrue();

        List<CallerUsage> usage = capped.usage(USERS);
        assertThat(usage).hasSize(6);
        assertThat(usage.stream().mapToLong(CallerUsage::calls).sum()).isEqualTo(80_000);
    }

    private static List<UsageEvent> drain(UsageCounter.Cursor cursor) {
        List<UsageEvent> events = new ArrayList<>();
        assertThat(cursor.flush(events::add)).isEmpty();
        return events;
    }
}
