package io.github.kairostools.sunset4j.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.tuple;

import io.github.kairostools.sunset4j.core.UsageCounter;
import io.github.kairostools.sunset4j.core.UsageCounter.CallerUsage;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class ProviderTest {

    private static final Instant AFTER_SUNSET = Instant.parse("2027-03-01T00:00:00Z");

    private TestApp app;

    @BeforeEach
    void start() {
        app = TestApp.start();
    }

    @AfterEach
    void stop() {
        app.close();
    }

    @Test
    void announcesTheSunset() {
        HttpResponse<String> response = app.get("/v1/users/42");

        assertThat(response.statusCode()).isEqualTo(200);
        assertThat(response.body()).isEqualTo("v1 42");
        assertThat(response.headers().firstValue("Deprecation")).contains("@1796083200");
        assertThat(response.headers().firstValue("Sunset")).contains("Mon, 01 Mar 2027 00:00:00 GMT");
        assertThat(response.headers().allValues("Link")).containsExactly(
                "</v2/users/42>; rel=\"successor-version\"",
                "<https://docs.example.com/migrate-users>; rel=\"deprecation\"");
        assertThat(response.headers().firstValue("Sunset4j-Route")).contains("GET /v1/users/{id}");
    }

    @Test
    void leavesOtherEndpointsAlone() {
        assertThat(app.get("/v2/users/42").headers().map()).doesNotContainKeys("deprecation", "sunset", "link", "sunset4j-route");
    }

    @Test
    void encodesPathVariablesInTheReplacement() {
        assertThat(app.get("/v1/users/a%3Eb%20%C3%A9").headers().firstValue("Link"))
                .contains("</v2/users/a%3Eb%20%C3%A9>; rel=\"successor-version\"");
        assertThat(app.get("/v1/files/a/b%20c").headers().firstValue("Link"))
                .contains("</v2/files/a/b%20c>; rel=\"successor-version\"");
        assertThat(app.get("/v1/pages/a/b%20c").headers().firstValue("Link"))
                .contains("</v2/pages/a/b%20c>; rel=\"successor-version\"");
        assertThat(app.get("/v1/pages").headers().firstValue("Link")).contains("</v2/pages/>; rel=\"successor-version\"");
        assertThat(app.get("/v1/pages/").headers().firstValue("Link")).contains("</v2/pages/>; rel=\"successor-version\"");
    }

    @Test
    void omitsHeadersItHasNoValuesFor(CapturedOutput output) {
        HttpResponse<String> response = app.get("/legacy/a");
        assertThat(response.headers().firstValue("Sunset")).contains("Tue, 01 Jun 2027 00:00:00 GMT");
        assertThat(response.headers().map()).doesNotContainKeys("deprecation", "link");
        assertThat(output).contains("GET /legacy/a has no path variable [missing]");
    }

    @Test
    void methodAnnotationReplacesClassAnnotation() {
        assertThat(app.send("DELETE", "/legacy/a", null).headers().firstValue("Sunset"))
                .contains("Fri, 15 Jan 2027 00:00:00 GMT");
    }

    @Test
    void keepsHeadersOnErrorResponses() {
        HttpResponse<String> response = app.get("/v1/broken");
        assertThat(response.statusCode()).isEqualTo(500);
        assertThat(response.headers().firstValue("Sunset")).isPresent();
    }

    @Test
    void countsEachCallerOncePerCall() {
        app.get("/v1/async", "X-Client-Id", "billing-svc");
        app.get("/v1/async", "User-Agent", "mobile-ios/4.2 (iPhone)");
        app.get("/v1/async");
        app.send("HEAD", "/v1/async", null, "X-Client-Id", "billing-svc");

        assertThat(usage("GET /v1/async")).extracting(CallerUsage::caller, CallerUsage::calls)
                .containsExactly(
                        tuple("billing-svc", 2L),
                        tuple("mobile-ios/4.2", 1L),
                        tuple("unknown", 1L));
    }

    @Test
    void tellsRoutesOfOneMethodApart() {
        app.get("/legacy/b");
        app.send("POST", "/legacy/any", null);
        assertThat(usage("GET /legacy/a")).isEmpty();
        assertThat(usage("GET /legacy/b")).hasSize(1);
        assertThat(usage("* /legacy/any")).hasSize(1);
    }

    @Test
    void refusesCallsAfterTheSunsetDate() {
        app.clock().now = AFTER_SUNSET.minusMillis(1);
        assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(200);

        app.clock().now = AFTER_SUNSET;
        HttpResponse<String> response = app.get("/v1/users/42", "X-Client-Id", "billing-svc");

        assertThat(response.statusCode()).isEqualTo(410);
        assertThat(response.headers().firstValue("Content-Type")).hasValueSatisfying(
                type -> assertThat(type).startsWith("application/problem+json"));
        assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
        assertThat(response.headers().firstValue("Sunset")).isPresent();
        assertThat(response.body()).isEqualTo("{\"type\":\"https://docs.example.com/migrate-users\","
                + "\"title\":\"Endpoint retired\",\"status\":410,"
                + "\"detail\":\"GET /v1/users/{id} was retired on 2027-03-01. Use /v2/users/{id}.\","
                + "\"replacement\":\"/v2/users/42\"}");
        assertThat(usage("GET /v1/users/{id}").stream().filter(u -> u.caller().equals("billing-svc")))
                .extracting(CallerUsage::refused).containsExactly(1L);
        assertThat(app.get("/v2/users/42").statusCode()).isEqualTo(200);
    }

    @Test
    void offSwitchWorksAtRuntime(CapturedOutput output) {
        app.clock().now = AFTER_SUNSET;
        assertThat(app.get("/actuator/sunsetenforcement").body()).isEqualTo("{\"enabled\":true,\"source\":\"property\"}");

        assertThat(app.send("POST", "/actuator/sunsetenforcement", "{\"enabled\":false}").body())
                .isEqualTo("{\"enabled\":false,\"source\":\"override\"}");
        assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(200);
        assertThat(app.get("/v1/users/43").statusCode()).isEqualTo(200);
        assertThat(output.getOut().split("passed its sunset date", -1)).hasSize(2);

        app.send("DELETE", "/actuator/sunsetenforcement", null);
        assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(410);
    }

    @Test
    void offSwitchPropertyIsReadLive() {
        app.clock().now = AFTER_SUNSET;
        System.setProperty("sunset4j.enforcement.enabled", "false");
        try {
            assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(200);
            System.setProperty("sunset4j.enforcement.enabled", "nonsense");
            assertThat(app.get("/v1/users/42").statusCode()).as("serves when unsure").isEqualTo(200);
        } finally {
            System.clearProperty("sunset4j.enforcement.enabled");
        }
        assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(410);
    }

    @Test
    void reportsUsage() {
        app.get("/v1/users/1", "X-Client-Id", "billing-svc");
        app.get("/v1/users/2", "X-Client-Id", "billing-svc");
        app.clock().now = Instant.parse("2026-12-01T21:58:04Z");
        app.get("/v1/users/3");

        String report = app.get("/actuator/deprecations").body();

        assertThat(report).startsWith("{\"scope\":\"instance\",\"trackingSince\":\"2026-12-01T09:00:00Z\",\"internalErrors\":0,\"brownouts\":\"off\",");
        assertThat(report).contains("{\"endpoint\":\"GET /v1/users/{id}\",\"deprecatedSince\":\"2026-12-01\","
                + "\"sunset\":\"2027-03-01\",\"daysLeft\":90,\"replacement\":\"/v2/users/{id}\","
                + "\"docs\":\"https://docs.example.com/migrate-users\",\"brownoutShare\":0.0,\"callers\":["
                + "{\"id\":\"billing-svc\",\"calls\":2,\"refused\":0,"
                + "\"firstSeen\":\"2026-12-01T09:00:00Z\",\"lastSeen\":\"2026-12-01T09:00:00Z\"},"
                + "{\"id\":\"unknown\",\"calls\":1,\"refused\":0,"
                + "\"firstSeen\":\"2026-12-01T21:58:04Z\",\"lastSeen\":\"2026-12-01T21:58:04Z\"}],"
                + "\"unknownShare\":0.333,\"safeToRemove\":null}");
        assertThat(report).contains("\"endpoint\":\"* /legacy/any\"").contains("\"endpoint\":\"GET /legacy/b\"");
    }

    private List<CallerUsage> usage(String route) {
        return app.context.getBean(UsageCounter.class).usage(app.context.getBean(SunsetRegistry.class).endpoints()
                .stream().filter(e -> e.endpoint().route().equals(route)).findFirst().orElseThrow().endpoint());
    }
}
