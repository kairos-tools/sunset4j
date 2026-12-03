package io.github.kairostools.sunset4j.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;
import static org.mockito.Mockito.when;

import java.security.cert.X509Certificate;
import java.util.List;
import java.util.Map;
import javax.security.auth.x500.X500Principal;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.oauth2.jwt.Jwt;
import org.springframework.security.oauth2.server.resource.authentication.JwtAuthenticationToken;

class ConfiguredCallerResolverTest {

    private final ConfiguredCallerResolver resolver = resolver("oauth-client-id", "header:X-Client-Id", "mtls", "user-agent");
    private final MockHttpServletRequest request = new MockHttpServletRequest();

    @AfterEach
    void signOut() {
        SecurityContextHolder.clearContext();
    }

    @Test
    void takesTheFirstUsableSource() {
        assertThat(resolver.resolve(request)).isEqualTo("unknown");
        request.addHeader("User-Agent", "agent/1");
        assertThat(resolver.resolve(request)).isEqualTo("agent/1");
        presentCertificate("CN=cert-svc,OU=Payments,O=Example");
        assertThat(resolver.resolve(request)).isEqualTo("cert-svc");
        request.addHeader("X-Client-Id", "header-svc");
        assertThat(resolver.resolve(request)).isEqualTo("header-svc");
        signIn(Map.of("azp", "token-svc"));
        assertThat(resolver.resolve(request)).isEqualTo("token-svc");
    }

    @Test
    void respectsTheConfiguredOrder() {
        request.addHeader("User-Agent", "agent/1");
        request.addHeader("X-App", "app");
        assertThat(resolver("user-agent", "header:X-App").resolve(request)).isEqualTo("agent/1");
    }

    @Test
    void skipsUnsafeValues() {
        signIn(Map.of("client_id", "jane@example.com", "azp", "portal"));
        assertThat(resolver.resolve(request)).isEqualTo("portal");
        signIn(Map.of("client_id", List.of("odd")));
        request.addHeader("X-Client-Id", "10.0.0.7");
        presentCertificate("O=No common name");
        assertThat(resolver.resolve(request)).isEqualTo("unknown");
    }

    @Test
    void takesTheMostSpecificNameOfACertificate() {
        presentCertificate("CN=billing,CN=Users,DC=corp,DC=example");
        assertThat(resolver.resolve(request)).isEqualTo("billing");
        presentCertificate("CN=billing+SERIALNUMBER=12,O=Example");
        assertThat(resolver.resolve(request)).isEqualTo("billing");
        presentCertificate("SERIALNUMBER=12+CN=billing,O=Example");
        assertThat(resolver.resolve(request)).isEqualTo("billing");
        presentCertificate("OU=Payments,CN=billing,O=Example");
        assertThat(resolver.resolve(request)).isEqualTo("billing");
    }

    @Test
    void doesNotFallBackToALessSpecificName() {
        presentCertificate("CN=jane@example.com,CN=Users,DC=corp");
        assertThat(resolver.resolve(request)).isEqualTo("unknown");
    }

    private static ConfiguredCallerResolver resolver(String... sources) {
        return new ConfiguredCallerResolver(
                new Sunset4jProperties.CallerIdentity(List.of(sources), List.of("client_id", "azp", "cid")));
    }

    private static void signIn(Map<String, Object> claims) {
        Jwt jwt = Jwt.withTokenValue("token").header("alg", "none").claims(c -> c.putAll(claims)).build();
        SecurityContextHolder.getContext().setAuthentication(new JwtAuthenticationToken(jwt));
    }

    private void presentCertificate(String subject) {
        X509Certificate certificate = mock(X509Certificate.class);
        when(certificate.getSubjectX500Principal()).thenReturn(new X500Principal(subject));
        request.setAttribute("jakarta.servlet.request.X509Certificate", new X509Certificate[] {certificate});
    }
}
