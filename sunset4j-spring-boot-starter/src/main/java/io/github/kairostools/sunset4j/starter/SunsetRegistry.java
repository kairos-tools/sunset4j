package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.Sunset;
import io.github.kairostools.sunset4j.core.InvalidSunsetException;
import io.github.kairostools.sunset4j.core.SunsetEndpoint;
import io.github.kairostools.sunset4j.core.SunsetPolicy;
import jakarta.servlet.http.HttpServletRequest;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;
import java.util.stream.Collectors;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.util.ClassUtils;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;
import org.springframework.web.servlet.mvc.method.annotation.RequestMappingHandlerMapping;

/**
 * Finds deprecated endpoints once at startup. A sunset can come from the configuration, which wins over {@link Sunset},
 * and from the API versions that Spring Framework 7 is told to deprecate. Where Spring announces dates of its own, those
 * are used, because they are what callers see.
 */
class SunsetRegistry implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger("sunset4j");

    private final ObjectProvider<RequestMappingInfoHandlerMapping> handlerMappings;
    private final ObjectProvider<ApiVersions.Factory> apiVersions;
    private final List<Sunset4jProperties.Endpoint> configuration;
    private volatile Map<Handler, List<RetiringEndpoint>> byHandler = Map.of();
    private volatile List<RetiringEndpoint> endpoints = List.of();

    SunsetRegistry(ObjectProvider<RequestMappingInfoHandlerMapping> handlerMappings,
            ObjectProvider<ApiVersions.Factory> apiVersions, List<Sunset4jProperties.Endpoint> configuration) {
        this.handlerMappings = handlerMappings;
        this.apiVersions = apiVersions;
        this.configuration = configuration;
    }

    @Override
    public void afterSingletonsInstantiated() {
        Set<String> problems = new TreeSet<>();
        ConfiguredSunsets configured = new ConfiguredSunsets(configuration, problems);
        Map<Handler, List<RetiringEndpoint>> found = new HashMap<>();
        Map<String, Map<Handler, String>> configuredHandlers = new TreeMap<>();
        handlerMappings.orderedStream().forEach(mapping -> {
            ApiVersions versions = apiVersions.stream().map(f -> f.create(mapping)).filter(Objects::nonNull)
                    .findFirst().orElse(null);
            mapping.getHandlerMethods().forEach((info, handler) -> {
                List<RetiringEndpoint> retiring = new ArrayList<>();
                SunsetPolicy annotated = annotated(handler, problems);
                boolean configurable = mapping instanceof RequestMappingHandlerMapping && !isErrorPage(handler);
                for (String pattern : info.getPatternValues()) {
                    for (String method : methods(info)) {
                        List<ConfiguredSunsets.Entry> entries =
                                configurable ? configured.find(method, pattern) : List.of();
                        for (ConfiguredSunsets.Entry entry : entries) {
                            String retired = entry.method() == null ? method : entry.method();
                            String route = retired + " " + ConfiguredSunsets.withoutNames(pattern);
                            configuredHandlers.computeIfAbsent(route, r -> new HashMap<>())
                                    .put(Handler.of(handler), (method == null ? "*" : method) + " " + pattern + " ("
                                            + handler.getShortLogMessage() + ")");
                        }
                        addEndpoints(retiring, new Route(versions, info, handler, method, pattern), entries, annotated,
                                problems);
                    }
                }
                if (!retiring.isEmpty()) {
                    found.computeIfAbsent(Handler.of(handler), h -> new ArrayList<>()).addAll(retiring);
                }
            });
        });
        if (!problems.isEmpty()) {
            throw new InvalidSunsetException("Invalid sunset: " + String.join("; ", problems));
        }
        byHandler = Map.copyOf(found);
        // Handlers with the same route and policy share one count, so they are one endpoint to whoever reads the report.
        Map<SunsetEndpoint, RetiringEndpoint> distinct = new LinkedHashMap<>();
        found.values().stream().flatMap(Collection::stream)
                .sorted(Comparator.comparing(e -> e.endpoint().route()))
                .forEach(endpoint -> distinct.putIfAbsent(endpoint.endpoint(), endpoint));
        endpoints = List.copyOf(distinct.values());
        for (String name : configured.unused()) {
            log.warn("{} matches no endpoint of this application.", name);
        }
        // They differ in something an entry cannot tell apart, such as the version or media type.
        configuredHandlers.values().forEach(handlers -> {
            if (handlers.size() > 1) {
                log.warn("sunset4j.endpoints retires {} handlers of one route: {}. If only some of them should go, put "
                        + "@Sunset on those instead.", handlers.size(),
                        handlers.values().stream().sorted().collect(Collectors.joining(", ")));
            }
        });
        for (RetiringEndpoint endpoint : endpoints) {
            Set<String> missing = endpoint.unfillableVariables();
            if (!missing.isEmpty()) {
                log.warn("{} has no path variable {} to fill in its replacement {}, so responses will not link to it.",
                        endpoint.endpoint().route(), missing, endpoint.policy().replacement());
            }
        }
        log.info("Sunset4j is tracking {} deprecated endpoint(s).", endpoints.size());
    }

    /** All deprecated endpoints, sorted by route. */
    List<RetiringEndpoint> endpoints() {
        return endpoints;
    }

    /** The deprecated endpoint a request reached, or null. For other endpoints this is a single map lookup. */
    RetiringEndpoint find(HandlerMethod handler, HttpServletRequest request) {
        List<RetiringEndpoint> candidates = byHandler.get(Handler.of(handler));
        if (candidates == null) {
            return null;
        }
        String method = request.getMethod();
        Object pattern = request.getAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE);
        RetiringEndpoint anyVersion = null;
        RetiringEndpoint anyRoute = null;
        for (RetiringEndpoint candidate : candidates) {
            if (candidate.matches(method, pattern == null ? "" : pattern.toString())) {
                if (candidate.isAnnouncedBySpring(request, handler)) {
                    return candidate;
                }
                if (anyVersion == null && candidate.scope() != RetiringEndpoint.Scope.VERSION) {
                    anyVersion = candidate;
                }
            } else if (anyRoute == null && candidate.scope() == RetiringEndpoint.Scope.HANDLER) {
                anyRoute = candidate;
            }
        }
        return anyVersion != null ? anyVersion : anyRoute;
    }

    private static void addEndpoints(List<RetiringEndpoint> result, Route route, List<ConfiguredSunsets.Entry> entries,
            SunsetPolicy annotated, Set<String> problems) {
        List<RetiringEndpoint> declared = new ArrayList<>();
        Object version = route.versions == null ? null : route.versions.mappedVersion(route.info);
        boolean covered = false;
        for (ConfiguredSunsets.Entry entry : entries) {
            String method = entry.method() == null ? route.method : entry.method();
            covered |= Objects.equals(method, route.method);
            declared.add(new RetiringEndpoint(method, route.pattern, version, entry.policy(), RetiringEndpoint.Scope.ROUTE));
        }
        if (annotated != null && !covered) {
            declared.add(new RetiringEndpoint(
                    route.method, route.pattern, version, annotated, RetiringEndpoint.Scope.HANDLER));
        }
        if (route.versions == null) {
            result.addAll(declared);
            return;
        }
        RetiringEndpoint own = declared.stream().filter(e -> Objects.equals(e.method(), route.method)).findFirst().orElse(null);
        for (ApiVersions.Deprecation deprecation
                : route.versions.deprecations(route.info, route.handler, route.method, route.pattern)) {
            if (deprecation.sunset() == null) {
                log.info("Version {} of {} {} is deprecated but has no sunset date, so Sunset4j does not track it.",
                        deprecation.version(), route.method == null ? "*" : route.method, route.pattern);
                continue;
            }
            try {
                merge(declared, own, route, deprecation, version);
            } catch (InvalidSunsetException e) {
                problems.add("API version " + deprecation.version() + " in Spring's configuration: " + e.getMessage());
            }
        }
        result.addAll(declared);
    }

    /**
     * Adds what Spring announces, taking over the links of a sunset declared for the same endpoint.
     *
     * @param own that declared sunset, or null
     */
    private static void merge(List<RetiringEndpoint> declared, RetiringEndpoint own, Route route,
            ApiVersions.Deprecation deprecation, Object mappedVersion) {
        boolean sameVersion = deprecation.version().equals(mappedVersion);
        SunsetPolicy links = own == null ? null : own.policy();
        SunsetPolicy policy = new SunsetPolicy(deprecation.sunset(),
                deprecation.deprecatedSince() == null && links != null ? links.deprecatedSince() : deprecation.deprecatedSince(),
                links == null ? null : links.replacement(),
                deprecation.docs() == null && links != null ? links.docs() : deprecation.docs());
        if (links != null && !links.sunset().equals(policy.sunset())) {
            log.warn("{} sunsets on {} according to Sunset4j but on {} according to Spring's API version configuration. "
                    + "Version {} uses the latter.", own.endpoint().route(), links.sunset(), policy.sunset(),
                    deprecation.version());
        }
        if (own != null && sameVersion) {
            declared.remove(own);
        }
        declared.add(new RetiringEndpoint(route.method, route.pattern, deprecation.version(), policy,
                own != null && sameVersion ? own.scope() : RetiringEndpoint.Scope.VERSION)
                .announcedBy(route.versions, deprecation));
    }

    private static SunsetPolicy annotated(HandlerMethod handler, Set<String> problems) {
        Sunset sunset = handler.getMethodAnnotation(Sunset.class);
        if (sunset == null) {
            sunset = AnnotatedElementUtils.findMergedAnnotation(handler.getBeanType(), Sunset.class);
        }
        if (sunset == null) {
            return null;
        }
        try {
            return SunsetPolicy.parse(sunset.date(), sunset.deprecatedSince(), sunset.replacement(), sunset.docs());
        } catch (InvalidSunsetException e) {
            problems.add("@Sunset on " + handler.getShortLogMessage() + ": " + e.getMessage());
            return null;
        }
    }

    /** One null if the mapping accepts any method. */
    private static List<String> methods(RequestMappingInfo info) {
        Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
        List<String> names = new ArrayList<>();
        if (methods.isEmpty()) {
            names.add(null);
        }
        methods.forEach(method -> names.add(method.name()));
        return names;
    }

    /** Boot's error page must survive an entry like {@code /**}. Its interface moved to another package in Boot 4. */
    private static boolean isErrorPage(HandlerMethod handler) {
        for (Class<?> type : ClassUtils.getAllInterfacesForClass(handler.getBeanType())) {
            if (type.getName().startsWith("org.springframework.boot.") && type.getSimpleName().equals("ErrorController")) {
                return true;
            }
        }
        return false;
    }

    /** @param versions null if the mapping does not use API versions */
    private record Route(ApiVersions versions, RequestMappingInfo info, HandlerMethod handler, String method, String pattern) {
    }

    private record Handler(Class<?> type, Method method) {

        static Handler of(HandlerMethod handler) {
            return new Handler(handler.getBeanType(), handler.getMethod());
        }
    }
}
