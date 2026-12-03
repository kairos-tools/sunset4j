package io.github.kairostools.sunset4j.client;

import java.time.Duration;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings under {@code sunset4j.client}.
 *
 * @param enabled whether HTTP clients are watched for deprecated endpoints
 * @param warnInterval how often to repeat the warning for one endpoint
 * @param metrics counting the calls, if Micrometer is present
 */
@ConfigurationProperties("sunset4j.client")
public record Sunset4jClientProperties(
        @DefaultValue("true") boolean enabled, @DefaultValue("1h") Duration warnInterval,
        @DefaultValue Metrics metrics) {

    /**
     * Counting calls to deprecated endpoints.
     *
     * @param enabled whether they are counted
     */
    public record Metrics(@DefaultValue("true") boolean enabled) {
    }
}
