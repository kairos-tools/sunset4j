package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.UsageCounter;
import java.time.Clock;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.actuate.autoconfigure.endpoint.condition.ConditionalOnAvailableEndpoint;
import org.springframework.boot.actuate.endpoint.annotation.Endpoint;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.context.annotation.Bean;

/** Adds the report and the off switch when Spring Boot Actuator is present. */
@AutoConfiguration(after = Sunset4jAutoConfiguration.class)
@ConditionalOnClass({Endpoint.class, ConditionalOnAvailableEndpoint.class})
@ConditionalOnBean(SunsetRegistry.class)
public class Sunset4jActuatorAutoConfiguration {

    @Bean
    @ConditionalOnAvailableEndpoint
    DeprecationsEndpoint sunset4jDeprecationsEndpoint(
            SunsetRegistry registry, UsageCounter counter, Brownouts brownouts, FailureLog failures,
            ObjectProvider<Clock> clock) {
        return new DeprecationsEndpoint(
                registry, counter, brownouts, failures, Sunset4jAutoConfiguration.clock(clock));
    }

    @Bean
    @ConditionalOnAvailableEndpoint
    SunsetEnforcementEndpoint sunset4jEnforcementEndpoint(EnforcementSwitch enforcement) {
        return new SunsetEnforcementEndpoint(enforcement);
    }
}
