package io.github.kairostools.sunset4j.core;

import java.time.Instant;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.EnumMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.LongAdder;

/**
 * Counts calls per endpoint and caller in memory. Recording takes no locks for known callers and does no I/O. Once a
 * cap is reached, new callers are counted as {@link CallerId#OTHER}; callers already known keep their own count.
 */
public final class UsageCounter {

    private static final Outcome[] OUTCOMES = Outcome.values();
    private static final int MAX_CONSECUTIVE_FAILURES = 10;

    private final int maxCallersPerEndpoint;
    private final int maxPairs;
    private final AtomicInteger pairs = new AtomicInteger();
    private final Map<SunsetEndpoint, EndpointUsage> endpoints = new ConcurrentHashMap<>();

    public UsageCounter(int maxCallersPerEndpoint, int maxPairs) {
        if (maxCallersPerEndpoint < 1 || maxPairs < 1) {
            throw new IllegalArgumentException("caller caps must be at least 1");
        }
        this.maxCallersPerEndpoint = maxCallersPerEndpoint;
        this.maxPairs = maxPairs;
    }

    public void record(SunsetEndpoint endpoint, String caller, Outcome outcome, Instant now) {
        EndpointUsage usage = endpoints.get(endpoint);
        if (usage == null) {
            usage = endpoints.computeIfAbsent(endpoint, e -> new EndpointUsage());
        }
        usage.caller(caller, now.toEpochMilli()).add(outcome, now.toEpochMilli());
    }

    /** Usage of one endpoint since this counter was created, busiest caller first. */
    public List<CallerUsage> usage(SunsetEndpoint endpoint) {
        EndpointUsage usage = endpoints.get(endpoint);
        if (usage == null) {
            return List.of();
        }
        List<CallerUsage> result = new ArrayList<>();
        usage.callers.forEach((caller, tally) -> result.add(tally.snapshot(caller)));
        result.sort(Comparator.comparingLong(CallerUsage::calls).reversed().thenComparing(CallerUsage::caller));
        return result;
    }

    /** A new position from which one sink reads this counter. */
    public Cursor newCursor() {
        return new Cursor();
    }

    /**
     * One caller's use of one endpoint.
     *
     * @param calls all calls, whatever their outcome
     * @param refused calls that got a brownout or {@code 410} response
     */
    public record CallerUsage(String caller, long calls, long refused, Instant firstSeen, Instant lastSeen) {
    }

    /** Tracks what one sink has already been told. */
    public final class Cursor {

        private final Map<Tally, long[]> delivered = new IdentityHashMap<>();

        private Cursor() {
        }

        /**
         * Sends everything counted since the last flush. A failed event is kept for the next flush. After several
         * failures in a row the sink is assumed to be down and the rest waits too.
         *
         * @return the failures, empty if all events were delivered
         */
        public synchronized List<Exception> flush(UsageSink sink) {
            List<Exception> failures = new ArrayList<>();
            int consecutive = 0;
            for (Map.Entry<SunsetEndpoint, EndpointUsage> endpoint : endpoints.entrySet()) {
                for (Map.Entry<String, Tally> caller : endpoint.getValue().callers.entrySet()) {
                    Tally tally = caller.getValue();
                    long[] done = delivered.computeIfAbsent(tally, t -> new long[OUTCOMES.length]);
                    for (Outcome outcome : OUTCOMES) {
                        long total = tally.count(outcome);
                        long delta = total - done[outcome.ordinal()];
                        if (delta <= 0) {
                            continue;
                        }
                        try {
                            sink.accept(new UsageEvent(endpoint.getKey().route(), caller.getKey(),
                                    endpoint.getKey().policy().sunset(), outcome, delta,
                                    Instant.ofEpochMilli(tally.lastSeen.get())));
                            done[outcome.ordinal()] = total;
                            consecutive = 0;
                        } catch (Exception e) {
                            failures.add(e);
                            if (++consecutive >= MAX_CONSECUTIVE_FAILURES) {
                                return failures;
                            }
                        }
                    }
                }
            }
            return failures;
        }
    }

    private final class EndpointUsage {

        private final Map<String, Tally> callers = new ConcurrentHashMap<>();
        private final AtomicInteger named = new AtomicInteger();

        Tally caller(String caller, long now) {
            Tally known = callers.get(caller);
            if (known != null) {
                return known;
            }
            // "unknown" and "other" always have a place, so that no call goes uncounted.
            if (!caller.equals(CallerId.UNKNOWN) && !caller.equals(CallerId.OTHER)) {
                Tally added = callers.computeIfAbsent(caller, c -> reserve() ? new Tally(now) : null);
                if (added != null) {
                    return added;
                }
                caller = CallerId.OTHER;
            }
            return callers.computeIfAbsent(caller, c -> new Tally(now));
        }

        private boolean reserve() {
            if (!reserve(named, maxCallersPerEndpoint)) {
                return false;
            }
            if (!reserve(pairs, maxPairs)) {
                named.decrementAndGet();
                return false;
            }
            return true;
        }

        private static boolean reserve(AtomicInteger used, int max) {
            return used.getAndUpdate(n -> n < max ? n + 1 : n) < max;
        }
    }

    private static final class Tally {

        private final Map<Outcome, LongAdder> counts = new EnumMap<>(Outcome.class);
        private final long firstSeen;
        private final AtomicLong lastSeen;

        Tally(long now) {
            firstSeen = now;
            lastSeen = new AtomicLong(now);
            for (Outcome outcome : OUTCOMES) {
                counts.put(outcome, new LongAdder());
            }
        }

        void add(Outcome outcome, long now) {
            counts.get(outcome).increment();
            if (lastSeen.get() < now) {
                lastSeen.accumulateAndGet(now, Math::max);
            }
        }

        long count(Outcome outcome) {
            return counts.get(outcome).sum();
        }

        CallerUsage snapshot(String caller) {
            long calls = 0;
            long refused = 0;
            for (Outcome outcome : OUTCOMES) {
                long count = count(outcome);
                calls += count;
                refused += outcome.isRefused() ? count : 0;
            }
            return new CallerUsage(caller, calls, refused,
                    Instant.ofEpochMilli(firstSeen), Instant.ofEpochMilli(lastSeen.get()));
        }
    }
}
