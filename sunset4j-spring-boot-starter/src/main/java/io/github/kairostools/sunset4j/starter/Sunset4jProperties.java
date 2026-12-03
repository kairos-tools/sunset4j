package io.github.kairostools.sunset4j.starter;

import java.time.Duration;
import java.util.List;
import java.util.Map;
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
 * @param brownout failing some calls on purpose before the sunset date
 * @param summary the summary logged at startup and once a day
 * @param endpoints sunsets of endpoints that cannot be annotated; the first matching entry wins, also over the annotation
 * @param apiVersions API versions deprecated in Spring Framework 7's own configuration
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
        @DefaultValue Brownout brownout,
        @DefaultValue Summary summary,
        @DefaultValue List<Endpoint> endpoints,
        @DefaultValue ApiVersioning apiVersions,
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
     * Failing some calls on purpose before the sunset date.
     *
     * @param enabled whether brownouts are planned at all
     * @param dryRun whether brownouts are only logged and counted, while every call is still served
     * @param schedule how long before the sunset date each step begins, and the share of time (0 to 1) each caller is
     *     refused from then on; defaults to 30d: 0.01, 14d: 0.05, 7d: 0.25
     * @param window how long one caller is refused at a time
     * @param allowlist callers and path patterns (starting with a slash) that are never browned out
     */
    public record Brownout(
            @DefaultValue("false") boolean enabled,
            @DefaultValue("true") boolean dryRun,
            Map<Duration, Double> schedule,
            @DefaultValue("5m") Duration window,
            @DefaultValue List<String> allowlist) {

        private static final Map<Duration, Double> DEFAULT_SCHEDULE =
                Map.of(Duration.ofDays(30), 0.01, Duration.ofDays(14), 0.05, Duration.ofDays(7), 0.25);

        public Brownout {
            schedule = schedule == null || schedule.isEmpty() ? DEFAULT_SCHEDULE : Map.copyOf(schedule);
        }
    }

    /**
     * The summary logged at startup and once a day.
     *
     * @param enabled whether it is logged
     * @param nudgeBeforeBrownout how long before the first brownout step an endpoint starts to appear in it
     */
    public record Summary(@DefaultValue("true") boolean enabled, @DefaultValue("30d") Duration nudgeBeforeBrownout) {
    }

    /**
     * The sunset of endpoints that cannot be annotated.
     *
     * @param method HTTP method; all methods if left out
     * @param path path pattern as declared in the mapping, where variable names do not matter; {@code *} and
     *     {@code **} cover several mappings
     * @param date first day the endpoint is gone, as yyyy-MM-dd
     * @param deprecatedSince day it was deprecated, as yyyy-MM-dd
     * @param replacement path or absolute URL of the replacement
     * @param docs absolute URL of the migration guide
     */
    public record Endpoint(
            String method, String path, String date, String deprecatedSince, String replacement, String docs) {
    }

    /**
     * API versions deprecated in Spring Framework 7's own configuration.
     *
     * @param enabled whether endpoints of such versions are tracked and retired
     */
    public record ApiVersioning(@DefaultValue("true") boolean enabled) {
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
     * @param metrics the Micrometer counter, if Micrometer is present
     * @param otel attributes on the current OpenTelemetry span, if its API is present
     */
    public record Sinks(@DefaultValue Sink logging, @DefaultValue Sink custom, @DefaultValue Metrics metrics,
            @DefaultValue Otel otel) {
    }

    /**
     * The metrics sink.
     *
     * @param enabled whether it is used
     * @param interval how often the counters are updated
     */
    public record Metrics(@DefaultValue("true") boolean enabled, @DefaultValue("10s") Duration interval) {
    }

    /**
     * The OpenTelemetry sink.
     *
     * @param enabled whether it is used
     */
    public record Otel(@DefaultValue("true") boolean enabled) {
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
