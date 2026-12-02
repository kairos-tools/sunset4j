package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.CallerId;
import jakarta.servlet.http.HttpServletRequest;
import java.security.cert.X509Certificate;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.function.Function;
import javax.naming.InvalidNameException;
import javax.naming.ldap.LdapName;
import javax.naming.ldap.Rdn;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.server.resource.authentication.AbstractOAuth2TokenAuthenticationToken;
import org.springframework.util.ClassUtils;

/** Tries the configured sources in order and takes the first that yields a usable name. */
final class ConfiguredCallerResolver implements CallerResolver {

    private static final String CERTIFICATE_ATTRIBUTE = "jakarta.servlet.request.X509Certificate";
    private static final boolean OAUTH_PRESENT = ClassUtils.isPresent(
            "org.springframework.security.oauth2.server.resource.authentication.AbstractOAuth2TokenAuthenticationToken",
            ConfiguredCallerResolver.class.getClassLoader());

    private final List<Function<HttpServletRequest, Optional<String>>> sources = new ArrayList<>();

    ConfiguredCallerResolver(Sunset4jProperties.CallerIdentity config) {
        for (String source : config.sources()) {
            if (source.equals("oauth-client-id")) {
                if (OAUTH_PRESENT) {
                    sources.add(request -> OAuth.clientId(config.oauthClaims()));
                }
            } else if (source.startsWith("header:") && source.length() > "header:".length()) {
                String header = source.substring("header:".length()).trim();
                sources.add(request -> CallerId.clean(request.getHeader(header)));
            } else if (source.equals("mtls")) {
                sources.add(request -> certificateName(request.getAttribute(CERTIFICATE_ATTRIBUTE)));
            } else if (source.equals("user-agent")) {
                sources.add(request -> CallerId.fromUserAgent(request.getHeader("User-Agent")));
            } else {
                throw new IllegalArgumentException("Unknown entry '" + source + "' in sunset4j.caller-id.sources. "
                        + "Use oauth-client-id, header:<name>, mtls or user-agent.");
            }
        }
    }

    @Override
    public String resolve(HttpServletRequest request) {
        for (Function<HttpServletRequest, Optional<String>> source : sources) {
            Optional<String> caller = source.apply(request);
            if (caller.isPresent()) {
                return caller.get();
            }
        }
        return CallerId.UNKNOWN;
    }

    private static Optional<String> certificateName(Object attribute) {
        if (!(attribute instanceof X509Certificate[] chain) || chain.length == 0) {
            return Optional.empty();
        }
        try {
            for (Rdn rdn : new LdapName(chain[0].getSubjectX500Principal().getName()).getRdns()) {
                if (rdn.getType().equalsIgnoreCase("CN")) {
                    return CallerId.clean(rdn.getValue().toString());
                }
            }
        } catch (InvalidNameException e) {
            // Not a name we can use; the next source may do better.
        }
        return Optional.empty();
    }

    /** Kept apart so that Spring Security stays optional. */
    private static final class OAuth {

        static Optional<String> clientId(List<String> claims) {
            Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
            if (authentication instanceof AbstractOAuth2TokenAuthenticationToken<?> token) {
                for (String claim : claims) {
                    if (token.getTokenAttributes().get(claim) instanceof String value) {
                        Optional<String> id = CallerId.clean(value);
                        if (id.isPresent()) {
                            return id;
                        }
                    }
                }
            }
            return Optional.empty();
        }
    }
}
