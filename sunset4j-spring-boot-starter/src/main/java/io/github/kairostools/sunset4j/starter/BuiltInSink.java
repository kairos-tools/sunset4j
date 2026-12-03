package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.UsageSink;
import java.time.Duration;

/**
 * A sink that comes with Sunset4j. It is wrapped so that it is not mistaken for one of the application's.
 *
 * @param property the setting that {@code interval} came from
 */
record BuiltInSink(UsageSink sink, Duration interval, String property) {
}
