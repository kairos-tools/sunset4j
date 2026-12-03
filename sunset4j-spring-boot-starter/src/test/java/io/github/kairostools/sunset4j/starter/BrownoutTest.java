package io.github.kairostools.sunset4j.starter;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.assertj.core.api.Assertions.within;

import java.net.http.HttpResponse;
import java.time.Duration;
import java.time.Instant;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;

@ExtendWith(OutputCaptureExtension.class)
class BrownoutTest {

    private static final Instant LAST_WEEK = Instant.parse("2027-02-22T00:00:00Z");
    private static final String[] ALWAYS = {
            "sunset4j.brownout.enabled=true", "sunset4j.brownout.dry-run=false", "sunset4j.brownout.schedule.7d=1"};

    @Test
    void followsTheDefaultSchedule() {
        try (TestApp app = TestApp.start("sunset4j.brownout.enabled=true", "sunset4j.brownout.dry-run=false")) {
            assertThat(refusals(app, "2027-01-20T00:00:00Z")).isZero();
            assertThat(refusals(app, "2027-01-30T00:00:00Z") / 1000.0).isCloseTo(0.01, within(0.01));
            assertThat(refusals(app, "2027-02-15T00:00:00Z") / 1000.0).isCloseTo(0.05, within(0.025));
            assertThat(refusals(app, "2027-02-22T00:00:00Z") / 1000.0).isCloseTo(0.25, within(0.05));
            app.clock().now = Instant.parse("2027-03-01T00:00:00Z");
            assertThat(app.get("/v1/users/1").statusCode()).isEqualTo(410);
        }
    }

    @Test
    void explainsTheRefusal(CapturedOutput output) {
        try (TestApp app = TestApp.start(ALWAYS)) {
            app.clock().now = LAST_WEEK.minusMillis(1);
            assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(200);
            app.clock().now = LAST_WEEK;
            HttpResponse<String> response = app.get("/v1/users/42", "X-Client-Id", "billing-svc");

            assertThat(response.statusCode()).isEqualTo(410);
            assertThat(response.headers().firstValue("Cache-Control")).contains("no-store");
            assertThat(response.headers().firstValue("Sunset")).isPresent();
            assertThat(response.body()).isEqualTo("{\"type\":\"https://docs.example.com/migrate-users\","
                    + "\"title\":\"Endpoint sunsetting\",\"status\":410,"
                    + "\"detail\":\"GET /v1/users/{id} will be retired on 2027-03-01. This call was failed on purpose "
                    + "(brownout). Use /v2/users/{id}.\",\"replacement\":\"/v2/users/42\"}");
            assertThat(app.get("/v2/users/42").statusCode()).isEqualTo(200);
            assertThat(app.get("/actuator/deprecations").body()).contains("\"brownouts\":\"on\"")
                    .contains("\"brownoutShare\":1.0").contains("\"id\":\"billing-svc\",\"calls\":1,\"refused\":1");
        }
        assertThat(output).contains("Brownout: calls from billing-svc to GET /v1/users/{id} are refused until 2027-02-22T00:05:00Z")
                .contains("\"caller\":\"billing-svc\",\"calls\":1,\"outcome\":\"brownout\"");
    }

    @Test
    void isOffByDefault() {
        try (TestApp app = TestApp.start("sunset4j.brownout.dry-run=false", "sunset4j.brownout.schedule.7d=1")) {
            app.clock().now = LAST_WEEK;
            assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(200);
            assertThat(app.get("/actuator/deprecations").body()).contains("\"brownouts\":\"off\"")
                    .doesNotContain("\"brownoutShare\":1.0");
        }
    }

    @Test
    void dryRunIsTheDefaultModeAndServesEveryCall(CapturedOutput output) {
        try (TestApp app = TestApp.start("sunset4j.brownout.enabled=true", "sunset4j.brownout.schedule.7d=1")) {
            app.clock().now = LAST_WEEK;
            assertThat(app.get("/v1/users/42", "X-Client-Id", "billing-svc").statusCode()).isEqualTo(200);
            assertThat(app.get("/actuator/deprecations").body()).contains("\"brownouts\":\"dry-run\"")
                    .contains("\"id\":\"billing-svc\",\"calls\":1,\"refused\":0");
        }
        assertThat(output).contains("Brownout (dry run): calls from billing-svc to GET /v1/users/{id} would be refused")
                .contains("\"caller\":\"billing-svc\",\"calls\":1,\"outcome\":\"brownout_dry_run\"");
    }

    @Test
    void offSwitchStopsBrownouts() {
        try (TestApp app = TestApp.start(ALWAYS)) {
            app.clock().now = LAST_WEEK;
            assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(410);
            app.send("POST", "/actuator/sunsetenforcement", "{\"enabled\":false}");
            assertThat(app.get("/v1/users/42").statusCode()).isEqualTo(200);
            assertThat(app.get("/actuator/deprecations").body()).contains("\"brownouts\":\"paused\"");
        }
    }

    @Test
    void sparesAllowedCallersAndPaths() {
        String[] settings = {ALWAYS[0], ALWAYS[1], ALWAYS[2], "server.servlet.context-path=/shop",
                "sunset4j.brownout.allowlist=payments-core,mobile-ios,/v1/files/health/**"};
        try (TestApp app = TestApp.start(settings)) {
            app.clock().now = LAST_WEEK;
            assertThat(app.get("/shop/v1/users/1", "X-Client-Id", "payments-core").statusCode()).isEqualTo(200);
            assertThat(app.get("/shop/v1/users/1", "User-Agent", "mobile-ios/4.2").statusCode()).isEqualTo(200);
            assertThat(app.get("/shop/v1/users/1", "X-Client-Id", "payments-core-batch").statusCode()).isEqualTo(410);
            assertThat(app.get("/shop/v1/users/1").statusCode()).isEqualTo(410);
            assertThat(app.get("/shop/v1/files/health/live").statusCode()).isEqualTo(200);
            assertThat(app.get("/shop/v1/files/other").statusCode()).isEqualTo(410);

            app.clock().now = Instant.parse("2027-03-01T00:00:00Z");
            assertThat(app.get("/shop/v1/users/1", "X-Client-Id", "payments-core").statusCode()).isEqualTo(410);
        }
    }

    @Test
    void servesCallsWhoseCallerCannotBeWorkedOut() {
        try (TestApp app = TestApp.start(new Class<?>[] {TestApp.Config.class, ConfigurationTest.FailingResolver.class}, ALWAYS)) {
            app.clock().now = LAST_WEEK;
            assertThat(app.get("/v1/users/1").statusCode()).isEqualTo(200);
        }
    }

    @Test
    void rejectsImpossibleSettings() {
        assertThatThrownBy(() -> TestApp.start("sunset4j.brownout.schedule.7d=25"))
                .hasStackTraceContaining("Invalid sunset4j.brownout settings: brownout share 25.0 is not between 0 and 1");
    }

    /** Ten callers, one call each in 100 consecutive windows. */
    private static int refusals(TestApp app, String from) {
        int refused = 0;
        for (int i = 0; i < 1000; i++) {
            app.clock().now = Instant.parse(from).plus(Duration.ofMinutes(5L * (i / 10)));
            refused += app.get("/v1/users/1", "X-Client-Id", "svc-" + i % 10).statusCode() == 410 ? 1 : 0;
        }
        return refused;
    }
}
