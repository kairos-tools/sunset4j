package io.github.kairostools.sunset4j.core;

import java.time.Duration;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Map;
import java.util.TreeMap;

/**
 * Decides which calls fail on purpose before the sunset date.
 *
 * <p>Time is cut into windows of equal length. In each window a caller is either refused every time or never, so a
 * caller sees a short, clear outage instead of scattered errors that retries would hide. The decision depends only on
 * the route, the caller and the window, so every instance decides the same without talking to the others.
 */
public final class BrownoutSchedule {

    private final TreeMap<Duration, Double> steps;
    private final Duration window;

    /**
     * @param steps how long before the sunset date each step begins, and the share of windows (0 to 1) a caller is
     *     refused in from then on; shares may not fall as the date comes closer
     * @param window length of one window
     * @throws IllegalArgumentException if a value makes no sense
     */
    public BrownoutSchedule(Map<Duration, Double> steps, Duration window) {
        if (steps.isEmpty()) {
            throw new IllegalArgumentException("a brownout schedule needs at least one step");
        }
        if (window.toMillis() < 1) {
            throw new IllegalArgumentException("the brownout window must be at least 1ms but is " + window);
        }
        this.steps = new TreeMap<>(steps);
        this.window = window;
        double later = 1;
        for (Map.Entry<Duration, Double> step : this.steps.entrySet()) {
            double share = step.getValue();
            if (step.getKey().isNegative() || step.getKey().isZero()) {
                throw new IllegalArgumentException("brownout step " + step.getKey() + " must be longer than zero");
            }
            if (!(share >= 0 && share <= 1)) {
                throw new IllegalArgumentException("brownout share " + share + " is not between 0 and 1");
            }
            if (share > later) {
                throw new IllegalArgumentException("brownout share " + share + " at " + step.getKey()
                        + " before sunset is higher than the " + later + " that follows it");
            }
            later = share;
        }
    }

    /** When the first step begins for an endpoint: never before its deprecation date. */
    public Instant start(SunsetPolicy policy) {
        Instant start = policy.sunsetInstant().minus(steps.lastKey());
        if (policy.deprecatedSince() == null) {
            return start;
        }
        Instant deprecated = policy.deprecatedSince().atStartOfDay(ZoneOffset.UTC).toInstant();
        return deprecated.isAfter(start) ? deprecated : start;
    }

    /** Share of windows in which a caller is refused right now. Zero before the first step and after the sunset. */
    public double share(SunsetPolicy policy, Instant now) {
        if (policy.isPastSunset(now) || now.isBefore(start(policy))) {
            return 0;
        }
        Map.Entry<Duration, Double> step = steps.ceilingEntry(Duration.between(now, policy.sunsetInstant()));
        return step == null ? 0 : step.getValue();
    }

    /** Whether a caller is refused in the current window. */
    public boolean isBrownedOut(SunsetEndpoint endpoint, String caller, Instant now) {
        double share = share(endpoint.policy(), now);
        return share > 0 && position(endpoint.route(), caller, windowIndex(now)) < share;
    }

    /** When the current window ends. */
    public Instant windowEnd(Instant now) {
        return Instant.ofEpochMilli((windowIndex(now) + 1) * window.toMillis());
    }

    private long windowIndex(Instant now) {
        return Math.floorDiv(now.toEpochMilli(), window.toMillis());
    }

    /**
     * An evenly spread number from 0 (inclusive) to 1 (exclusive). Instances of different versions may run side by
     * side, so changing this would make them disagree during a rollout.
     */
    private static double position(String route, String caller, long window) {
        long hash = 0xcbf29ce484222325L;
        hash = fnv1a(hash, route);
        hash = fnv1a(hash, "\n");
        hash = fnv1a(hash, caller);
        return (mix(mix(hash) + window) >>> 11) * 0x1.0p-53;
    }

    private static long fnv1a(long hash, String text) {
        for (int i = 0; i < text.length(); i++) {
            hash = (hash ^ text.charAt(i)) * 0x100000001b3L;
        }
        return hash;
    }

    /** The finalizer of SplitMix64, which spreads neighbouring inputs across the whole range. */
    private static long mix(long value) {
        value += 0x9e3779b97f4a7c15L;
        value = (value ^ (value >>> 30)) * 0xbf58476d1ce4e5b9L;
        value = (value ^ (value >>> 27)) * 0x94d049bb133111ebL;
        return value ^ (value >>> 31);
    }
}
