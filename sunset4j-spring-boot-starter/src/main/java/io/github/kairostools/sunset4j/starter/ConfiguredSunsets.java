package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.InvalidSunsetException;
import io.github.kairostools.sunset4j.core.SunsetPolicy;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Locale;
import java.util.regex.Pattern;
import org.springframework.http.server.PathContainer;
import org.springframework.web.bind.annotation.RequestMethod;
import org.springframework.web.util.pattern.PathPattern;
import org.springframework.web.util.pattern.PathPatternParser;

/** The entries of {@code sunset4j.endpoints}, matched against the application's mappings. */
final class ConfiguredSunsets {

    private static final Pattern REST_VARIABLE = Pattern.compile("\\{\\*[^}/]+}");
    private static final Pattern VARIABLE = Pattern.compile("\\{[^{}/]+(\\{[^{}/]*}[^{}/]*)*}");

    private final List<Entry> entries = new ArrayList<>();

    /** @param problems receives a message for each entry that cannot be right */
    ConfiguredSunsets(List<Sunset4jProperties.Endpoint> endpoints, Collection<String> problems) {
        for (int i = 0; i < endpoints.size(); i++) {
            Sunset4jProperties.Endpoint endpoint = endpoints.get(i);
            String name = "sunset4j.endpoints[" + i + "]";
            try {
                entries.add(new Entry(name, method(endpoint.method()), path(endpoint.path()), SunsetPolicy.parse(
                        endpoint.date(), endpoint.deprecatedSince(), endpoint.replacement(), endpoint.docs())));
            } catch (InvalidSunsetException e) {
                problems.add(name + ": " + e.getMessage());
            }
        }
    }

    /**
     * The entries that apply to one method and pattern of a mapping, in order.
     *
     * @param method the mapping's method, or null if it accepts any
     */
    List<Entry> find(String method, String pattern) {
        PathContainer path = PathContainer.parsePath(withoutNames(pattern));
        List<Entry> found = new ArrayList<>();
        for (Entry entry : entries) {
            if ((entry.method == null || method == null || entry.method.equals(method)) && entry.pattern.matches(path)) {
                entry.used = true;
                found.add(entry);
                if (entry.method == null || entry.method.equals(method)) {
                    // Later entries have nothing left to apply to.
                    break;
                }
            }
        }
        return found;
    }

    List<String> unused() {
        return entries.stream().filter(entry -> !entry.used).map(entry -> entry.name).toList();
    }

    private static String method(String method) {
        if (method == null || method.isBlank()) {
            return null;
        }
        String name = method.trim().toUpperCase(Locale.ROOT);
        if (RequestMethod.resolve(name) == null) {
            throw new InvalidSunsetException("method '" + method + "' is not an HTTP method");
        }
        return name;
    }

    private static PathPattern path(String path) {
        if (path == null || !path.startsWith("/")) {
            throw new InvalidSunsetException("path '" + (path == null ? "" : path) + "' does not start with /");
        }
        try {
            return PathPatternParser.defaultInstance.parse(withoutNames(path));
        } catch (IllegalArgumentException e) {
            throw new InvalidSunsetException("path '" + path + "' is not a valid path pattern: " + e.getMessage());
        }
    }

    /** Variables may have other names in the mapping, but {@code {id}} must not match a fixed segment like "me". */
    private static String withoutNames(String pattern) {
        return VARIABLE.matcher(REST_VARIABLE.matcher(pattern).replaceAll("/~rest~")).replaceAll("~variable~");
    }

    /** One entry. */
    static final class Entry {

        private final String name;
        private final String method;
        private final PathPattern pattern;
        private final SunsetPolicy policy;
        private boolean used;

        private Entry(String name, String method, PathPattern pattern, SunsetPolicy policy) {
            this.name = name;
            this.method = method;
            this.pattern = pattern;
            this.policy = policy;
        }

        /** The only method the entry applies to, or null. */
        String method() {
            return method;
        }

        SunsetPolicy policy() {
            return policy;
        }
    }
}
