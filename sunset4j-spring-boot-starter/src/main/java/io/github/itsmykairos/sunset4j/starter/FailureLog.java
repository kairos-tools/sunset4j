package io.github.itsmykairos.sunset4j.starter;

import java.util.concurrent.atomic.LongAdder;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/** Counts Sunset4j's own failures and logs at most one a minute, so that they never reach or flood the application. */
class FailureLog {

    private static final Logger log = LoggerFactory.getLogger("sunset4j");

    private final LongAdder count = new LongAdder();
    private final Throttle throttle = new Throttle(60_000);

    void add(String what, Throwable failure) {
        count.increment();
        if (throttle.tryAcquire(System.currentTimeMillis())) {
            log.warn("Sunset4j could not {}. Requests are not affected. Similar failures are not logged for a minute.",
                    what, failure);
        }
    }

    long count() {
        return count.sum();
    }
}
