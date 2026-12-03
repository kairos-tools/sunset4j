package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.UsageCounter;
import io.github.kairostools.sunset4j.core.UsageSink;
import io.micrometer.core.instrument.MeterRegistry;
import io.opentelemetry.api.trace.Span;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.event.ContextRefreshedEvent;
import org.springframework.context.event.EventListener;
import org.springframework.core.Ordered;
import org.springframework.core.env.Environment;
import org.springframework.web.servlet.DispatcherServlet;
import org.springframework.web.servlet.config.annotation.InterceptorRegistry;
import org.springframework.web.servlet.config.annotation.WebMvcConfigurer;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;

/** Applies Sunset4j to Spring MVC applications. A {@link Clock} bean, if there is exactly one, supplies the time. */
@AutoConfiguration
@ConditionalOnWebApplication(type = Type.SERVLET)
@ConditionalOnClass(DispatcherServlet.class)
@ConditionalOnProperty(name = "sunset4j.enabled", matchIfMissing = true)
@EnableConfigurationProperties(Sunset4jProperties.class)
public class Sunset4jAutoConfiguration {

    @Bean
    SunsetRegistry sunset4jRegistry(ObjectProvider<RequestMappingInfoHandlerMapping> handlerMappings,
            ObjectProvider<ApiVersions.Factory> apiVersions, Sunset4jProperties properties) {
        return new SunsetRegistry(handlerMappings, apiVersions, properties.endpoints());
    }

    @Bean
    UsageCounter sunset4jUsageCounter(Sunset4jProperties properties) {
        return new UsageCounter(properties.maxCallersPerEndpoint(), properties.maxCallers());
    }

    @Bean
    FailureLog sunset4jFailureLog() {
        return new FailureLog();
    }

    @Bean
    EnforcementSwitch sunset4jEnforcementSwitch(Environment environment) {
        return new EnforcementSwitch(environment);
    }

    @Bean
    Brownouts sunset4jBrownouts(Sunset4jProperties properties, EnforcementSwitch enforcement) {
        return new Brownouts(properties.brownout(), enforcement);
    }

    @Bean
    @ConditionalOnMissingBean
    CallerResolver sunset4jCallerResolver(Sunset4jProperties properties) {
        return new ConfiguredCallerResolver(properties.callerId());
    }

    @Bean
    WebMvcConfigurer sunset4jWebMvcConfigurer(SunsetRegistry registry, CallerResolver callers, UsageCounter counter,
            EnforcementSwitch enforcement, Brownouts brownouts, ObjectProvider<CallObserver> observers,
            FailureLog failures, ObjectProvider<Clock> clock, Sunset4jProperties properties) {
        SunsetInterceptor interceptor = new SunsetInterceptor(registry, callers, counter, enforcement, brownouts,
                observers.orderedStream().toList(), failures, clock(clock), properties);
        return new WebMvcConfigurer() {
            @Override
            public void addInterceptors(InterceptorRegistry interceptors) {
                // First, so that responses from other interceptors carry the headers too.
                interceptors.addInterceptor(interceptor).order(Ordered.HIGHEST_PRECEDENCE);
            }
        };
    }

    @Bean
    SinkScheduler sunset4jSinkScheduler(UsageCounter counter, FailureLog failures, ObjectProvider<UsageSink> sinks,
            ObjectProvider<BuiltInSink> builtIn, ObjectProvider<Clock> clock, Sunset4jProperties properties) {
        SinkScheduler scheduler = new SinkScheduler(counter, failures);
        Sunset4jProperties.Sink logging = properties.sinks().logging();
        if (logging.enabled()) {
            scheduler.add(new LoggingUsageSink(properties.instanceId(), clock(clock)), logging.interval(),
                    "sunset4j.sinks.logging.interval");
        }
        builtIn.orderedStream().forEach(sink -> scheduler.add(sink.sink(), sink.interval(), sink.property()));
        Sunset4jProperties.Sink custom = properties.sinks().custom();
        if (custom.enabled()) {
            sinks.orderedStream().forEach(
                    sink -> scheduler.add(sink, custom.interval(), "sunset4j.sinks.custom.interval"));
        }
        return scheduler;
    }

    @Bean
    @ConditionalOnProperty(name = "sunset4j.summary.enabled", matchIfMissing = true)
    DailySummary sunset4jDailySummary(SunsetRegistry registry, UsageCounter counter, Brownouts brownouts,
            FailureLog failures, ObjectProvider<Clock> clock, Sunset4jProperties properties) {
        return new DailySummary(registry, counter, brownouts, failures, clock(clock),
                properties.summary().nudgeBeforeBrownout());
    }

    static Clock clock(ObjectProvider<Clock> clock) {
        return clock.getIfUnique(Clock::systemUTC);
    }

    /**
     * The registry is looked up when it is used, because the auto-configuration that creates it has a different name in
     * Boot 3 and Boot 4, so this one cannot be ordered after it.
     */
    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterRegistry.class)
    @ConditionalOnProperty(name = "sunset4j.sinks.metrics.enabled", matchIfMissing = true)
    static class MetricsConfiguration {

        private final MetricsUsageSink sink;
        private final SunsetRegistry endpoints;

        MetricsConfiguration(ObjectProvider<MeterRegistry> registry, SunsetRegistry endpoints) {
            this.sink = new MetricsUsageSink(registry);
            this.endpoints = endpoints;
        }

        @Bean
        BuiltInSink sunset4jMetricsSink(Sunset4jProperties properties) {
            return new BuiltInSink(sink, properties.sinks().metrics().interval(), "sunset4j.sinks.metrics.interval");
        }

        @EventListener(ContextRefreshedEvent.class)
        void publishDates() {
            sink.publishDates(endpoints.endpoints());
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(Span.class)
    @ConditionalOnProperty(name = "sunset4j.sinks.otel.enabled", matchIfMissing = true)
    static class OpenTelemetryConfiguration {

        @Bean
        CallObserver sunset4jSpanAttributes() {
            return new SpanAttributes();
        }
    }
}
