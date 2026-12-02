package io.github.itsmykairos.sunset4j.core;

import java.time.Instant;
import java.time.LocalDate;

/**
 * How often one caller called one deprecated endpoint on this instance since the previous event.
 *
 * @param endpoint HTTP method and path pattern, for example {@code GET /v1/users/{id}}
 * @param caller the caller, {@link CallerId#UNKNOWN} or {@link CallerId#OTHER}
 * @param sunsetDate the endpoint's sunset date
 * @param outcome what happened to these calls
 * @param count number of calls, always positive
 * @param lastSeen when this caller last called the endpoint
 */
public record UsageEvent(
        String endpoint, String caller, LocalDate sunsetDate, Outcome outcome, long count, Instant lastSeen) {
}
