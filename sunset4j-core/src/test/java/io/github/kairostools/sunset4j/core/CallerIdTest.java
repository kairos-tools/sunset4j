package io.github.kairostools.sunset4j.core;

import static org.assertj.core.api.Assertions.assertThat;

import org.junit.jupiter.api.Test;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.junit.jupiter.params.provider.NullSource;
import org.junit.jupiter.params.provider.ValueSource;

class CallerIdTest {

    @ParameterizedTest
    @ValueSource(strings = {
        "billing-svc", "payments:core", "urn:service:billing", "Billing Service",
        "3f2504e0-4f89-11d3-9a0c-0305e82c3301", "1h57kf5cpq17m0eml12EXAMPLE",
        "spiffe://prod/ns/billing/sa/billing"})
    void keepsIdentifiers(String id) {
        assertThat(CallerId.clean(id)).contains(id);
    }

    @Test
    void prefersPrivacyWhenAnIdCouldBeAnIpv6Address() {
        assertThat(CallerId.clean("a:b:c")).isEmpty();
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
        "", "  ", "jane@example.com", "10.0.0.7", "10.0.0.7:8080", "::1", "2001:db8::8a2e:370:7334", "[::1]:80",
        "Bearer abc", "basic dXNlcjpwYXNz", "eyJhbGciOiJIUzI1NiJ9.e30.sig",
        "ghp_0123456789abcdefghijABCDEFGHIJ012345", "da39a3ee5e6b4b0d3255bfef95601890afd80709"})
    void rejectsSensitiveOrEmptyValues(String raw) {
        assertThat(CallerId.clean(raw)).isEmpty();
    }

    @Test
    void rejectsOverlongValuesInsteadOfShorteningThem() {
        assertThat(CallerId.clean("a-".repeat(64))).isPresent();
        assertThat(CallerId.clean("a-".repeat(64) + "b")).isEmpty();
    }

    @Test
    void neutralisesCharactersThatCouldForgeLogLines() {
        assertThat(CallerId.clean("a\r\nb\"c\u202e")).contains("a__b_c_");
    }

    @ParameterizedTest
    @CsvSource({
        "'mobile-ios/4.2 (iPhone; iOS 19)', mobile-ios/4.2",
        "'billing-svc', billing-svc",
        "'billing-svc/1.0 Java/17', billing-svc/1.0"})
    void trimsUserAgent(String userAgent, String expected) {
        assertThat(CallerId.fromUserAgent(userAgent)).contains(expected);
    }

    @ParameterizedTest
    @NullSource
    @ValueSource(strings = {
        "", "Java/17.0.10", "Java-http-client/21", "Apache-HttpClient/5.3 (Java/17)", "curl/8.7.1", "ReactorNetty/1.2",
        "Mozilla/5.0 (Macintosh)", "(only a comment)", "app/1 (contact ops@example.com)", "10.1.1.1"})
    void ignoresUserAgentsThatDoNotNameACaller(String userAgent) {
        assertThat(CallerId.fromUserAgent(userAgent)).isEmpty();
    }
}
