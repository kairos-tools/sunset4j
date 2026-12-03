package io.github.kairostools.sunset4j.client;

import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.Tags;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import org.springframework.beans.factory.ObjectProvider;

/**
 * Counts calls to deprecated endpoints in {@code sunset4j.client.deprecated.calls}. The registry is looked up on the
 * first such call, because HTTP clients may be created before it, or even in order to create it.
 */
class DeprecatedCallMeter implements DeprecationWarner.CallListener {

    private static final int MAX_ENDPOINTS = 1000;

    private final ObjectProvider<MeterRegistry> registry;
    private final Set<String> seen = ConcurrentHashMap.newKeySet();

    DeprecatedCallMeter(ObjectProvider<MeterRegistry> registry) {
        this.registry = registry;
    }

    @Override
    public void onDeprecatedCall(String host, String method, String path, String sunset) {
        String endpoint = host + ' ' + method + ' ' + path;
        boolean known = seen.contains(endpoint);
        if (!known && seen.size() < MAX_ENDPOINTS) {
            seen.add(endpoint);
            known = true;
        }
        Tags tags = known
                ? Tags.of("host", host, "method", method, "path", path, "sunset", sunset)
                : Tags.of("host", "other", "method", method, "path", "other", "sunset", "other");
        registry.ifUnique(meters -> Counter.builder("sunset4j.client.deprecated.calls")
                .description("Calls this application made to endpoints that announce their deprecation")
                .tags(tags)
                .register(meters)
                .increment());
    }
}
