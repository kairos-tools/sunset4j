package io.github.itsmykairos.sunset4j.core;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.time.Instant;
import java.time.LocalDate;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;

class SunsetPolicyTest {

    private final SunsetPolicy policy = SunsetPolicy.parse("2027-03-01", "2026-12-01", "/v2/users/{id}", "https://docs.example.com/m");

    @Test
    void treatsBlankOptionalValuesAsAbsent() {
        assertThat(SunsetPolicy.parse("2027-03-01", "", " ", null))
                .isEqualTo(new SunsetPolicy(LocalDate.of(2027, 3, 1), null, null, null));
    }

    @Test
    void isGoneFromMidnightUtc() {
        assertThat(policy.isPastSunset(Instant.parse("2027-02-28T23:59:59.999Z"))).isFalse();
        assertThat(policy.isPastSunset(Instant.parse("2027-03-01T00:00:00Z"))).isTrue();
    }

    @Test
    void countsCalendarDaysLeft() {
        assertThat(policy.daysLeft(Instant.parse("2026-12-01T21:58:04Z"))).isEqualTo(90);
        assertThat(policy.daysLeft(Instant.parse("2027-03-01T12:00:00Z"))).isZero();
        assertThat(policy.daysLeft(Instant.parse("2027-03-03T12:00:00Z"))).isEqualTo(-2);
    }

    @Test
    void rejectsSunsetBeforeDeprecation() {
        assertThatThrownBy(() -> SunsetPolicy.parse("2026-11-30", "2026-12-01", "", ""))
                .isInstanceOf(InvalidSunsetException.class)
                .hasMessage("sunset date 2026-11-30 is before deprecation date 2026-12-01");
    }

    @Test
    void allowsSunsetOnTheDeprecationDay() {
        assertThat(SunsetPolicy.parse("2026-12-01", "2026-12-01", "", "").sunset()).isEqualTo("2026-12-01");
    }

    @Test
    void rejectsBadDates() {
        assertThatThrownBy(() -> SunsetPolicy.parse("2027-02-30", "", "", ""))
                .hasMessage("sunset date '2027-02-30' is not a valid yyyy-MM-dd date");
        assertThatThrownBy(() -> SunsetPolicy.parse("2027-03-01", "soon", "", ""))
                .hasMessage("deprecation date 'soon' is not a valid yyyy-MM-dd date");
        assertThatThrownBy(() -> SunsetPolicy.parse(" ", "", "", "")).hasMessage("sunset date is missing");
    }

    @ParameterizedTest
    @ValueSource(strings = {"v2/users", "//evil.example.com/x", "/v2/a b", "/v2>; rel=\"x\"", "ftp://example.com/x", "/v2\r\nX: y"})
    void rejectsBadReplacements(String replacement) {
        assertThatThrownBy(() -> SunsetPolicy.parse("2027-03-01", "", replacement, ""))
                .isInstanceOf(InvalidSunsetException.class).hasMessageContaining("replacement");
    }

    @ParameterizedTest
    @ValueSource(strings = {"/v2/users/{id}", "https://new.example.com/users/{id}?full=true", "/"})
    void acceptsPathsAndUrlsAsReplacement(String replacement) {
        assertThat(SunsetPolicy.parse("2027-03-01", "", replacement, "").replacement()).isEqualTo(replacement);
    }

    @ParameterizedTest
    @ValueSource(strings = {"/guide", "docs.example.com", "https://", "mailto:a@example.com"})
    void rejectsBadDocs(String docs) {
        assertThatThrownBy(() -> SunsetPolicy.parse("2027-03-01", "", "", docs))
                .isInstanceOf(InvalidSunsetException.class).hasMessageContaining("docs");
    }
}
