package io.github.itsmykairos.sunset4j.starter;

import io.github.itsmykairos.sunset4j.core.UsageCounter;
import io.github.itsmykairos.sunset4j.core.UsageSink;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;
import org.springframework.context.SmartLifecycle;

/**
 * Feeds each sink from its own thread, so that a slow one holds up nothing else. The last usage is sent on shutdown,
 * after the web server has stopped.
 */
class SinkScheduler implements SmartLifecycle {

    private static final Duration SHUTDOWN_LIMIT = Duration.ofSeconds(5);

    private final UsageCounter counter;
    private final FailureLog failures;
    private final List<Runner> runners = new ArrayList<>();
    private volatile boolean running;

    SinkScheduler(UsageCounter counter, FailureLog failures) {
        this.counter = counter;
        this.failures = failures;
    }

    void add(UsageSink sink, Duration interval, String property) {
        if (interval.toMillis() < 1) {
            throw new IllegalArgumentException(property + " must be at least 1ms but is " + interval);
        }
        runners.add(new Runner(sink, interval, counter.newCursor()));
    }

    @Override
    public synchronized void start() {
        if (!running) {
            runners.forEach(Runner::start);
            running = true;
        }
    }

    @Override
    public synchronized void stop() {
        if (running) {
            running = false;
            long deadline = System.nanoTime() + SHUTDOWN_LIMIT.toNanos();
            runners.forEach(Runner::finish);
            runners.forEach(runner -> runner.await(deadline));
        }
    }

    @Override
    public boolean isRunning() {
        return running;
    }

    @Override
    public int getPhase() {
        // Low phases start first and stop last: well after the web server.
        return 0;
    }

    private final class Runner {

        private final UsageSink sink;
        private final Duration interval;
        private final UsageCounter.Cursor cursor;
        private ScheduledExecutorService executor;

        Runner(UsageSink sink, Duration interval, UsageCounter.Cursor cursor) {
            this.sink = sink;
            this.interval = interval;
            this.cursor = cursor;
        }

        void start() {
            executor = Executors.newSingleThreadScheduledExecutor(task -> {
                Thread thread = new Thread(task, "sunset4j-sink");
                thread.setDaemon(true);
                return thread;
            });
            executor.scheduleWithFixedDelay(this::flush, interval.toMillis(), interval.toMillis(), TimeUnit.MILLISECONDS);
        }

        void finish() {
            executor.execute(this::flush);
            executor.shutdown();
        }

        void await(long deadline) {
            try {
                if (!executor.awaitTermination(deadline - System.nanoTime(), TimeUnit.NANOSECONDS)) {
                    executor.shutdownNow();
                }
            } catch (InterruptedException e) {
                executor.shutdownNow();
                Thread.currentThread().interrupt();
            }
        }

        private void flush() {
            // An exception that escaped would cancel all later runs.
            try {
                for (Exception failure : cursor.flush(sink)) {
                    failures.add("deliver usage to " + sink.getClass().getName() + " and will retry", failure);
                }
            } catch (Throwable e) {
                failures.add("deliver usage to " + sink.getClass().getName() + " and will retry", e);
            }
        }
    }
}
