package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.CallerId;
import io.github.kairostools.sunset4j.core.Outcome;
import io.github.kairostools.sunset4j.core.SunsetPolicy;
import io.github.kairostools.sunset4j.core.UsageCounter;
import io.github.kairostools.sunset4j.starter.Sunset4jProperties.AfterSunset;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import jakarta.servlet.http.MappingMatch;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.time.Clock;
import java.time.Instant;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerInterceptor;
import org.springframework.web.servlet.HandlerMapping;

/**
 * Announces, counts and, during a brownout or after the sunset date, refuses calls to deprecated endpoints. Each step
 * is guarded on its own: if one fails, the others still happen and the call is served.
 */
class SunsetInterceptor implements HandlerInterceptor {

    static final String ROUTE_HEADER = "Sunset4j-Route";

    private static final Logger log = LoggerFactory.getLogger("sunset4j");
    private static final String SEEN_ATTRIBUTE = SunsetInterceptor.class.getName() + ".seen";

    private final SunsetRegistry registry;
    private final CallerResolver callers;
    private final UsageCounter counter;
    private final EnforcementSwitch enforcement;
    private final Brownouts brownouts;
    private final List<CallObserver> observers;
    private final FailureLog failures;
    private final Clock clock;
    private final AfterSunset afterSunset;
    private final boolean routeHeader;

    SunsetInterceptor(SunsetRegistry registry, CallerResolver callers, UsageCounter counter,
            EnforcementSwitch enforcement, Brownouts brownouts, List<CallObserver> observers, FailureLog failures,
            Clock clock, Sunset4jProperties properties) {
        this.registry = registry;
        this.callers = callers;
        this.counter = counter;
        this.enforcement = enforcement;
        this.brownouts = brownouts;
        this.observers = observers;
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
        RetiringEndpoint endpoint;
        boolean springAnnounces;
        try {
            endpoint = registry.find(method, request);
            springAnnounces = endpoint != null && endpoint.isAnnouncedBySpring(request, method);
        } catch (RuntimeException | LinkageError e) {
            failures.add("work out which endpoint was called", e);
            return true;
        }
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
            writeHeaders(endpoint, springAnnounces, replacement, response);
        } catch (RuntimeException | LinkageError e) {
            failures.add("write deprecation headers", e);
        }
        String caller = null;
        try {
            String resolved = callers.resolve(request);
            caller = resolved == null ? CallerId.UNKNOWN : resolved;
        } catch (RuntimeException | LinkageError e) {
            failures.add("identify a caller", e);
        }
        Outcome outcome = Outcome.SERVED;
        try {
            outcome = decide(endpoint, caller, request, now);
        } catch (RuntimeException | LinkageError e) {
            failures.add("decide whether to refuse a call", e);
        }
        String name = caller == null ? CallerId.UNKNOWN : caller;
        try {
            counter.record(endpoint.endpoint(), name, outcome, now);
        } catch (RuntimeException | LinkageError e) {
            failures.add("count a call", e);
        }
        for (CallObserver observer : observers) {
            try {
                observer.onCall(endpoint.endpoint(), name, outcome);
            } catch (RuntimeException | LinkageError e) {
                failures.add("report a call to " + observer.getClass().getName(), e);
            }
        }
        if (outcome.isRefused()) {
            if (springAnnounces) {
                try {
                    endpoint.letSpringAnnounce(request, response, method);
                } catch (RuntimeException | LinkageError e) {
                    failures.add("write deprecation headers", e);
                }
            }
            writeRefusal(endpoint, outcome, replacement, response);
        }
        return !outcome.isRefused();
    }

    /** @param caller null if the caller could not be worked out, in which case it might be on the allowlist */
    private Outcome decide(RetiringEndpoint endpoint, String caller, HttpServletRequest request, Instant now) {
        if (endpoint.policy().isPastSunset(now)) {
            return mayRefuse(endpoint, now) ? Outcome.GONE : Outcome.SERVED;
        }
        return caller == null ? Outcome.SERVED : brownouts.decide(endpoint, caller, request, now);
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

    /** @param springAnnounces whether Spring adds its own headers later, in which case only the gaps are filled */
    private void writeHeaders(RetiringEndpoint endpoint, boolean springAnnounces, String replacement,
            HttpServletResponse response) {
        boolean springDates = springAnnounces && endpoint.announced().deprecatedSince() != null;
        if (endpoint.deprecationHeader() != null && !springDates) {
            response.setHeader("Deprecation", endpoint.deprecationHeader());
        }
        if (!springAnnounces) {
            response.setHeader("Sunset", endpoint.sunsetHeader());
        }
        if (replacement != null) {
            response.addHeader("Link", "<" + replacement + ">; rel=\"successor-version\"");
        }
        if (endpoint.docsLink() != null && !(springAnnounces && endpoint.announced().hasLink())) {
            response.addHeader("Link", endpoint.docsLink());
        }
        if (routeHeader && endpoint.hasHeaderSafeRoute()) {
            response.setHeader(ROUTE_HEADER, endpoint.endpoint().route());
        }
    }

    private void writeRefusal(RetiringEndpoint endpoint, Outcome outcome, String replacement,
            HttpServletResponse response) {
        SunsetPolicy policy = endpoint.policy();
        boolean brownout = outcome == Outcome.BROWNOUT;
        String detail = endpoint.endpoint().route() + (brownout ? " will be retired on " : " was retired on ")
                + policy.sunset() + "." + (brownout ? " This call was failed on purpose (brownout)." : "");
        if (policy.replacement() != null) {
            detail += " Use " + policy.replacement() + ".";
        }
        Map<String, Object> problem = new LinkedHashMap<>();
        problem.put("type", policy.docs() == null ? "about:blank" : policy.docs());
        problem.put("title", brownout ? "Endpoint sunsetting" : "Endpoint retired");
        problem.put("status", HttpServletResponse.SC_GONE);
        problem.put("detail", detail);
        problem.put("replacement", replacement);
        byte[] body = Json.object(problem).getBytes(StandardCharsets.UTF_8);

        try {
            response.setStatus(HttpServletResponse.SC_GONE);
            // 410 is cacheable by default, which would outlive the brownout or the off switch.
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
