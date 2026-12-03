package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.SunsetPolicy;
import io.github.kairostools.sunset4j.core.UsageCounter;
import io.github.kairostools.sunset4j.core.UsageCounter.CallerUsage;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.context.SmartLifecycle;

/** Logs which endpoints are close to their sunset date at startup, and once a day also who still calls them. */
class DailySummary implements SmartLifecycle {

    private static final Logger log = LoggerFactory.getLogger("sunset4j");
    private static final Duration DAY = Duration.ofDays(1);
    private static final int MAX_CALLERS = 10;

    private final SunsetRegistry registry;
    private final UsageCounter counter;
    private final Brownouts brownouts;
    private final FailureLog failures;
    private final Clock clock;
    private final Duration nudge;
    private ScheduledExecutorService executor;

    DailySummary(SunsetRegistry registry, UsageCounter counter, Brownouts brownouts, FailureLog failures, Clock clock,
            Duration nudge) {
        this.registry = registry;
        this.counter = counter;
        this.brownouts = brownouts;
        this.failures = failures;
        this.clock = clock;
        this.nudge = nudge;
    }

    @Override
    public synchronized void start() {
        if (executor == null && !registry.endpoints().isEmpty()) {
            log(false);
            executor = Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "sunset4j-summary");
                thread.setDaemon(true);
                return thread;
            });
            executor.scheduleWithFixedDelay(() -> log(true), DAY.toMillis(), DAY.toMillis(), TimeUnit.MILLISECONDS);
        }
    }

    @Override
    public synchronized void stop() {
        if (executor != null) {
            executor.shutdownNow();
            executor = null;
        }
    }

    @Override
    public synchronized boolean isRunning() {
        return executor != null;
    }

    /** @param withCallers false at startup, when nobody has had a chance to call yet */
    void log(boolean withCallers) {
        try {
            Instant now = clock.instant();
            for (RetiringEndpoint endpoint : registry.endpoints()) {
                if (now.isBefore(brownouts.start(endpoint.policy()).minus(nudge))) {
                    continue;
                }
                String dates = endpoint.endpoint().route() + describe(endpoint.policy(), now);
                if (!withCallers) {
                    log.info("{}", dates);
                    continue;
                }
                List<CallerUsage> active = counter.usage(endpoint.endpoint()).stream()
                        .filter(usage -> !usage.lastSeen().isBefore(now.minus(DAY))).toList();
                if (active.isEmpty()) {
                    log.info("{} No calls to this instance in the last 24 hours.", dates);
                } else {
                    log.warn("{} Called on this instance in the last 24 hours by {}.", dates, names(active));
                }
            }
        } catch (RuntimeException | LinkageError e) {
            failures.add("log the daily summary", e);
        }
    }

    private String describe(SunsetPolicy policy, Instant now) {
        long days = policy.daysLeft(now);
        if (days <= 0) {
            return " reached its sunset date " + policy.sunset() + (days == 0 ? " today." : ".");
        }
        String text = " sunsets on " + policy.sunset() + (days == 1 ? " (1 day)." : " (" + days + " days).");
        Instant start = brownouts.start(policy);
        if (brownouts.isEnabled() && now.isBefore(start)) {
            text += " Brownouts (" + brownouts.mode() + ") start on " + LocalDate.ofInstant(start, ZoneOffset.UTC) + ".";
        }
        return text;
    }

    private static String names(List<CallerUsage> active) {
        String names = active.stream().limit(MAX_CALLERS).map(CallerUsage::caller).collect(Collectors.joining(", "));
        return active.size() > MAX_CALLERS ? names + " and " + (active.size() - MAX_CALLERS) + " more" : names;
    }
}
