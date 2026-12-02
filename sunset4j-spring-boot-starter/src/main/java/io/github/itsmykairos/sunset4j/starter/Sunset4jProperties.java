package io.github.itsmykairos.sunset4j.starter;

import java.time.Duration;
import java.util.List;
import org.springframework.boot.context.properties.ConfigurationProperties;
import org.springframework.boot.context.properties.bind.DefaultValue;

/**
 * Settings under {@code sunset4j}.
 *
 * @param enabled whether Sunset4j does anything at all
 * @param afterSunset what happens to calls after the sunset date
 * @param routeHeader whether responses carry the route pattern in {@code Sunset4j-Route}, which lets the client module
 *     warn once per endpoint instead of once per URL
 * @param instanceId name of this instance in log lines; defaults to the host name
 * @param maxCallersPerEndpoint callers counted by name for each endpoint; further ones are counted as "other"
 * @param maxCallers caller and endpoint pairs counted by name in total; further ones are counted as "other"
 * @param enforcement whether calls may be refused
 * @param callerId how callers are identified
 * @param sinks where usage is sent
 */
@ConfigurationProperties("sunset4j")
public record Sunset4jProperties(
        @DefaultValue("true") boolean enabled,
        @DefaultValue("gone") AfterSunset afterSunset,
        @DefaultValue("true") boolean routeHeader,
        String instanceId,
        @DefaultValue("1000") int maxCallersPerEndpoint,
        @DefaultValue("10000") int maxCallers,
        @DefaultValue Enforcement enforcement,
        @DefaultValue CallerIdentity callerId,
        @DefaultValue Sinks sinks) {

    /** What happens to calls after the sunset date. */
    public enum AfterSunset {
        /** Refuse them with {@code 410 Gone}. */
        GONE,
        /** Serve them and log a warning. */
        WARN_ONLY
    }

    /**
     * The off switch for refusing calls.
     *
     * @param enabled whether calls may be refused; read again on each affected call, so it can change at runtime
     */
    public record Enforcement(@DefaultValue("true") boolean enabled) {
    }

    /**
     * How callers are identified.
     *
     * @param sources where to look, in order: {@code oauth-client-id}, {@code header:<name>}, {@code mtls},
     *     {@code user-agent}
     * @param oauthClaims token claims that may hold the client ID, in order
     */
    public record CallerIdentity(
            @DefaultValue({"oauth-client-id", "header:X-Client-Id", "mtls", "user-agent"}) List<String> sources,
            @DefaultValue({"client_id", "azp", "cid"}) List<String> oauthClaims) {
    }

    /**
     * Where usage is sent.
     *
     * @param logging the built-in log sink
     * @param custom {@code UsageSink} beans
     */
    public record Sinks(@DefaultValue Sink logging, @DefaultValue Sink custom) {
    }

    /**
     * One kind of sink.
     *
     * @param enabled whether it is used
     * @param interval how often it receives usage
     */
    public record Sink(@DefaultValue("true") boolean enabled, @DefaultValue("1h") Duration interval) {
    }
}
