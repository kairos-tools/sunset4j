package io.github.kairostools.sunset4j.starter;

import java.util.concurrent.atomic.AtomicLong;

/** Lets one call through per interval. */
final class Throttle {

    private final long intervalMillis;
    private final AtomicLong next = new AtomicLong(Long.MIN_VALUE);

    Throttle(long intervalMillis) {
        this.intervalMillis = intervalMillis;
    }

    boolean tryAcquire(long nowMillis) {
        long due = next.get();
        return nowMillis >= due && next.compareAndSet(due, nowMillis + intervalMillis);
    }
}
