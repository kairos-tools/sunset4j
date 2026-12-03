package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.SunsetEndpoint;
import io.github.kairostools.sunset4j.core.SunsetPolicy;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.time.ZoneOffset;
import java.time.format.DateTimeFormatter;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import org.springframework.web.util.UriUtils;

/** A deprecated endpoint with everything about its responses that can be worked out at startup. */
final class RetiringEndpoint {

    // RFC_1123_DATE_TIME writes one-digit days, which HTTP does not allow.
    private static final DateTimeFormatter HTTP_DATE =
            DateTimeFormatter.ofPattern("EEE, dd MMM yyyy HH:mm:ss 'GMT'", Locale.US).withZone(ZoneOffset.UTC);
    private static final Pattern VARIABLE = Pattern.compile("\\{(\\*?)([^{}/:]+)(:[^/]*)?}");
    private static final Pattern HEADER_SAFE = Pattern.compile("[\\x20-\\x7e]+");

    private final SunsetEndpoint endpoint;
    private final String method;
    private final String pattern;
    private final String deprecationHeader;
    private final String sunsetHeader;
    private final String docsLink;
    private final Throttle pastSunsetWarning = new Throttle(Duration.ofHours(1).toMillis());
    private final Throttle brownoutNotice = new Throttle(Duration.ofHours(1).toMillis());

    /**
     * @param method the HTTP method, or null if the mapping accepts any
     */
    RetiringEndpoint(String method, String pattern, SunsetPolicy policy) {
        this.method = method;
        this.pattern = pattern;
        this.endpoint = new SunsetEndpoint((method == null ? "*" : method) + " " + pattern, policy);
        this.sunsetHeader = HTTP_DATE.format(policy.sunsetInstant());
        this.deprecationHeader = policy.deprecatedSince() == null ? null
                : "@" + policy.deprecatedSince().atStartOfDay(ZoneOffset.UTC).toEpochSecond();
        this.docsLink = policy.docs() == null ? null : "<" + policy.docs() + ">; rel=\"deprecation\"";
    }

    boolean matches(String requestMethod, String requestPattern) {
        return pattern.equals(requestPattern) && (method == null || method.equals(requestMethod)
                || (method.equals("GET") && requestMethod.equals("HEAD")));
    }

    /** Replacement variables that the route cannot supply. */
    Set<String> unfillableVariables() {
        Set<String> missing = new TreeSet<>();
        if (policy().replacement() != null) {
            Matcher wanted = VARIABLE.matcher(policy().replacement());
            while (wanted.find()) {
                missing.add(wanted.group(2));
            }
            Matcher available = VARIABLE.matcher(pattern);
            while (available.find()) {
                missing.remove(available.group(2));
            }
        }
        return missing;
    }

    /** The replacement for one concrete request, or null if there is none or a variable is missing. */
    String replacementFor(String contextPath, Map<String, String> variables) {
        String template = policy().replacement();
        if (template == null) {
            return null;
        }
        StringBuilder href = new StringBuilder(template.startsWith("/") ? contextPath : "");
        Matcher matcher = VARIABLE.matcher(template);
        while (matcher.find()) {
            String value = variables.get(matcher.group(2));
            if (value == null) {
                return null;
            }
            String encoded = matcher.group(1).isEmpty()
                    ? UriUtils.encode(value, StandardCharsets.UTF_8)
                    : UriUtils.encodePath(value, StandardCharsets.UTF_8);
            matcher.appendReplacement(href, Matcher.quoteReplacement(encoded));
        }
        return matcher.appendTail(href).toString();
    }

    SunsetEndpoint endpoint() {
        return endpoint;
    }

    SunsetPolicy policy() {
        return endpoint.policy();
    }

    String deprecationHeader() {
        return deprecationHeader;
    }

    String sunsetHeader() {
        return sunsetHeader;
    }

    String docsLink() {
        return docsLink;
    }

    boolean hasHeaderSafeRoute() {
        return HEADER_SAFE.matcher(endpoint.route()).matches();
    }

    Throttle pastSunsetWarning() {
        return pastSunsetWarning;
    }

    Throttle brownoutNotice() {
        return brownoutNotice;
    }
}
