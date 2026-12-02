package io.github.itsmykairos.sunset4j.core;

/**
 * Receives usage counted on this instance.
 *
 * <p>Sinks are called periodically from a background thread, never on the request path, so they may do I/O. Each
 * sink has its own thread and its own position: if {@link #accept} throws, the calls in that event are counted again
 * in the next event for the same endpoint, caller and outcome. Delivery is therefore at least once.
 */
@FunctionalInterface
public interface UsageSink {

    void accept(UsageEvent event);
}
