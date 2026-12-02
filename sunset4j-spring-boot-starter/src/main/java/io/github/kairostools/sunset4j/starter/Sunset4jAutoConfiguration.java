package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.UsageCounter;
import io.github.kairostools.sunset4j.core.UsageSink;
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
    SunsetRegistry sunset4jRegistry(ObjectProvider<RequestMappingInfoHandlerMapping> handlerMappings) {
        return new SunsetRegistry(handlerMappings);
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
    @ConditionalOnMissingBean
    CallerResolver sunset4jCallerResolver(Sunset4jProperties properties) {
        return new ConfiguredCallerResolver(properties.callerId());
    }

    @Bean
    WebMvcConfigurer sunset4jWebMvcConfigurer(SunsetRegistry registry, CallerResolver callers, UsageCounter counter,
            EnforcementSwitch enforcement, FailureLog failures, ObjectProvider<Clock> clock,
            Sunset4jProperties properties) {
        SunsetInterceptor interceptor = new SunsetInterceptor(
                registry, callers, counter, enforcement, failures, clock(clock), properties);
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
            ObjectProvider<Clock> clock, Sunset4jProperties properties) {
        SinkScheduler scheduler = new SinkScheduler(counter, failures);
        Sunset4jProperties.Sink logging = properties.sinks().logging();
        if (logging.enabled()) {
            scheduler.add(new LoggingUsageSink(properties.instanceId(), clock(clock)), logging.interval(),
                    "sunset4j.sinks.logging.interval");
        }
        Sunset4jProperties.Sink custom = properties.sinks().custom();
        if (custom.enabled()) {
            sinks.orderedStream().forEach(
                    sink -> scheduler.add(sink, custom.interval(), "sunset4j.sinks.custom.interval"));
        }
        return scheduler;
    }

    static Clock clock(ObjectProvider<Clock> clock) {
        return clock.getIfUnique(Clock::systemUTC);
    }
}
