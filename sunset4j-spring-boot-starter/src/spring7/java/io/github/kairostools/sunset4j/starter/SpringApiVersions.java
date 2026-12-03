package io.github.kairostools.sunset4j.starter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.lang.reflect.Proxy;
import java.net.URI;
import java.time.Instant;
import java.time.LocalDate;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.ArrayList;
import java.util.Collection;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.http.HttpHeaders;
import org.springframework.web.accept.ApiVersionStrategy;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;

/**
 * Reads deprecations from Spring by letting it write its headers to a response that only records them. Spring keeps the
 * configured dates to itself, and this also works for deprecation handlers written by the application.
 */
final class SpringApiVersions implements ApiVersions {

    private static final Logger log = LoggerFactory.getLogger("sunset4j");
    private static final Pattern GUIDE =
            Pattern.compile("<([^>]*)>[^<]*;\\s*rel=\"?(?:deprecation|sunset)\"?", Pattern.CASE_INSENSITIVE);

    private final ApiVersionStrategy strategy;
    private final Collection<RequestMappingInfo> mappings;
    private final Set<Comparable<?>> known = new LinkedHashSet<>();

    SpringApiVersions(ApiVersionStrategy strategy, Collection<RequestMappingInfo> mappings, List<String> supported) {
        this.strategy = strategy;
        this.mappings = mappings;
        for (RequestMappingInfo mapping : mappings) {
            Comparable<?> version = mappedVersion(mapping);
            if (version != null) {
                known.add(version);
            }
        }
        supported.forEach(version -> known.add(strategy.parseVersion(version)));
        if (strategy.getDefaultVersion() != null) {
            known.add(strategy.getDefaultVersion());
        }
    }

    @Override
    public Comparable<?> mappedVersion(RequestMappingInfo info) {
        String version = info.getVersionCondition().getVersion();
        return version == null ? null : strategy.parseVersion(version);
    }

    @Override
    public List<Deprecation> deprecations(RequestMappingInfo info, HandlerMethod handler, String method, String pattern) {
        List<Deprecation> found = new ArrayList<>();
        for (Comparable<?> version : known) {
            if (!reaches(version, info, method, pattern)) {
                continue;
            }
            try {
                HttpHeaders headers = record(version, request(method, pattern), handler);
                if (headers.containsHeader("Deprecation") || headers.containsHeader("Sunset")) {
                    found.add(parse(version, headers));
                }
            } catch (RuntimeException e) {
                log.warn("Could not find out whether Spring deprecates version {} of {}, so Sunset4j does not track it.",
                        version, pattern, e);
            }
        }
        return found;
    }

    @Override
    public boolean isAnnounced(Object version, HttpServletRequest request, HandlerMethod handler) {
        return version.equals(strategy.resolveParseAndValidateVersion(request))
                && record((Comparable<?>) version, request, handler).containsHeader("Sunset");
    }

    @Override
    public void announce(Object version, HttpServletRequest request, HttpServletResponse response, HandlerMethod handler) {
        strategy.handleDeprecations((Comparable<?>) version, handler, request, response);
    }

    /** Whether requests for a version end up at this mapping and not at one for a closer version. */
    private boolean reaches(Comparable<?> version, RequestMappingInfo info, String method, String pattern) {
        Comparable<?> mapped = mappedVersion(info);
        if (mapped != null && (isFixed(info) ? !mapped.equals(version) : compare(mapped, version) > 0)) {
            return false;
        }
        for (RequestMappingInfo other : mappings) {
            Comparable<?> rival = mappedVersion(other);
            if (rival != null && compare(rival, version) <= 0 && (mapped == null || compare(rival, mapped) > 0)
                    && other.getPatternValues().contains(pattern) && accepts(other, method)) {
                return false;
            }
        }
        return true;
    }

    /** A trailing plus, which means "this version and later ones", only shows in the text form of the condition. */
    private static boolean isFixed(RequestMappingInfo info) {
        return !info.getVersionCondition().toString().contains("+");
    }

    private static boolean accepts(RequestMappingInfo info, String method) {
        Set<RequestMethod> methods = info.getMethodsCondition().getMethods();
        return methods.isEmpty() || (method != null && methods.contains(RequestMethod.resolve(method)));
    }

    @SuppressWarnings("unchecked")
    private static <V extends Comparable<V>> int compare(Comparable<?> a, Comparable<?> b) {
        return ((V) a).compareTo((V) b);
    }

    private HttpHeaders record(Comparable<?> version, HttpServletRequest request, HandlerMethod handler) {
        HttpHeaders headers = new HttpHeaders();
        HttpServletResponse response = proxy(HttpServletResponse.class, (name, args) -> {
            if (name.equals("setHeader")) {
                headers.set((String) args[0], (String) args[1]);
            } else if (name.equals("addHeader")) {
                headers.add((String) args[0], (String) args[1]);
            }
            return null;
        });
        strategy.handleDeprecations(version, handler, request, response);
        return headers;
    }

    private static Deprecation parse(Comparable<?> version, HttpHeaders headers) {
        String since = headers.getFirst("Deprecation");
        String sunset = headers.getFirst("Sunset");
        String links = String.join(", ", headers.getOrEmpty(HttpHeaders.LINK));
        Matcher guide = GUIDE.matcher(links);
        boolean hasLink = guide.find();
        return new Deprecation(version,
                since == null || !since.matches("@-?\\d+") ? null
                        : LocalDate.ofInstant(Instant.ofEpochSecond(Long.parseLong(since.substring(1))), ZoneOffset.UTC),
                sunset == null ? null : firstDayGone(Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(sunset))),
                hasLink, hasLink && isAbsolute(guide.group(1)) ? guide.group(1) : null);
    }

    private static LocalDate firstDayGone(Instant sunset) {
        LocalDate day = LocalDate.ofInstant(sunset, ZoneOffset.UTC);
        return day.atStartOfDay(ZoneOffset.UTC).toInstant().equals(sunset) ? day : day.plusDays(1);
    }

    private static boolean isAbsolute(String link) {
        try {
            URI uri = URI.create(link);
            return uri.getHost() != null && ("https".equals(uri.getScheme()) || "http".equals(uri.getScheme()));
        } catch (IllegalArgumentException e) {
            return false;
        }
    }

    /** Stands in for a request to the mapping, for deprecations that Spring limits to certain requests. */
    private static HttpServletRequest request(String method, String pattern) {
        Map<String, String> values = Map.of("getMethod", method == null ? "GET" : method,
                "getRequestURI", pattern, "getServletPath", pattern, "getContextPath", "");
        return proxy(HttpServletRequest.class, (name, args) -> values.get(name));
    }

    private static <T> T proxy(Class<T> type, Calls calls) {
        return type.cast(Proxy.newProxyInstance(SpringApiVersions.class.getClassLoader(), new Class<?>[] {type},
                (proxy, method, args) -> {
                    Object result = calls.answer(method.getName(), args);
                    Class<?> returned = method.getReturnType();
                    if (result == null && returned == boolean.class) {
                        return false;
                    }
                    if (result == null && returned == int.class) {
                        return 0;
                    }
                    return result == null && returned == long.class ? (Object) 0L : result;
                }));
    }

    private interface Calls {

        Object answer(String method, Object[] args);
    }
}
