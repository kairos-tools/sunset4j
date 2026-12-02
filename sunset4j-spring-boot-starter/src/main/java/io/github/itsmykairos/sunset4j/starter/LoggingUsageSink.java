package io.github.itsmykairos.sunset4j.starter;

import io.github.itsmykairos.sunset4j.core.UsageEvent;
import io.github.itsmykairos.sunset4j.core.UsageSink;
import java.net.InetAddress;
import java.net.UnknownHostException;
import java.time.Clock;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.temporal.ChronoUnit;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Writes each event as one line of JSON to the {@code sunset4j.usage} logger. */
final class LoggingUsageSink implements UsageSink {

    private static final Logger log = LoggerFactory.getLogger("sunset4j.usage");

    private final Clock clock;
    private String instance;

    LoggingUsageSink(String instance, Clock clock) {
        this.instance = instance;
        this.clock = clock;
    }

    @Override
    public void accept(UsageEvent event) {
        Map<String, Object> line = new LinkedHashMap<>();
        line.put("event", "sunset4j.usage");
        line.put("route", event.endpoint());
        line.put("caller", event.caller());
        line.put("calls", event.count());
        line.put("outcome", event.outcome().name().toLowerCase(Locale.ROOT));
        line.put("sunset", event.sunsetDate());
        line.put("daysLeft", ChronoUnit.DAYS.between(
                LocalDate.ofInstant(clock.instant(), ZoneOffset.UTC), event.sunsetDate()));
        line.put("instance", instance());
        log.info("{}", Json.object(line));
    }

    /** Looked up on first use, on the sink's thread, because it can be slow. */
    private String instance() {
        if (instance == null || instance.isBlank()) {
            instance = System.getenv("HOSTNAME");
            if (instance == null || instance.isBlank()) {
                try {
                    instance = InetAddress.getLocalHost().getHostName();
                } catch (UnknownHostException e) {
                    instance = "unknown";
                }
            }
        }
        return instance;
    }
}
