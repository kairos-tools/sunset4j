package io.github.kairostools.sunset4j.client;

import java.net.URI;
import java.time.Clock;
import java.time.DateTimeException;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.time.temporal.ChronoUnit;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;

/**
 * Logs a warning when a response announces a deprecation, at most once per endpoint and interval. It understands any
 * server that sends {@code Deprecation} or {@code Sunset}, not only Sunset4j.
 */
public class DeprecationWarner {

    private static final Logger log = LoggerFactory.getLogger("sunset4j");

    private static final String ROUTE_HEADER = "Sunset4j-Route";
    private static final int MAX_ENDPOINTS = 1000;
    private static final int MAX_TEXT = 500;
    private static final Pattern VARIABLE_SEGMENT = Pattern.compile(
            "\\d+|[0-9a-fA-F]{8}-[0-9a-fA-F-]{27}|(?=[^/]*\\d)[A-Za-z0-9_-]{16,}|.*(@|%40).*");
    private static final Pattern CONTROL = Pattern.compile("[\\p{Cntrl}\\u2028\\u2029]");

    private final Clock clock;
    private final long intervalMillis;
    private final CallListener listener;
    private final Map<String, Long> lastWarned = new ConcurrentHashMap<>();

    public DeprecationWarner(Duration interval, Clock clock) {
        this(interval, clock, null);
    }

    /** @param listener told about every deprecated call, not only those that are logged; may be null */
    DeprecationWarner(Duration interval, Clock clock, CallListener listener) {
        this.listener = listener;
        this.intervalMillis = interval.toMillis();
        this.clock = clock;
    }

    /** Looks at one response. Never throws. */
    public void inspect(String method, URI uri, HttpHeaders headers) {
        try {
            String deprecation = headers.getFirst("Deprecation");
            String sunset = headers.getFirst("Sunset");
            if (deprecation == null && sunset == null) {
                return;
            }
            String path = path(uri, headers.getFirst(ROUTE_HEADER));
            if (isDue(uri.getHost() + ":" + uri.getPort() + " " + method + " " + path)) {
                log.warn("{}", message(method, uri, deprecation, sunset, String.join(",", headers.getValuesAsList("Link"))));
            }
            if (listener != null) {
                LocalDate date = sunset == null ? null : parseHttpDate(sunset);
                listener.onDeprecatedCall(
                        String.valueOf(uri.getHost()), method, path, date == null ? "unknown" : date.toString());
            }
        } catch (RuntimeException | LinkageError e) {
            log.debug("Could not read deprecation headers.", e);
        }
    }

    private String message(String method, URI uri, String deprecation, String sunset, String links) {
        StringBuilder message = new StringBuilder(method).append(' ').append(withoutSecrets(uri));
        LocalDate date = sunset == null ? null : parseHttpDate(sunset);
        if (deprecation != null) {
            message.append(" is deprecated");
        }
        if (date != null) {
            long days = ChronoUnit.DAYS.between(LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC), date);
            message.append(deprecation != null ? " and" : "")
                    .append(days > 0 ? " sunsets on " : " reached its sunset date ").append(date)
                    .append(days == 0 ? " (today)" : " (" + Math.abs(days) + (Math.abs(days) == 1 ? " day" : " days")
                            + (days < 0 ? " ago)" : ")"));
        } else if (deprecation == null) {
            message.append(" is going away");
        }
        message.append('.');
        String replacement = Links.find(links, "successor-version");
        if (replacement != null) {
            message.append(" Use ").append(replacement).append('.');
        }
        String docs = Links.find(links, "deprecation");
        if (docs == null) {
            docs = Links.find(links, "sunset");
        }
        if (docs != null) {
            message.append(" Guide: ").append(docs);
        }
        return CONTROL.matcher(message).replaceAll("_");
    }

    private boolean isDue(String key) {
        long now = clock.millis();
        Long last = lastWarned.get(key);
        if (last != null) {
            return now - last >= intervalMillis && lastWarned.replace(key, last, now);
        }
        if (lastWarned.size() >= MAX_ENDPOINTS) {
            lastWarned.values().removeIf(time -> now - time >= intervalMillis);
            if (lastWarned.size() >= MAX_ENDPOINTS) {
                return false;
            }
        }
        return lastWarned.putIfAbsent(key, now) == null;
    }

    /** The path pattern if the server names its route, otherwise the path with likely IDs and emails blanked out. */
    private static String path(URI uri, String route) {
        if (route != null && route.length() <= MAX_TEXT && route.indexOf(" /") > 0) {
            return route.substring(route.indexOf(' ') + 1);
        }
        StringBuilder path = new StringBuilder();
        for (String segment : String.valueOf(uri.getRawPath()).split("/")) {
            if (!segment.isEmpty()) {
                path.append('/').append(VARIABLE_SEGMENT.matcher(segment).matches() ? "{}" : segment);
            }
        }
        return path.isEmpty() ? "/" : path.substring(0, Math.min(path.length(), MAX_TEXT));
    }

    /** Drops credentials and the query string, which may hold personal data. */
    private static String withoutSecrets(URI uri) {
        String port = uri.getPort() < 0 ? "" : ":" + uri.getPort();
        return uri.getScheme() + "://" + uri.getHost() + port + uri.getRawPath();
    }

    private static LocalDate parseHttpDate(String value) {
        try {
            Instant instant = Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(value.trim()));
            return LocalDate.ofInstant(instant, ZoneOffset.UTC);
        } catch (DateTimeException e) {
            return null;
        }
    }

    /** Receives every deprecated call. */
    interface CallListener {

        /**
         * @param path path pattern with variables left out
         * @param sunset the date as {@code yyyy-MM-dd}, or {@code unknown}
         */
        void onDeprecatedCall(String host, String method, String path, String sunset);
    }
}
