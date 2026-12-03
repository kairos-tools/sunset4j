package io.github.kairostools.sunset4j.client;

import io.micrometer.core.instrument.MeterRegistry;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.client.RestClient;
import org.springframework.web.reactive.function.client.WebClient;

/**
 * Watches every {@code RestClient}, {@code RestTemplate} and {@code WebClient} that is a bean or comes from a builder
 * bean. Clients created by hand need {@link DeprecationInterceptor} or {@link DeprecationExchangeFilter} added.
 */
@AutoConfiguration
@ConditionalOnClass(HttpHeaders.class)
@ConditionalOnProperty(name = "sunset4j.client.enabled", matchIfMissing = true)
@EnableConfigurationProperties(Sunset4jClientProperties.class)
public class Sunset4jClientAutoConfiguration {

    @Bean
    DeprecationWarner sunset4jDeprecationWarner(Sunset4jClientProperties properties, ObjectProvider<Clock> clock,
            ObjectProvider<DeprecationWarner.CallListener> listener) {
        return new DeprecationWarner(
                properties.warnInterval(), clock.getIfUnique(Clock::systemUTC), listener.getIfAvailable());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(MeterRegistry.class)
    @ConditionalOnProperty(name = "sunset4j.client.metrics.enabled", matchIfMissing = true)
    static class Metrics {

        @Bean
        DeprecationWarner.CallListener sunset4jDeprecatedCallMeter(ObjectProvider<MeterRegistry> registry) {
            return new DeprecatedCallMeter(registry);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(RestClient.class)
    static class Blocking {

        @Bean
        DeprecationInterceptor sunset4jDeprecationInterceptor(DeprecationWarner warner) {
            return new DeprecationInterceptor(warner);
        }

        @Bean
        static BlockingClientPostProcessor sunset4jBlockingClientPostProcessor(
                ObjectProvider<DeprecationInterceptor> interceptor) {
            return new BlockingClientPostProcessor(interceptor);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnClass(WebClient.class)
    static class Reactive {

        @Bean
        DeprecationExchangeFilter sunset4jDeprecationExchangeFilter(DeprecationWarner warner) {
            return new DeprecationExchangeFilter(warner);
        }

        @Bean
        static WebClientPostProcessor sunset4jWebClientPostProcessor(ObjectProvider<DeprecationExchangeFilter> filter) {
            return new WebClientPostProcessor(filter);
        }
    }
}
