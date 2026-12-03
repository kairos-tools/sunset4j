package io.github.kairostools.sunset4j.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import io.github.kairostools.sunset4j.Sunset;
import io.github.kairostools.sunset4j.core.Outcome;
import io.github.kairostools.sunset4j.core.UsageEvent;
import io.github.kairostools.sunset4j.core.UsageSink;
import java.time.Duration;
import java.time.Instant;
import java.util.List;
import java.util.concurrent.CopyOnWriteArrayList;
import java.util.concurrent.atomic.AtomicInteger;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@ExtendWith(OutputCaptureExtension.class)
class ConfigurationTest {

    @Test
    void invalidAnnotationsStopStartupWithAClearMessage(CapturedOutput output) {
        assertThatThrownBy(() -> TestApp.start(new Class<?>[] {TestApp.Config.class, Invalid.class}))
                .hasMessageContaining("Invalid#reversed[0 args]: sunset date 2026-01-01 is before deprecation date 2026-02-01")
                .hasMessageContaining("Invalid#unparseable[0 args]: sunset date '01/03/2027' is not a valid yyyy-MM-dd date");
        assertThat(output).contains("APPLICATION FAILED TO START").contains("Correct the listed values.");
    }

    @Test
    void worksWithLazyInitialization() {
        try (TestApp app = TestApp.start("spring.main.lazy-initialization=true")) {
            assertThat(app.get("/v1/users/42").headers().firstValue("Sunset")).isPresent();
        }
    }

    @Test
    void canBeTurnedOff() {
        try (TestApp app = TestApp.start("sunset4j.enabled=false")) {
            assertThat(app.get("/v1/users/42").headers().firstValue("Sunset")).isEmpty();
            assertThat(app.get("/actuator/deprecations").statusCode()).isEqualTo(404);
        }
    }

    @Test
    void hidesTheReportUnlessExposed() {
        try (TestApp app = TestApp.start("management.endpoints.web.exposure.include=health")) {
            assertThat(app.get("/actuator/deprecations").statusCode()).isEqualTo(404);
            assertThat(app.get("/actuator/sunsetenforcement").statusCode()).isEqualTo(404);
        }
    }

    @Test
    void warnOnlyKeepsServing(CapturedOutput output) {
        try (TestApp app = TestApp.start("sunset4j.after-sunset=warn-only")) {
            app.clock().now = Instant.parse("2027-04-01T00:00:00Z");
            assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(200);
            assertThat(output).contains("GET /v1/users/{id} passed its sunset date 2027-03-01");
        }
    }

    @Test
    void includesContextAndServletPathInTheReplacement() {
        try (TestApp app = TestApp.start("server.servlet.context-path=/shop", "spring.mvc.servlet.path=/api",
                "sunset4j.route-header=false")) {
            var headers = app.get("/shop/api/v1/users/42").headers();
            assertThat(headers.firstValue("Link")).contains("</shop/api/v2/users/42>; rel=\"successor-version\"");
            assertThat(headers.firstValue("Sunset4j-Route")).isEmpty();
        }
    }

    @Test
    void neverLetsACallerPointTheReplacementAtAnotherHost() {
        try (TestApp app = TestApp.start("sunset4j.endpoints[0].path=/v1/files/{*path}", "sunset4j.endpoints[0].date=2027-03-01",
                "sunset4j.endpoints[0].replacement=/{*path}")) {
            for (String path : List.of("/a/b", "//a/b", "///a/b")) {
                assertThat(app.get("/v1/files" + path).headers().firstValue("Link")).as(path)
                        .contains("</a/b>; rel=\"successor-version\"");
            }
        }
    }

    @Test
    void logsUsageAtIntervalsAndOnShutdown(CapturedOutput output) {
        String line = "{\"event\":\"sunset4j.usage\",\"route\":\"GET /v1/users/{id}\",\"caller\":\"billing-svc\",\"calls\":%d,"
                + "\"outcome\":\"served\",\"sunset\":\"2027-03-01\",\"daysLeft\":90,\"instance\":\"users-1\"}";
        try (TestApp app = TestApp.start("sunset4j.instance-id=users-1", "sunset4j.sinks.logging.interval=50ms")) {
            app.get("/v1/users/1", "X-Client-Id", "billing-svc");
            eventually(() -> assertThat(output).contains(line.formatted(1)));
        }
        try (TestApp app = TestApp.start("sunset4j.instance-id=users-1")) {
            app.get("/v1/users/1", "X-Client-Id", "billing-svc");
            app.get("/v1/users/1", "X-Client-Id", "billing-svc");
            assertThat(output).doesNotContain(line.formatted(2));
        }
        assertThat(output).contains(line.formatted(2));
    }

    @Test
    void feedsCustomSinksEvenWhenOneFails() {
        CustomSinks.received.clear();
        CustomSinks.failures.set(0);
        Class<?>[] sources = {TestApp.Config.class, CustomSinks.class};
        try (TestApp app = TestApp.start(sources, "sunset4j.sinks.custom.interval=20ms", "sunset4j.sinks.logging.enabled=false")) {
            app.get("/v1/users/1", "X-Client-Id", "billing-svc");
            eventually(() -> assertThat(CustomSinks.received).hasSize(1));
            eventually(() -> assertThat(CustomSinks.failures.get()).as("retries").isGreaterThan(1));
            assertThat(app.get("/actuator/deprecations").body()).doesNotContain("\"internalErrors\":0");
        }
        UsageEvent event = CustomSinks.received.get(0);
        assertThat(event.endpoint()).isEqualTo("GET /v1/users/{id}");
        assertThat(event.caller()).isEqualTo("billing-svc");
        assertThat(event.outcome()).isEqualTo(Outcome.SERVED);
        assertThat(event.count()).isEqualTo(1);
    }

    @Test
    void customSinksCanBeTurnedOff() {
        CustomSinks.received.clear();
        try (TestApp app = TestApp.start(new Class<?>[] {TestApp.Config.class, CustomSinks.class},
                "sunset4j.sinks.custom.enabled=false")) {
            app.get("/v1/users/1");
        }
        assertThat(CustomSinks.received).isEmpty();
    }

    @Test
    void aFailingCallerResolverNeverFailsTheRequest(CapturedOutput output) {
        try (TestApp app = TestApp.start(new Class<?>[] {TestApp.Config.class, FailingResolver.class})) {
            assertThat(app.get("/v1/users/1").statusCode()).isEqualTo(200);
            assertThat(app.get("/actuator/deprecations").body())
                    .contains("\"internalErrors\":1").contains("\"id\":\"unknown\",\"calls\":1");
            assertThat(output).contains("Sunset4j could not identify a caller.");
        }
    }

    @Test
    void rejectsUnusableSettings() {
        assertThatThrownBy(() -> TestApp.start("sunset4j.caller-id.sources=cookie"))
                .hasStackTraceContaining("Unknown entry 'cookie' in sunset4j.caller-id.sources");
        assertThatThrownBy(() -> TestApp.start("sunset4j.sinks.logging.interval=0s"))
                .hasStackTraceContaining("sunset4j.sinks.logging.interval must be at least 1ms");
    }

    @Test
    void warnsIfAnEntryRetiresSeveralHandlersOfOneRoute(CapturedOutput output) {
        Class<?>[] sources = {TestApp.Config.class, Accounts.class};
        try (TestApp app = TestApp.start(sources, "sunset4j.endpoints[0].path=/acc/{id}", "sunset4j.endpoints[0].date=2027-03-01")) {
            String name = Accounts.class.getName();
            assertThat(output).contains("sunset4j.endpoints retires 2 handlers of one route: GET /acc/{id} ("
                    + name + "#v1[0 args]), GET /acc/{id} (" + name + "#v2[0 args]).");
        }
    }

    @Test
    void recognisesOneRouteByOtherVariableNamesAndMethods(CapturedOutput output) {
        Class<?>[] sources = {TestApp.Config.class, Accounts.class};
        try (TestApp app = TestApp.start(sources, "sunset4j.endpoints[0].path=/named/{id}", "sunset4j.endpoints[0].date=2027-03-01",
                "sunset4j.endpoints[1].path=/mixed", "sunset4j.endpoints[1].method=GET", "sunset4j.endpoints[1].date=2027-03-01")) {
            String name = Accounts.class.getName();
            assertThat(output)
                    .contains("2 handlers of one route: GET /named/{accountId} (" + name + "#named2[0 args]), GET /named/{id} (" + name
                            + "#named1[0 args]).")
                    .contains("2 handlers of one route: * /mixed (" + name + "#mixed2[0 args]), GET /mixed (" + name + "#mixed1[0 args]).");
        }
    }

    @Test
    void doesNotWarnIfHandlersOfAnEntryHaveDifferentRoutes(CapturedOutput output) {
        try (TestApp app = TestApp.start("sunset4j.endpoints[0].path=/legacy/**", "sunset4j.endpoints[0].date=2027-03-01")) {
            assertThat(output).contains("Sunset4j is tracking").doesNotContain("handlers of");
        }
    }

    @Test
    void listsHandlersWithTheSameRouteAndDatesOnce(CapturedOutput output) {
        Class<?>[] sources = {TestApp.Config.class, Accounts.class};
        try (TestApp app = TestApp.start(sources, "sunset4j.endpoints[0].path=/acc/{id}", "sunset4j.endpoints[0].date=2027-01-15")) {
            app.get("/acc/1", "Accept", "application/vnd.acc.v1+json", "X-Client-Id", "billing-svc");
            app.get("/acc/1", "Accept", "application/vnd.acc.v2+json", "X-Client-Id", "billing-svc");
            assertThat(app.get("/actuator/deprecations").body())
                    .containsOnlyOnce("\"endpoint\":\"GET /acc/{id}\"").contains("\"id\":\"billing-svc\",\"calls\":2");
            assertThat(output).containsOnlyOnce("GET /acc/{id} sunsets on 2027-01-15");
        }
    }

    @Test
    void listsHandlersWithTheSameRouteButOtherDatesSeparately() {
        try (TestApp app = TestApp.start(new Class<?>[] {TestApp.Config.class, Accounts.class})) {
            assertThat(app.get("/actuator/deprecations").body().split("\"endpoint\":\"GET /split\"", -1)).hasSize(3);
        }
    }

    @Test
    void anAnnotationRetiresOnlyItsOwnHandlerOfARoute() {
        try (TestApp app = TestApp.start(new Class<?>[] {TestApp.Config.class, Accounts.class})) {
            app.clock().now = Instant.parse("2027-04-01T00:00:00Z");
            assertThat(app.get("/annotated/1", "Accept", "application/vnd.acc.v1+json").statusCode()).isEqualTo(410);
            assertThat(app.get("/annotated/1", "Accept", "application/vnd.acc.v2+json").statusCode()).isEqualTo(200);
        }
    }

    static void eventually(Runnable assertion) {
        long deadline = System.nanoTime() + Duration.ofSeconds(10).toNanos();
        while (true) {
            try {
                assertion.run();
                return;
            } catch (AssertionError e) {
                if (System.nanoTime() > deadline) {
                    throw e;
                }
                try {
                    Thread.sleep(20);
                } catch (InterruptedException interrupted) {
                    throw new IllegalStateException(interrupted);
                }
            }
        }
    }

    @RestController
    static class Accounts {

        @GetMapping(path = "/acc/{id}", produces = "application/vnd.acc.v1+json")
        String v1() {
            return "{}";
        }

        @GetMapping(path = "/acc/{id}", produces = "application/vnd.acc.v2+json")
        String v2() {
            return "{}";
        }

        @GetMapping(path = "/annotated/{id}", produces = "application/vnd.acc.v1+json")
        @Sunset(date = "2027-03-01")
        String annotatedV1() {
            return "{}";
        }

        @GetMapping(path = "/annotated/{id}", produces = "application/vnd.acc.v2+json")
        String annotatedV2() {
            return "{}";
        }

        @GetMapping(path = "/named/{id}", produces = "application/vnd.acc.v1+json")
        String named1() {
            return "{}";
        }

        @GetMapping(path = "/named/{accountId}", produces = "application/vnd.acc.v2+json")
        String named2() {
            return "{}";
        }

        @GetMapping(path = "/mixed", produces = "application/vnd.acc.v1+json")
        String mixed1() {
            return "{}";
        }

        @RequestMapping(path = "/mixed", produces = "application/vnd.acc.v2+json")
        String mixed2() {
            return "{}";
        }

        @GetMapping(path = "/split", params = "a")
        @Sunset(date = "2027-03-01")
        String splitA() {
            return "a";
        }

        @GetMapping(path = "/split", params = "b")
        @Sunset(date = "2027-04-01")
        String splitB() {
            return "b";
        }
    }

    @RestController
    static class Invalid {

        @GetMapping("/reversed")
        @Sunset(date = "2026-01-01", deprecatedSince = "2026-02-01")
        void reversed() {
        }

        @GetMapping("/unparseable")
        @Sunset(date = "01/03/2027")
        void unparseable() {
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class CustomSinks {

        static final List<UsageEvent> received = new CopyOnWriteArrayList<>();
        static final AtomicInteger failures = new AtomicInteger();

        @Bean
        UsageSink failing() {
            return event -> {
                failures.incrementAndGet();
                throw new IllegalStateException("sink down");
            };
        }

        @Bean
        UsageSink working() {
            return received::add;
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class FailingResolver {

        @Bean
        CallerResolver callerResolver() {
            return request -> {
                throw new IllegalStateException("bad caller data");
            };
        }
    }
}
