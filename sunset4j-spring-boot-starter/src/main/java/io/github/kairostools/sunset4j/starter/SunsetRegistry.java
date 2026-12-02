package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.Sunset;
import io.github.kairostools.sunset4j.core.InvalidSunsetException;
import io.github.kairostools.sunset4j.core.SunsetPolicy;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.SmartInitializingSingleton;
import org.springframework.core.annotation.AnnotatedElementUtils;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;

/** Finds {@link Sunset} endpoints once at startup. */
class SunsetRegistry implements SmartInitializingSingleton {

    private static final Logger log = LoggerFactory.getLogger("sunset4j");

    private final ObjectProvider<RequestMappingInfoHandlerMapping> handlerMappings;
    private volatile Map<Handler, List<RetiringEndpoint>> byHandler = Map.of();
    private volatile List<RetiringEndpoint> endpoints = List.of();

    SunsetRegistry(ObjectProvider<RequestMappingInfoHandlerMapping> handlerMappings) {
        this.handlerMappings = handlerMappings;
    }

    @Override
    public void afterSingletonsInstantiated() {
        Map<Handler, List<RetiringEndpoint>> found = new HashMap<>();
        Set<String> problems = new TreeSet<>();
        handlerMappings.orderedStream().forEach(mapping -> mapping.getHandlerMethods().forEach((info, method) -> {
            Sunset sunset = findSunset(method);
            if (sunset == null) {
                return;
            }
            try {
                SunsetPolicy policy = SunsetPolicy.parse(
                        sunset.date(), sunset.deprecatedSince(), sunset.replacement(), sunset.docs());
                found.computeIfAbsent(Handler.of(method), h -> new ArrayList<>()).addAll(endpoints(info, policy));
            } catch (InvalidSunsetException e) {
                problems.add(method.getShortLogMessage() + ": " + e.getMessage());
            }
        }));
        if (!problems.isEmpty()) {
            throw new InvalidSunsetException("Invalid @Sunset on " + String.join("; ", problems));
        }
        byHandler = Map.copyOf(found);
        endpoints = found.values().stream().flatMap(Collection::stream)
                .sorted(Comparator.comparing(e -> e.endpoint().route())).toList();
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
    RetiringEndpoint find(HandlerMethod handler, String requestMethod, Object requestPattern) {
        List<RetiringEndpoint> candidates = byHandler.get(Handler.of(handler));
        if (candidates == null) {
            return null;
        }
        String pattern = requestPattern == null ? "" : requestPattern.toString();
        for (RetiringEndpoint candidate : candidates) {
            if (candidate.matches(requestMethod, pattern)) {
                return candidate;
            }
        }
        return candidates.get(0);
    }

    private static Sunset findSunset(HandlerMethod method) {
        Sunset onMethod = method.getMethodAnnotation(Sunset.class);
        return onMethod != null ? onMethod
                : AnnotatedElementUtils.findMergedAnnotation(method.getBeanType(), Sunset.class);
    }

    private static List<RetiringEndpoint> endpoints(RequestMappingInfo info, SunsetPolicy policy) {
        List<RetiringEndpoint> result = new ArrayList<>();
        for (String pattern : info.getPatternValues()) {
            Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
            if (methods.isEmpty()) {
                result.add(new RetiringEndpoint(null, pattern, policy));
            }
            for (RequestMethod method : methods) {
                result.add(new RetiringEndpoint(method.name(), pattern, policy));
            }
        }
        return result;
    }

    private record Handler(Class<?> type, Method method) {

        static Handler of(HandlerMethod handler) {
            return new Handler(handler.getBeanType(), handler.getMethod());
        }
    }
}
