package io.github.kairostools.sunset4j.core;

import java.net.URI;
import java.net.URISyntaxException;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeParseException;
import java.time.temporal.ChronoUnit;
import java.util.Objects;

/**
 * When an endpoint goes away and what replaces it. Dates mean midnight UTC at the start of that day.
 *
 * @param sunset the first day the endpoint is gone
 * @param deprecatedSince the day it was deprecated, or null if not declared
 * @param replacement path or absolute URL of the replacement, possibly with {@code {variables}}, or null
 * @param docs absolute URL of the migration guide, or null
 */
public record SunsetPolicy(LocalDate sunset, LocalDate deprecatedSince, String replacement, String docs) {

    public SunsetPolicy {
        Objects.requireNonNull(sunset, "sunset");
        if (deprecatedSince != null && sunset.isBefore(deprecatedSince)) {
            throw new InvalidSunsetException(
                    "sunset date " + sunset + " is before deprecation date " + deprecatedSince);
        }
        if (replacement != null) {
            checkReplacement(replacement);
        }
        if (docs != null && !isHttpUrl(docs)) {
            throw new InvalidSunsetException("docs '" + docs + "' is not an absolute http(s) URL");
        }
    }

    /**
     * Builds a policy from text, treating blank optional values as absent.
     *
     * @throws InvalidSunsetException if a value is missing or malformed
     */
    public static SunsetPolicy parse(String date, String deprecatedSince, String replacement, String docs) {
        String sunset = blankToNull(date);
        if (sunset == null) {
            throw new InvalidSunsetException("sunset date is missing");
        }
        String since = blankToNull(deprecatedSince);
        return new SunsetPolicy(
                parseDate("sunset date", sunset),
                since == null ? null : parseDate("deprecation date", since),
                blankToNull(replacement),
                blankToNull(docs));
    }

    /** The moment the endpoint is gone. */
    public Instant sunsetInstant() {
        return sunset.atStartOfDay(ZoneOffset.UTC).toInstant();
    }

    public boolean isPastSunset(Instant now) {
        return !now.isBefore(sunsetInstant());
    }

    /** Whole calendar days (UTC) until the sunset date; negative once it has passed. */
    public long daysLeft(Instant now) {
        return ChronoUnit.DAYS.between(LocalDate.ofInstant(now, ZoneOffset.UTC), sunset);
    }

    private static LocalDate parseDate(String what, String value) {
        try {
            return LocalDate.parse(value);
        } catch (DateTimeParseException e) {
            throw new InvalidSunsetException(what + " '" + value + "' is not a valid yyyy-MM-dd date");
        }
    }

    private static void checkReplacement(String replacement) {
        // Variables are not legal in a URI, so check it with a stand-in value.
        String sample = replacement.replaceAll("\\{[^{}/]+}", "x");
        boolean path = sample.startsWith("/") && !sample.startsWith("//") && parseUri(sample) != null;
        if (!path && !isHttpUrl(sample)) {
            throw new InvalidSunsetException(
                    "replacement '" + replacement + "' is neither a path starting with / nor an absolute http(s) URL");
        }
    }

    private static boolean isHttpUrl(String value) {
        URI uri = parseUri(value);
        return uri != null && uri.getHost() != null
                && ("http".equalsIgnoreCase(uri.getScheme()) || "https".equalsIgnoreCase(uri.getScheme()));
    }

    private static URI parseUri(String value) {
        try {
            return new URI(value);
        } catch (URISyntaxException e) {
            return null;
        }
    }

    private static String blankToNull(String value) {
        return value == null || value.isBlank() ? null : value.trim();
    }
}
