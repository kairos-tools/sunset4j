package io.github.kairostools.sunset4j.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.junit.jupiter.api.Assertions.assertTimeoutPreemptively;

import java.net.URI;
import java.time.Clock;
import java.time.Duration;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.http.HttpHeaders;

@ExtendWith(OutputCaptureExtension.class)
class DeprecationWarnerTest {

    private Instant now = Instant.parse("2026-12-01T09:00:00Z");
    private final DeprecationWarner warner = new DeprecationWarner(Duration.ofHours(1), new Clock() {
        @Override
        public ZoneId getZone() {
            return ZoneOffset.UTC;
        }

        @Override
        public Clock withZone(ZoneId zone) {
            return this;
        }

        @Override
        public Instant instant() {
            return now;
        }
    });

    @Test
    void namesDateReplacementAndGuide(CapturedOutput output) {
        inspect("https://user:secret@users.internal/v1/users/42?email=jane@example.com",
                "Deprecation", "@1796083200", "Sunset", "Mon, 01 Mar 2027 00:00:00 GMT",
                "Link", "</v2/users/42>; rel=\"successor-version\"",
                "Link", "<https://docs.example.com/a,b>; type=\"text/html\"; rel=\"deprecation\"");
        assertThat(output).contains("GET https://users.internal/v1/users/42 is deprecated and sunsets on 2027-03-01 (90 days). "
                + "Use /v2/users/42. Guide: https://docs.example.com/a,b");
        assertThat(output).doesNotContain("secret").doesNotContain("jane");
    }

    @Test
    void copesWithPartialOrOddHeaders(CapturedOutput output) {
        inspect("http://a/1x", "Sunset", "Wed, 02 Dec 2026 00:00:00 GMT");
        inspect("http://a/2x", "Sunset", "Tue, 01 Dec 2026 00:00:00 GMT", "Deprecation", "true");
        inspect("http://a/3x", "Sunset", "Sun, 1 Nov 2026 00:00:00 GMT");
        inspect("http://a/4x", "Sunset", "soon");
        inspect("http://a/5x", "Deprecation", "true", "Link", "<broken", "Link", "<x>; rel=next");
        inspect("http://a/6x", "Deprecation", "true", "Link", "<https://g>; rel=sunset");
        assertThat(output)
                .contains("GET http://a/1x sunsets on 2026-12-02 (1 day).")
                .contains("GET http://a/2x is deprecated and reached its sunset date 2026-12-01 (today).")
                .contains("GET http://a/3x reached its sunset date 2026-11-01 (30 days ago).")
                .contains("GET http://a/4x is going away.")
                .contains("GET http://a/5x is deprecated.")
                .contains("GET http://a/6x is deprecated. Guide: https://g");
    }

    @Test
    void copesWithVeryLongLinkHeaders(CapturedOutput output) {
        inspect("http://a/b", "Deprecation", "true",
                "Link", "</v2>" + ";a".repeat(10_000) + "; rel=\"successor-version\"",
                "Link", "<https://g>" + "; a=\"b\"".repeat(10_000) + "; rel=deprecation");
        assertThat(output).contains("GET http://a/b is deprecated. Use /v2. Guide: https://g");
    }

    @Test
    void readsMalformedLinkHeadersQuickly(CapturedOutput output) {
        assertTimeoutPreemptively(Duration.ofSeconds(5), () -> inspect("http://a/b", "Deprecation", "true",
                "Link", "</v2>; rel=\"successor-version\"", "Link", "<".repeat(100_000)));
        assertThat(output).contains("GET http://a/b is deprecated. Use /v2.");
    }

    @Test
    void staysSilentForOtherResponses(CapturedOutput output) {
        inspect("http://a/b", "Link", "</v2>; rel=\"successor-version\"");
        assertThat(output).doesNotContain("http://a/b");
    }

    @Test
    void warnsOncePerRouteAndInterval(CapturedOutput output) {
        for (String user : List.of("anna", "ben", "chris")) {
            inspect("http://a/users/" + user, "Deprecation", "@1", "Sunset4j-Route", "GET /users/{name}");
        }
        inspect("http://b/users/anna", "Deprecation", "@1", "Sunset4j-Route", "GET /users/{name}");
        assertThat(warnings(output)).isEqualTo(2);

        now = now.plus(Duration.ofMinutes(59));
        inspect("http://a/users/anna", "Deprecation", "@1", "Sunset4j-Route", "GET /users/{name}");
        assertThat(warnings(output)).isEqualTo(2);

        now = now.plus(Duration.ofMinutes(1));
        inspect("http://a/users/anna", "Deprecation", "@1", "Sunset4j-Route", "GET /users/{name}");
        assertThat(warnings(output)).isEqualTo(3);
    }

    @Test
    void recognisesIdsInPathsWhenTheServerNamesNoRoute(CapturedOutput output) {
        inspect("http://a/users/42", "Deprecation", "@1");
        inspect("http://a/users/43", "Deprecation", "@1");
        inspect("http://a/users/3f2504e0-4f89-11d3-9a0c-0305e82c3301", "Deprecation", "@1");
        inspect("http://a/users/01ARZ3NDEKTSV4RRFFQ69G5FAV", "Deprecation", "@1");
        assertThat(warnings(output)).isEqualTo(1);
        inspect("http://a/orders/42", "Deprecation", "@1");
        assertThat(warnings(output)).isEqualTo(2);
    }

    @Test
    void remembersALimitedNumberOfEndpoints(CapturedOutput output) {
        for (int i = 0; i < 1100; i++) {
            inspect("http://a/page-" + i, "Deprecation", "@1");
        }
        assertThat(warnings(output)).isEqualTo(1000);
        now = now.plus(Duration.ofHours(1));
        inspect("http://a/fresh", "Deprecation", "@1");
        assertThat(warnings(output)).isEqualTo(1001);
    }

    @Test
    void reportsPathPatternsWithoutPersonalData() {
        List<String> calls = new ArrayList<>();
        DeprecationWarner counting = new DeprecationWarner(Duration.ofHours(1), Clock.systemUTC(),
                (host, method, path, sunset) -> calls.add(host + " " + method + " " + path + " " + sunset));
        HttpHeaders headers = new HttpHeaders();
        headers.add("Sunset", "Mon, 01 Mar 2027 00:00:00 GMT");
        counting.inspect("GET", URI.create("http://a/users/jane@example.com/orders/7?q=1"), headers);
        counting.inspect("GET", URI.create("http://a/users/jane%40example.com"), headers);
        counting.inspect("GET", URI.create("http://a"), headers);
        headers.set("Sunset4j-Route", "* /users/{name}");
        headers.set("Sunset", "soon");
        counting.inspect("POST", URI.create("http://a/users/jane"), headers);
        headers.set("Sunset4j-Route", "nonsense");
        counting.inspect("POST", URI.create("http://a/users/5"), headers);
        assertThat(calls).containsExactly("a GET /users/{}/orders/{} 2027-03-01", "a GET /users/{} 2027-03-01",
                "a GET / 2027-03-01", "a POST /users/{name} unknown", "a POST /users/{} unknown");
    }

    @Test
    void neverThrows() {
        warner.inspect("GET", URI.create("http://a"), null);
    }

    private void inspect(String uri, String... headers) {
        HttpHeaders all = new HttpHeaders();
        for (int i = 0; i < headers.length; i += 2) {
            all.add(headers[i], headers[i + 1]);
        }
        warner.inspect("GET", URI.create(uri), all);
    }

    private static int warnings(CapturedOutput output) {
        return output.getAll().split("is deprecated", -1).length - 1;
    }
}
