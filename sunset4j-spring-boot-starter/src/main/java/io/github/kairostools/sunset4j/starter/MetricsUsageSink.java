package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.SunsetEndpoint;
import io.github.kairostools.sunset4j.core.UsageEvent;
import io.github.kairostools.sunset4j.core.UsageSink;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import io.micrometer.core.instrument.TimeGauge;
import java.util.Locale;
import java.util.concurrent.TimeUnit;
import org.springframework.beans.factory.ObjectProvider;

/** Adds usage to the {@code sunset4j.deprecated.calls} counter. */
final class MetricsUsageSink implements UsageSink {

    private final ObjectProvider<MeterRegistry> registry;

    MetricsUsageSink(ObjectProvider<MeterRegistry> registry) {
        this.registry = registry;
    }

    @Override
    public void accept(UsageEvent event) {
        registry.ifUnique(meters -> Counter.builder("sunset4j.deprecated.calls")
                .description("Calls to deprecated endpoints")
                .tags(route(event.endpoint()))
                .tag("caller", event.caller())
                .tag("outcome", event.outcome().name().toLowerCase(Locale.ROOT))
                .tag("sunset", event.sunsetDate().toString())
                .register(meters)
                .increment(event.count()));
    }

    /**
     * Publishes the sunset date of every deprecated endpoint. Without this, an endpoint nobody calls and a service
     * nobody monitors would look the same.
     */
    void publishDates(Iterable<RetiringEndpoint> endpoints) {
        registry.ifUnique(meters -> {
            for (RetiringEndpoint retiring : endpoints) {
                SunsetEndpoint endpoint = retiring.endpoint();
                TimeGauge.builder("sunset4j.endpoint.sunset.time", endpoint, TimeUnit.SECONDS,
                                e -> e.policy().sunsetInstant().getEpochSecond())
                        .description("Sunset date of a deprecated endpoint, in seconds since the epoch")
                        .tags(route(endpoint.route()))
                        .strongReference(true)
                        .register(meters);
            }
        });
    }

    private static Tags route(String route) {
        int space = route.indexOf(' ');
        return Tags.of("method", route.substring(0, space), "http.route", route.substring(space + 1));
    }
}
