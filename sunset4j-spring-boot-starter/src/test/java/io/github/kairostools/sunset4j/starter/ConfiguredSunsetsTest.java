package io.github.kairostools.sunset4j.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import java.net.http.HttpResponse;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@ExtendWith(OutputCaptureExtension.class)
class ConfiguredSunsetsTest {

    @ParameterizedTest
    @CsvSource({
            "/users/{id}, /users/{name}, true",
            "/users/{id}, '/users/{id:[0-9]{1,3}}', true",
            "/users/{id}, /users/me, false",
            "/users/me, /users/{id}, false",
            "/users/*, /users/{id}, true",
            "/users/*, /users/me, true",
            "/users/**, /users, true",
            "/users/**, /users/{id}/orders/{*rest}, true",
            "/users/**, /v2/users, false",
            "/files/{*path}, /files/{*rest}, true",
            "/files/{*path}, /files/{id}, false",
    })
    void matchesPatternsByShape(String configured, String mapped, boolean expected) {
        List<String> problems = new ArrayList<>();
        ConfiguredSunsets sunsets = new ConfiguredSunsets(List.of(
                new Sunset4jProperties.Endpoint(null, configured, "2027-03-01", null, null, null)), problems);
        assertThat(problems).isEmpty();
        assertThat(sunsets.find("GET", mapped)).hasSize(expected ? 1 : 0);
        assertThat(sunsets.unused()).hasSize(expected ? 0 : 1);
    }

    @Test
    void retiresAnEndpointWithoutAnnotation() {
        try (TestApp app = TestApp.start(
                "sunset4j.endpoints[0].method=get",
                "sunset4j.endpoints[0].path=/v2/users/{anything}",
                "sunset4j.endpoints[0].date=2027-05-01",
                "sunset4j.endpoints[0].deprecated-since=2026-12-01",
                "sunset4j.endpoints[0].replacement=/v3/users/{id}",
                "sunset4j.endpoints[0].docs=https://docs.example.com/v3")) {
            HttpResponse<String> response = app.get("/v2/users/42", "X-Client-Id", "billing-svc");
            assertThat(response.statusCode()).isEqualTo(200);
            assertThat(response.headers().firstValue("Sunset")).contains("Sat, 01 May 2027 00:00:00 GMT");
            assertThat(response.headers().firstValue("Deprecation")).contains("@1796083200");
            assertThat(response.headers().allValues("Link")).containsExactly(
                    "</v3/users/42>; rel=\"successor-version\"", "<https://docs.example.com/v3>; rel=\"deprecation\"");
            assertThat(app.get("/actuator/deprecations").body())
                    .contains("\"endpoint\":\"GET /v2/users/{id}\"").contains("\"id\":\"billing-svc\",\"calls\":1");
            app.clock().now = Instant.parse("2027-05-01T00:00:00Z");
            assertThat(app.get("/v2/users/42").statusCode()).isEqualTo(410);
        }
    }

    @Test
    void winsOverTheAnnotationAndUsesTheFirstMatch() {
        try (TestApp app = TestApp.start(
                "sunset4j.endpoints[0].path=/v1/users/{id}", "sunset4j.endpoints[0].date=2027-04-01",
                "sunset4j.endpoints[1].path=/v1/**", "sunset4j.endpoints[1].date=2028-01-01")) {
            HttpResponse<String> response = app.get("/v1/users/42");
            assertThat(response.headers().firstValue("Sunset")).contains("Thu, 01 Apr 2027 00:00:00 GMT");
            assertThat(response.headers().map()).doesNotContainKeys("link", "deprecation");
            assertThat(app.get("/v1/async").headers().firstValue("Sunset")).contains("Sat, 01 Jan 2028 00:00:00 GMT");
        }
    }

    @Test
    void coversOnlyTheGivenMethodAndPath() {
        try (TestApp app = TestApp.start(
                "sunset4j.endpoints[0].method=GET", "sunset4j.endpoints[0].path=/legacy/any", "sunset4j.endpoints[0].date=2020-01-01",
                "sunset4j.endpoints[1].path=/legacy/b", "sunset4j.endpoints[1].date=2020-01-01")) {
            assertThat(app.get("/legacy/any").statusCode()).isEqualTo(410);
            HttpResponse<String> post = app.send("POST", "/legacy/any", null);
            assertThat(post.statusCode()).isEqualTo(200);
            assertThat(post.headers().firstValue("Sunset")).as("still annotated").contains("Tue, 01 Jun 2027 00:00:00 GMT");
            assertThat(app.get("/legacy/b").statusCode()).isEqualTo(410);
            assertThat(app.get("/legacy/a").statusCode()).isEqualTo(200);
        }
        try (TestApp app = TestApp.start(new Class<?>[] {TestApp.Config.class, Plain.class},
                "sunset4j.endpoints[0].method=GET", "sunset4j.endpoints[0].path=/plain/a", "sunset4j.endpoints[0].date=2020-01-01")) {
            assertThat(app.get("/plain/a").statusCode()).isEqualTo(410);
            assertThat(app.send("POST", "/plain/a", null).headers().firstValue("Sunset")).isEmpty();
            assertThat(app.get("/plain/b").headers().firstValue("Sunset")).isEmpty();
        }
    }

    @Test
    void aWildcardSparesTheActuatorAndTheErrorPage() {
        try (TestApp app = TestApp.start("sunset4j.endpoints[0].path=/**", "sunset4j.endpoints[0].date=2020-01-01")) {
            assertThat(app.get("/v2/users/42").statusCode()).isEqualTo(410);
            assertThat(app.get("/actuator/health").statusCode()).isEqualTo(200);
            assertThat(app.get("/no/such/page").statusCode()).isEqualTo(404);
            assertThat(app.get("/actuator/deprecations").body()).doesNotContain("/actuator").doesNotContain("/error");
        }
    }

    @Test
    void warnsAboutEntriesThatMatchNothing(CapturedOutput output) {
        TestApp.start("sunset4j.endpoints[0].path=/v1/user/{id}", "sunset4j.endpoints[0].date=2027-04-01").close();
        assertThat(output).contains("sunset4j.endpoints[0] matches no endpoint of this application.");
    }

    @Test
    void rejectsInvalidEntriesTogether() {
        assertThatThrownBy(() -> TestApp.start(
                "sunset4j.endpoints[0].path=/a", "sunset4j.endpoints[0].date=soon",
                "sunset4j.endpoints[1].path=b", "sunset4j.endpoints[1].date=2027-01-01",
                "sunset4j.endpoints[2].path=/c", "sunset4j.endpoints[2].method=FETCH", "sunset4j.endpoints[2].date=2027-01-01",
                "sunset4j.endpoints[3].path=/{d", "sunset4j.endpoints[3].date=2027-01-01",
                "sunset4j.endpoints[4].path=/e"))
                .hasMessageContaining("sunset4j.endpoints[0]: sunset date 'soon' is not a valid yyyy-MM-dd date")
                .hasMessageContaining("sunset4j.endpoints[1]: path 'b' does not start with /")
                .hasMessageContaining("sunset4j.endpoints[2]: method 'FETCH' is not an HTTP method")
                .hasMessageContaining("sunset4j.endpoints[3]: path '/{d' is not a valid path pattern")
                .hasMessageContaining("sunset4j.endpoints[4]: sunset date is missing");
    }

    @RestController
    static class Plain {

        @RequestMapping({"/plain/a", "/plain/b"})
        String plain() {
            return "plain";
        }
    }
}
