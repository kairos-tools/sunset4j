package io.github.itsmykairos.sunset4j.starter;

import io.github.itsmykairos.sunset4j.core.CallerId;
import io.github.itsmykairos.sunset4j.core.Outcome;
import io.github.itsmykairos.sunset4j.core.SunsetPolicy;
import io.github.itsmykairos.sunset4j.core.UsageCounter;
import io.github.itsmykairos.sunset4j.starter.Sunset4jProperties.AfterSunset;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.MappingMatch;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Announces, counts and, after the sunset date, refuses calls to deprecated endpoints. Each step is guarded on its own:
 * if one fails, the others still happen and the call is served.
 */
class SunsetInterceptor implements HandlerInterceptor {

    static final String ROUTE_HEADER = "Sunset4j-Route";

    private static final Logger log = LoggerFactory.getLogger("sunset4j");
    private static final String SEEN_ATTRIBUTE = SunsetInterceptor.class.getName() + ".seen";

    private final SunsetRegistry registry;
    private final CallerResolver callers;
    private final UsageCounter counter;
    private final EnforcementSwitch enforcement;
    private final FailureLog failures;
    private final Clock clock;
    private final AfterSunset afterSunset;
    private final boolean routeHeader;

    SunsetInterceptor(SunsetRegistry registry, CallerResolver callers, UsageCounter counter,
            EnforcementSwitch enforcement, FailureLog failures, Clock clock, Sunset4jProperties properties) {
        this.registry = registry;
        this.callers = callers;
        this.counter = counter;
        this.enforcement = enforcement;
        this.failures = failures;
        this.clock = clock;
        this.afterSunset = properties.afterSunset();
        this.routeHeader = properties.routeHeader();
    }

    @Override
    public boolean preHandle(HttpServletRequest request, HttpServletResponse response, Object handler) {
        if (!(handler instanceof HandlerMethod method)) {
            return true;
        }
        RetiringEndpoint endpoint = registry.find(
                method, request.getMethod(), request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE));
        // An async controller passes through here twice for one call.
        if (endpoint == null || request.getAttribute(SEEN_ATTRIBUTE) != null) {
            return true;
        }
        request.setAttribute(SEEN_ATTRIBUTE, true);

        Instant now = clock.instant();
        String replacement = null;
        try {
            replacement = endpoint.replacementFor(contextPath(request), pathVariables(request));
        } catch (RuntimeException | LinkageError e) {
            failures.add("work out a replacement link", e);
        }
        try {
            writeHeaders(endpoint, replacement, response);
        } catch (RuntimeException | LinkageError e) {
            failures.add("write deprecation headers", e);
        }
        boolean refuse = false;
        try {
            refuse = endpoint.policy().isPastSunset(now) && mayRefuse(endpoint, now);
        } catch (RuntimeException | LinkageError e) {
            failures.add("decide whether an endpoint is gone", e);
        }
        try {
            count(endpoint, request, refuse ? Outcome.GONE : Outcome.SERVED, now);
        } catch (RuntimeException | LinkageError e) {
            failures.add("count a call", e);
        }
        if (refuse) {
            writeGone(endpoint, replacement, response);
        }
        return !refuse;
    }

    private boolean mayRefuse(RetiringEndpoint endpoint, Instant now) {
        if (afterSunset == AfterSunset.GONE && enforcement.isEnabled()) {
            return true;
        }
        if (endpoint.pastSunsetWarning().tryAcquire(now.toEpochMilli())) {
            log.warn("{} passed its sunset date {} but is still being called and served.",
                    endpoint.endpoint().route(), endpoint.policy().sunset());
        }
        return false;
    }

    private void count(RetiringEndpoint endpoint, HttpServletRequest request, Outcome outcome, Instant now) {
        String caller = null;
        try {
            caller = callers.resolve(request);
        } catch (RuntimeException | LinkageError e) {
            failures.add("identify a caller", e);
        }
        counter.record(endpoint.endpoint(), caller == null ? CallerId.UNKNOWN : caller, outcome, now);
    }

    private void writeHeaders(RetiringEndpoint endpoint, String replacement, HttpServletResponse response) {
        if (endpoint.deprecationHeader() != null) {
            response.setHeader("Deprecation", endpoint.deprecationHeader());
        }
        response.setHeader("Sunset", endpoint.sunsetHeader());
        if (replacement != null) {
            response.addHeader("Link", "<" + replacement + ">; rel=\"successor-version\"");
        }
        if (endpoint.docsLink() != null) {
            response.addHeader("Link", endpoint.docsLink());
        }
        if (routeHeader && endpoint.hasHeaderSafeRoute()) {
            response.setHeader(ROUTE_HEADER, endpoint.endpoint().route());
        }
    }

    private void writeGone(RetiringEndpoint endpoint, String replacement, HttpServletResponse response) {
        SunsetPolicy policy = endpoint.policy();
        String detail = endpoint.endpoint().route() + " was retired on " + policy.sunset() + ".";
        if (policy.replacement() != null) {
            detail += " Use " + policy.replacement() + ".";
        }
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", policy.docs() == null ? "about:blank" : policy.docs());
        problem.put("title", "Endpoint retired");
        problem.put("status", HttpServletResponse.SC_GONE);
        problem.put("detail", detail);
        problem.put("replacement", replacement);
        byte[] body = Json.object(problem).getBytes(StandardCharsets.UTF_8);

        try {
            response.setStatus(HttpServletResponse.SC_GONE);
            // 410 is cacheable by default, which would outlive the off switch.
            response.setHeader("Cache-Control", "no-store");
            response.setContentType("application/problem+json");
            response.setContentLength(body.length);
            response.getOutputStream().write(body);
        } catch (IOException e) {
            log.debug("The caller went away before the 410 response was written.", e);
        } catch (RuntimeException e) {
            failures.add("write the body of a 410 response", e);
        }
    }

    /** Includes the servlet path prefix, if the dispatcher servlet has one. */
    private static String contextPath(HttpServletRequest request) {
        return request.getHttpServletMapping().getMappingMatch() == MappingMatch.PATH
                ? request.getContextPath() + request.getServletPath()
                : request.getContextPath();
    }

    @SuppressWarnings("unchecked")
    private static Map<String, String> pathVariables(HttpServletRequest request) {
        Object variables = request.getAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE);
        return variables == null ? Map.of() : (Map<String, String>) variables;
    }
}
