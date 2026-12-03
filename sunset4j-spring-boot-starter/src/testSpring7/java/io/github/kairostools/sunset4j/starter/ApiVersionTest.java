package io.github.kairostools.sunset4j.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.kairostools.sunset4j.Sunset;
import java.net.URI;
import java.net.http.HttpResponse;
import java.time.Instant;
import java.time.ZonedDateTime;
import java.time.format.DateTimeFormatter;
import java.util.List;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.accept.ApiVersionDeprecationHandler;
import org.springframework.web.accept.StandardApiVersionDeprecationHandler;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;

/** Only compiled on Boot 4. */
@ExtendWith(OutputCaptureExtension.class)
class ApiVersionTest {

    private static final Class<?>[] SOURCES = {TestApp.Config.class, Versioned.class, Deprecations.class};

    @Test
    void tracksAndRetiresVersionsThatSpringDeprecates() {
        try (TestApp app = start()) {
            HttpResponse<String> old = call(app, "/accounts", "1.0");
            assertThat(old.body()).isEqualTo("one");
            assertAnnouncedOnce(old);
            assertThat(old.headers().firstValue("Sunset4j-Route")).contains("GET /accounts (version 1.0.0)");

            HttpResponse<String> current = call(app, "/accounts", "2.0");
            assertThat(current.body()).isEqualTo("two");
            assertThat(current.headers().map()).doesNotContainKeys("sunset", "deprecation", "link", "sunset4j-route");

            assertThat(app.get("/actuator/deprecations").body())
                    .contains("{\"endpoint\":\"GET /accounts (version 1.0.0)\",\"deprecatedSince\":\"2026-12-01\","
                            + "\"sunset\":\"2027-03-01\",\"daysLeft\":90,\"replacement\":null,"
                            + "\"docs\":\"https://docs.example.com/accounts\"")
                    .contains("\"id\":\"billing-svc\",\"calls\":1")
                    .contains("\"internalErrors\":0").doesNotContain("GET /accounts (version 2.0.0)");

            app.clock().now = Instant.parse("2027-03-01T00:00:00Z");
            HttpResponse<String> gone = call(app, "/accounts", "1.0");
            assertThat(gone.statusCode()).isEqualTo(410);
            assertAnnouncedOnce(gone);
            assertThat(gone.body()).contains("GET /accounts (version 1.0.0) was retired on 2027-03-01.");
            assertThat(call(app, "/accounts", "2.0").statusCode()).isEqualTo(200);
        }
    }

    @Test
    void listsAVersionOnlyWhereItsRequestsEndUp() {
        try (TestApp app = start()) {
            String report = app.get("/actuator/deprecations").body();
            // 1.0 reaches the "1.0+" mapping, and so does 1.5, but 2.0 and up go to the next one.
            assertThat(report).contains("GET /ranges (version 1.0.0)").contains("GET /ranges (version 1.5.0)")
                    .doesNotContain("GET /ranges (version 2");
            // A mapping without a version takes every version.
            assertThat(report).contains("GET /unversioned (version 1.0.0)");

            assertThat(sunsets(call(app, "/ranges", "1.5"))).containsExactly(Instant.parse("2027-06-01T17:00:00Z"));
            assertThat(call(app, "/unversioned", "2.0").headers().firstValue("Sunset")).isEmpty();
            assertThat(app.get("/unversioned").headers().firstValue("Sunset")).isEmpty();
        }
    }

    @Test
    void neverRefusesBeforeTheAnnouncedTime() {
        try (TestApp app = start()) {
            app.clock().now = Instant.parse("2027-06-01T16:59:59Z");
            assertThat(call(app, "/ranges", "1.5").statusCode()).isEqualTo(200);
            app.clock().now = Instant.parse("2027-06-02T00:00:00Z");
            assertThat(call(app, "/ranges", "1.5").statusCode()).isEqualTo(410);
        }
    }

    @Test
    void addsTheLinksOfTheAnnotationButKeepsSpringsDates(CapturedOutput output) {
        try (TestApp app = start()) {
            HttpResponse<String> response = call(app, "/annotated", "1.0");
            assertThat(sunsets(response)).containsExactly(Instant.parse("2027-03-01T00:00:00Z"));
            assertThat(response.headers().allValues("Link")).containsExactlyInAnyOrder(
                    "</annotated-v2>; rel=\"successor-version\"",
                    "<https://docs.example.com/accounts>; rel=\"deprecation\"; type=\"text/html\"");
            assertThat(output).contains("GET /annotated (version 1.0.0) sunsets on 2027-09-01 according to Sunset4j but on "
                    + "2027-03-01 according to Spring's API version configuration.");

            // Without a version Spring stays silent, so Sunset4j speaks for it.
            HttpResponse<String> unversioned = app.get("/annotated");
            assertThat(sunsets(unversioned)).containsExactly(Instant.parse("2027-03-01T00:00:00Z"));
            assertThat(unversioned.headers().allValues("Link")).hasSize(2);
        }
    }

    @Test
    void respectsTheRequestsThatSpringLimitsADeprecationTo() {
        try (TestApp app = start()) {
            assertThat(app.get("/actuator/deprecations").body()).contains("GET /limited/a (version 1.2.0)")
                    .doesNotContain("GET /other (version 1.2.0)");
            assertThat(call(app, "/limited/a", "1.2").headers().firstValue("Sunset")).isPresent();
            assertThat(call(app, "/other", "1.2").headers().firstValue("Sunset")).isEmpty();
        }
    }

    @Test
    void skipsVersionsWithoutASunsetDate(CapturedOutput output) {
        try (TestApp app = start()) {
            assertThat(output).contains("Version 1.3.0 of GET /other is deprecated but has no sunset date");
            assertThat(call(app, "/other", "1.3").headers().firstValue("Deprecation")).isPresent();
            assertThat(app.get("/actuator/deprecations").body()).doesNotContain("version 1.3.0");
        }
    }

    @Test
    void canBeTurnedOff() {
        try (TestApp app = start("sunset4j.api-versions.enabled=false")) {
            app.clock().now = Instant.parse("2028-01-01T00:00:00Z");
            HttpResponse<String> response = call(app, "/accounts", "1.0");
            assertThat(response.statusCode()).isEqualTo(200);
            assertAnnouncedOnce(response);
        }
    }

    @Test
    void rejectsADateBeforeTheDeprecation() {
        assertThatThrownBy(() -> TestApp.start(new Class<?>[] {TestApp.Config.class, Versioned.class, Reversed.class},
                "spring.mvc.apiversion.use.header=X-Version", "spring.mvc.apiversion.required=false"))
                .hasMessageContaining("API version 1.0.0 in Spring's configuration: sunset date 2026-01-01 is before");
    }

    private static TestApp start(String... more) {
        String[] properties = new String[more.length + 3];
        properties[0] = "spring.mvc.apiversion.use.header=X-Version";
        properties[1] = "spring.mvc.apiversion.required=false";
        properties[2] = "spring.mvc.apiversion.supported=1.2,1.3,1.5";
        System.arraycopy(more, 0, properties, 3, more.length);
        return TestApp.start(SOURCES, properties);
    }

    private static HttpResponse<String> call(TestApp app, String path, String version) {
        return app.get(path, "X-Version", version, "X-Client-Id", "billing-svc");
    }

    /** Early 7.0 releases of Spring write one-digit days and zone offsets. */
    private static List<Instant> sunsets(HttpResponse<String> response) {
        return response.headers().allValues("Sunset").stream()
                .map(date -> Instant.from(DateTimeFormatter.RFC_1123_DATE_TIME.parse(date))).toList();
    }

    private static void assertAnnouncedOnce(HttpResponse<String> response) {
        assertThat(response.headers().allValues("Deprecation")).containsExactly("@1796083200");
        assertThat(sunsets(response)).containsExactly(Instant.parse("2027-03-01T00:00:00Z"));
        assertThat(response.headers().allValues("Link"))
                .containsExactly("<https://docs.example.com/accounts>; rel=\"deprecation\"; type=\"text/html\"");
    }

    @RestController
    static class Versioned {

        @GetMapping(path = "/accounts", version = "1.0")
        String one() {
            return "one";
        }

        @GetMapping(path = "/accounts", version = "2.0")
        String two() {
            return "two";
        }

        @GetMapping(path = "/ranges", version = "1.0+")
        String lower() {
            return "lower";
        }

        @GetMapping(path = "/ranges", version = "2.0+")
        String upper() {
            return "upper";
        }

        @GetMapping("/unversioned")
        String unversioned() {
            return "any";
        }

        @GetMapping(path = "/annotated", version = "1.0")
        @Sunset(date = "2027-09-01", replacement = "/annotated-v2")
        String annotated() {
            return "annotated";
        }

        @GetMapping("/limited/a")
        String limited() {
            return "limited";
        }

        @GetMapping("/other")
        String other() {
            return "other";
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Deprecations {

        @Bean
        ApiVersionDeprecationHandler deprecationHandler() {
            StandardApiVersionDeprecationHandler handler = new StandardApiVersionDeprecationHandler();
            handler.configureVersion("1.0")
                    .setDeprecationDate(ZonedDateTime.parse("2026-12-01T00:00:00Z"))
                    .setDeprecationLink(URI.create("https://docs.example.com/accounts"))
                    .setSunsetDate(ZonedDateTime.parse("2027-03-01T00:00:00Z"));
            handler.configureVersion("1.2")
                    .setRequestPredicate(request -> request.getRequestURI().startsWith("/limited"))
                    .setSunsetDate(ZonedDateTime.parse("2027-03-01T00:00:00Z"));
            handler.configureVersion("1.3").setDeprecationDate(ZonedDateTime.parse("2026-12-01T00:00:00Z"));
            handler.configureVersion("1.5").setSunsetDate(ZonedDateTime.parse("2027-06-01T12:00:00-05:00"));
            return handler;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Reversed {

        @Bean
        ApiVersionDeprecationHandler deprecationHandler() {
            StandardApiVersionDeprecationHandler handler = new StandardApiVersionDeprecationHandler();
            handler.configureVersion("1.0")
                    .setDeprecationDate(ZonedDateTime.parse("2026-12-01T00:00:00Z"))
                    .setSunsetDate(ZonedDateTime.parse("2026-01-01T00:00:00Z"));
            return handler;
        }
    }
}
