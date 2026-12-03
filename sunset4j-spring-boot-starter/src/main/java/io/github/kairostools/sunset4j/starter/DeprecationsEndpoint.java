package io.github.kairostools.sunset4j.starter;

import com.fasterxml.jackson.annotation.JsonInclude;
import io.github.kairostools.sunset4j.core.CallerId;
import io.github.kairostools.sunset4j.core.SunsetPolicy;
import io.github.kairostools.sunset4j.core.UsageCounter;
import io.github.kairostools.sunset4j.core.UsageCounter.CallerUsage;
import java.time.Clock;
import java.time.Instant;
import java.time.LocalDate;
import java.util.List;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.actuate.endpoint.annotation.ReadOperation;

/** {@code /actuator/deprecations}: who still calls which deprecated endpoint, as seen by this instance. */
@Endpoint(id = "deprecations")
public class DeprecationsEndpoint {

    private final SunsetRegistry registry;
    private final UsageCounter counter;
    private final Brownouts brownouts;
    private final FailureLog failures;
    private final Clock clock;
    private final Instant trackingSince;

    DeprecationsEndpoint(SunsetRegistry registry, UsageCounter counter, Brownouts brownouts, FailureLog failures,
            Clock clock) {
        this.registry = registry;
        this.counter = counter;
        this.brownouts = brownouts;
        this.failures = failures;
        this.clock = clock;
        this.trackingSince = clock.instant();
    }

    @ReadOperation
    public Report report() {
        Instant now = clock.instant();
        return new Report("instance", trackingSince, failures.count(), brownouts.mode(),
                registry.endpoints().stream().map(endpoint -> describe(endpoint, now)).toList());
    }

    private EndpointReport describe(RetiringEndpoint endpoint, Instant now) {
        List<CallerUsage> usage = counter.usage(endpoint.endpoint());
        long total = usage.stream().mapToLong(CallerUsage::calls).sum();
        long unknown = usage.stream().filter(u -> u.caller().equals(CallerId.UNKNOWN)).mapToLong(CallerUsage::calls).sum();
        SunsetPolicy policy = endpoint.policy();
        return new EndpointReport(endpoint.endpoint().route(), policy.deprecatedSince(), policy.sunset(),
                policy.daysLeft(now), policy.replacement(), policy.docs(),
                brownouts.share(policy, now),
                usage.stream().map(u -> new CallerReport(u.caller(), u.calls(), u.refused(), u.firstSeen(), u.lastSeen()))
                        .toList(),
                total == 0 ? 0 : Math.round(1000.0 * unknown / total) / 1000.0,
                null);
    }

    /**
     * @param scope what the counts cover; always {@code instance} for now
     * @param trackingSince when this instance started counting
     * @param internalErrors failures inside Sunset4j since then
     * @param brownouts {@code off}, {@code dry-run}, {@code on}, or {@code paused} by the enforcement switch
     */
    public record Report(String scope, Instant trackingSince, long internalErrors, String brownouts,
            List<EndpointReport> endpoints) {
    }

    /**
     * @param brownoutShare share of time each caller is scheduled to be refused right now, from 0 to 1
     * @param unknownShare share of calls without a usable caller identity, from 0 to 1
     * @param safeToRemove always null, because one instance cannot know
     */
    public record EndpointReport(String endpoint, LocalDate deprecatedSince, LocalDate sunset, long daysLeft,
            String replacement, String docs, double brownoutShare, List<CallerReport> callers, double unknownShare,
            @JsonInclude(JsonInclude.Include.ALWAYS) Boolean safeToRemove) {
    }

    /** @param refused how many of the calls were refused */
    public record CallerReport(String id, long calls, long refused, Instant firstSeen, Instant lastSeen) {
    }
}
