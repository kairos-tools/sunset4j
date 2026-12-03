package io.github.kairostools.sunset4j.starter;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.kairostools.sunset4j.core.SunsetPolicy;
import io.micrometer.core.instrument.Counter;
import io.micrometer.core.instrument.MeterRegistry;
import io.micrometer.core.instrument.simple.SimpleMeterRegistry;
import io.opentelemetry.api.common.AttributeKey;
import io.opentelemetry.api.trace.Span;
import io.opentelemetry.context.Scope;
import io.opentelemetry.sdk.testing.exporter.InMemorySpanExporter;
import io.opentelemetry.sdk.trace.SdkTracerProvider;
import io.opentelemetry.sdk.trace.data.SpanData;
import io.opentelemetry.sdk.trace.export.SimpleSpanProcessor;
import jakarta.servlet.Filter;
import java.time.Instant;
import java.util.List;
import java.util.Map;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.beans.factory.support.StaticListableBeanFactory;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

@ExtendWith(OutputCaptureExtension.class)
class TelemetryTest {

    private static final Class<?>[] TRACED = {TestApp.Config.class, Tracing.class};
    private static final Class<?>[] METERED = {TestApp.Config.class, Metering.class};

    @BeforeEach
    void forgetSpans() {
        Tracing.spans.reset();
    }

    @Test
    void countsCallsAndPublishesDates() {
        try (TestApp app = TestApp.start(METERED, "sunset4j.sinks.metrics.interval=20ms")) {
            MeterRegistry meters = app.context.getBean(MeterRegistry.class);
            app.get("/v1/users/1", "X-Client-Id", "billing-svc");
            app.get("/v1/users/2", "X-Client-Id", "billing-svc");
            app.clock().now = Instant.parse("2027-03-01T00:00:00Z");
            app.get("/v1/users/3", "X-Client-Id", "billing-svc");

            ConfigurationTest.eventually(() -> {
                assertThat(calls(meters, "served")).isEqualTo(2);
                assertThat(calls(meters, "gone")).isEqualTo(1);
            });
            assertThat(meters.get("sunset4j.endpoint.sunset.time").tags("method", "GET", "http.route", "/v1/users/{id}")
                    .timeGauge().value()).isEqualTo(Instant.parse("2027-03-01T00:00:00Z").getEpochSecond());
            assertThat(meters.get("sunset4j.endpoint.sunset.time").tags("method", "*", "http.route", "/legacy/any")
                    .timeGauge()).isNotNull();
        }
    }

    @Test
    void publishesTheEarliestDateOfARoute() {
        RetiringEndpoint early = retiring("2027-03-01");
        RetiringEndpoint late = retiring("2027-04-01");
        for (List<RetiringEndpoint> endpoints : List.of(List.of(early, late), List.of(late, early))) {
            MeterRegistry meters = new SimpleMeterRegistry();
            StaticListableBeanFactory beans = new StaticListableBeanFactory(Map.of("meters", meters));
            new MetricsUsageSink(beans.getBeanProvider(MeterRegistry.class)).publishDates(endpoints);
            assertThat(meters.get("sunset4j.endpoint.sunset.time").timeGauge().value())
                    .isEqualTo(Instant.parse("2027-03-01T00:00:00Z").getEpochSecond());
        }
    }

    private static RetiringEndpoint retiring(String date) {
        return new RetiringEndpoint(
                "GET", "/split", null, SunsetPolicy.parse(date, null, null, null), RetiringEndpoint.Scope.HANDLER);
    }

    @Test
    void metricsCanBeTurnedOff() {
        try (TestApp app = TestApp.start(METERED, "sunset4j.sinks.metrics.enabled=false")) {
            assertThat(app.context.getBean(MeterRegistry.class).find("sunset4j.endpoint.sunset.time").meters()).isEmpty();
        }
    }

    @Test
    void marksTheServerSpan() {
        try (TestApp app = TestApp.start(TRACED)) {
            app.get("/v1/users/1", "X-Client-Id", "billing-svc");
            app.get("/v2/users/1", "X-Client-Id", "billing-svc");
        }
        assertThat(Tracing.spans.getFinishedSpanItems()).hasSize(2);
        SpanData deprecated = Tracing.spans.getFinishedSpanItems().get(0);
        assertThat(attribute(deprecated, "sunset4j.route")).isEqualTo("GET /v1/users/{id}");
        assertThat(attribute(deprecated, "sunset4j.caller")).isEqualTo("billing-svc");
        assertThat(attribute(deprecated, "sunset4j.outcome")).isEqualTo("served");
        assertThat(attribute(deprecated, "sunset4j.sunset")).isEqualTo("2027-03-01");
        assertThat(Tracing.spans.getFinishedSpanItems().get(1).getAttributes().isEmpty()).isTrue();
    }

    @Test
    void spanAttributesCanBeTurnedOff() {
        try (TestApp app = TestApp.start(TRACED, "sunset4j.sinks.otel.enabled=false")) {
            app.get("/v1/users/1");
        }
        assertThat(Tracing.spans.getFinishedSpanItems().get(0).getAttributes().isEmpty()).isTrue();
    }

    @Test
    void aFailingObserverNeverFailsTheRequest() {
        try (TestApp app = TestApp.start(new Class<?>[] {TestApp.Config.class, FailingObserver.class})) {
            assertThat(app.get("/v1/users/1").statusCode()).isEqualTo(200);
            assertThat(app.get("/actuator/deprecations").body()).contains("\"internalErrors\":1");
        }
    }

    @Test
    void summaryNamesEndpointsNearTheirDateAndWhoCallsThem(CapturedOutput output) {
        try (TestApp app = TestApp.start("sunset4j.brownout.enabled=true")) {
            DailySummary summary = app.context.getBean(DailySummary.class);
            app.clock().now = Instant.parse("2026-12-30T23:59:59Z");
            summary.log(true);
            assertThat(output).doesNotContain("GET /v1/users/{id} sunsets on");

            app.clock().now = Instant.parse("2026-12-31T00:00:00Z");
            summary.log(true);
            assertThat(output).contains("GET /v1/users/{id} sunsets on 2027-03-01 (60 days). Brownouts (dry-run) start on "
                    + "2027-01-30. No calls to this instance in the last 24 hours.");

            for (int i = 10; i < 22; i++) {
                app.get("/v1/users/1", "X-Client-Id", "svc-" + i);
            }
            summary.log(true);
            assertThat(output).contains("Called on this instance in the last 24 hours by svc-10, svc-11, svc-12, svc-13, "
                    + "svc-14, svc-15, svc-16, svc-17, svc-18, svc-19 and 2 more.");

            app.clock().now = Instant.parse("2027-02-28T00:00:00Z");
            summary.log(true);
            assertThat(output).contains("GET /v1/users/{id} sunsets on 2027-03-01 (1 day). No calls");
            app.clock().now = Instant.parse("2027-03-01T00:00:00Z");
            summary.log(true);
            assertThat(output).contains("GET /v1/users/{id} reached its sunset date 2027-03-01 today.");
            app.clock().now = Instant.parse("2027-03-02T00:00:00Z");
            summary.log(true);
            assertThat(output).contains("GET /v1/users/{id} reached its sunset date 2027-03-01. No calls");
        }
    }

    @Test
    void summaryAppearsAtStartupUnlessTurnedOff(CapturedOutput output) {
        TestApp.start("sunset4j.summary.nudge-before-brownout=90d").close();
        assertThat(output).contains("GET /v1/users/{id} sunsets on 2027-03-01 (90 days).")
                .doesNotContain("in the last 24 hours").doesNotContain("GET /legacy/b sunsets on");
        try (TestApp app = TestApp.start("sunset4j.summary.enabled=false")) {
            assertThat(app.context.getBeanProvider(DailySummary.class).getIfAvailable()).isNull();
        }
    }

    private static double calls(MeterRegistry meters, String outcome) {
        Counter counter = meters.find("sunset4j.deprecated.calls").tags("method", "GET", "http.route", "/v1/users/{id}",
                "caller", "billing-svc", "outcome", outcome, "sunset", "2027-03-01").counter();
        return counter == null ? 0 : counter.count();
    }

    private static String attribute(SpanData span, String key) {
        return span.getAttributes().get(AttributeKey.stringKey(key));
    }

    @Configuration(proxyBeanMethods = false)
    static class Metering {

        @Bean
        MeterRegistry meterRegistry() {
            return new SimpleMeterRegistry();
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class Tracing {

        static final InMemorySpanExporter spans = InMemorySpanExporter.create();

        /** Stands in for the server instrumentation of a tracing library. */
        @Bean
        Filter serverSpans() {
            SdkTracerProvider tracing = SdkTracerProvider.builder().addSpanProcessor(SimpleSpanProcessor.create(spans)).build();
            return (request, response, chain) -> {
                Span span = tracing.get("test").spanBuilder("server").startSpan();
                Scope scope = span.makeCurrent();
                try {
                    chain.doFilter(request, response);
                } finally {
                    scope.close();
                    span.end();
                }
            };
        }
    }

    @Configuration(proxyBeanMethods = false)
    static class FailingObserver {

        @Bean
        CallObserver failingObserver() {
            return (endpoint, caller, outcome) -> {
                throw new IllegalStateException("observer bug");
            };
        }
    }
}
