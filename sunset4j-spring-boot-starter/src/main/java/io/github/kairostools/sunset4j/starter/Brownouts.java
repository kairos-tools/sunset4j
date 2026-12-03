package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.BrownoutSchedule;
import io.github.kairostools.sunset4j.core.Outcome;
import io.github.kairostools.sunset4j.core.SunsetPolicy;
import jakarta.servlet.http.HttpServletRequest;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.server.PathContainer;
import org.springframework.http.server.RequestPath;
import org.springframework.web.util.ServletRequestPathUtils;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/** Applies the brownout settings to calls before the sunset date. */
class Brownouts {

    private static final Logger log = LoggerFactory.getLogger("sunset4j");

    private final BrownoutSchedule schedule;
    private final EnforcementSwitch enforcement;
    private final boolean enabled;
    private final boolean dryRun;
    private final List<String> allowedCallers = new ArrayList<>();
    private final List<PathPattern> allowedPaths = new ArrayList<>();

    Brownouts(Sunset4jProperties.Brownout properties, EnforcementSwitch enforcement) {
        try {
            this.schedule = new BrownoutSchedule(properties.schedule(), properties.window());
        } catch (IllegalArgumentException e) {
            throw new IllegalArgumentException("Invalid sunset4j.brownout settings: " + e.getMessage(), e);
        }
        this.enforcement = enforcement;
        this.enabled = properties.enabled();
        this.dryRun = properties.dryRun();
        for (String entry : properties.allowlist()) {
            if (entry.startsWith("/")) {
                allowedPaths.add(PathPatternParser.defaultInstance.parse(entry));
            } else {
                allowedCallers.add(entry);
            }
        }
    }

    /** What happens to a call before the sunset date: served, refused, or served but noted in dry-run mode. */
    Outcome decide(RetiringEndpoint endpoint, String caller, HttpServletRequest request, Instant now) {
        if (!enabled || !schedule.isBrownedOut(endpoint.endpoint(), caller, now)
                || isAllowed(caller) || isAllowed(request) || !(dryRun || enforcement.isEnabled())) {
            return Outcome.SERVED;
        }
        if (endpoint.brownoutNotice().tryAcquire(now.toEpochMilli())) {
            log.info("Brownout{}: calls from {} to {} {} refused until {}. Other callers have their turn at other times.",
                    dryRun ? " (dry run)" : "", caller, endpoint.endpoint().route(), dryRun ? "would be" : "are",
                    schedule.windowEnd(now));
        }
        return dryRun ? Outcome.BROWNOUT_DRY_RUN : Outcome.BROWNOUT;
    }

    /** {@code off}, {@code dry-run}, {@code on}, or {@code paused} by the enforcement switch. */
    String mode() {
        if (!enabled) {
            return "off";
        }
        return dryRun ? "dry-run" : enforcement.isEnabled() ? "on" : "paused";
    }

    boolean isEnabled() {
        return enabled;
    }

    /** The scheduled share right now, or zero if brownouts are off. */
    double share(SunsetPolicy policy, Instant now) {
        return enabled ? schedule.share(policy, now) : 0;
    }

    /** When the first brownout step begins or would begin. */
    Instant start(SunsetPolicy policy) {
        return schedule.start(policy);
    }

    /** An entry also covers every version of a caller named after its User-Agent, such as {@code mobile-ios/4.2}. */
    private boolean isAllowed(String caller) {
        for (String allowed : allowedCallers) {
            if (caller.startsWith(allowed)
                    && (caller.length() == allowed.length() || caller.charAt(allowed.length()) == '/')) {
                return true;
            }
        }
        return false;
    }

    private boolean isAllowed(HttpServletRequest request) {
        if (allowedPaths.isEmpty()) {
            return false;
        }
        RequestPath parsed = ServletRequestPathUtils.hasParsedRequestPath(request)
                ? ServletRequestPathUtils.getParsedRequestPath(request)
                : ServletRequestPathUtils.parseAndCache(request);
        PathContainer path = parsed.pathWithinApplication();
        return allowedPaths.stream().anyMatch(pattern -> pattern.matches(path));
    }
}
