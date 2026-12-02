package io.github.itsmykairos.sunset4j.core;

import java.util.Locale;
import java.util.Optional;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Turns raw request data into a caller name that is safe to log, count and report. Anything that looks like a
 * credential, an email or an IP address is rejected rather than shortened, so no part of it can leak.
 */
public final class CallerId {

    /** Calls that carry no usable identity. */
    public static final String UNKNOWN = "unknown";

    /** Calls from callers beyond the configured caps. */
    public static final String OTHER = "other";

    private static final int MAX_LENGTH = 128;
    private static final Pattern IPV4 = Pattern.compile("\\d{1,3}(\\.\\d{1,3}){3}(:\\d+)?");
    private static final Pattern IPV6 = Pattern.compile("\\[?[0-9a-fA-F]*:[0-9a-fA-F]*:[0-9a-fA-F:.]*(%\\w+)?]?(:\\d+)?");
    private static final Pattern AUTH_SCHEME = Pattern.compile("(?i)(bearer|basic|digest|negotiate)\\s.*");
    private static final Pattern LONG_RUN = Pattern.compile("[A-Za-z0-9_]{40,}");
    private static final Pattern DIGIT = Pattern.compile("\\d");
    private static final Pattern UNSAFE = Pattern.compile("[^A-Za-z0-9 ._:/+-]");
    private static final Pattern PRODUCT =
            Pattern.compile("\\s*([A-Za-z0-9!#$%&'*+.^_`|~-]+)(?:/([A-Za-z0-9!#$%&'*+.^_`|~-]+))?.*", Pattern.DOTALL);

    /** Products that name an HTTP library, tool or browser engine, not the service that is calling. */
    private static final Set<String> GENERIC_PRODUCTS = Set.of(
            "java", "java-http-client", "apache-httpclient", "apache-httpasyncclient", "jakarta", "okhttp",
            "reactornetty", "jetty", "netty", "dalvik", "axios", "node", "node-fetch", "undici", "got",
            "python-requests", "python-urllib", "python-urllib3", "python-httpx", "python", "aiohttp",
            "go-http-client", "ruby", "faraday", "php", "guzzlehttp", "restsharp", "curl", "wget", "httpie",
            "postmanruntime", "insomnia", "mozilla", "opera");

    private CallerId() {
    }

    /** Cleans a declared identifier such as a client ID, header value or certificate name. */
    public static Optional<String> clean(String raw) {
        if (raw == null) {
            return Optional.empty();
        }
        String value = raw.trim();
        if (value.isEmpty() || value.length() > MAX_LENGTH || looksSensitive(value)) {
            return Optional.empty();
        }
        return Optional.of(UNSAFE.matcher(value).replaceAll("_"));
    }

    /** Reduces a User-Agent to {@code product/version}, or to nothing if it only names an HTTP library. */
    public static Optional<String> fromUserAgent(String userAgent) {
        if (userAgent == null || looksSensitive(userAgent.trim())) {
            return Optional.empty();
        }
        Matcher matcher = PRODUCT.matcher(userAgent);
        if (!matcher.matches() || GENERIC_PRODUCTS.contains(matcher.group(1).toLowerCase(Locale.ROOT))) {
            return Optional.empty();
        }
        String version = matcher.group(2);
        return clean(version == null ? matcher.group(1) : matcher.group(1) + "/" + version);
    }

    private static boolean looksSensitive(String value) {
        return value.indexOf('@') >= 0
                || value.startsWith("eyJ")
                || AUTH_SCHEME.matcher(value).matches()
                || IPV4.matcher(value).matches()
                || IPV6.matcher(value).matches()
                || hasSecretLikeRun(value);
    }

    private static boolean hasSecretLikeRun(String value) {
        Matcher matcher = LONG_RUN.matcher(value);
        while (matcher.find()) {
            if (DIGIT.matcher(matcher.group()).find()) {
                return true;
            }
        }
        return false;
    }
}
