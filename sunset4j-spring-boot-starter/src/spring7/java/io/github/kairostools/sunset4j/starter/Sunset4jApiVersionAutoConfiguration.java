package io.github.kairostools.sunset4j.starter;

import java.util.List;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication;
import org.springframework.boot.autoconfigure.condition.ConditionalOnWebApplication.Type;
import org.springframework.boot.context.properties.bind.Bindable;
import org.springframework.boot.context.properties.bind.Binder;
import org.springframework.context.annotation.Bean;
import org.springframework.core.env.Environment;
import org.springframework.web.accept.ApiVersionStrategy;
import org.springframework.web.servlet.DispatcherServlet;

/** Picks up API versions that are deprecated in Spring Framework 7's own configuration. */
@AutoConfiguration
@ConditionalOnWebApplication(type = Type.SERVLET)
@ConditionalOnClass({DispatcherServlet.class, ApiVersionStrategy.class})
@ConditionalOnProperty(name = {"sunset4j.enabled", "sunset4j.api-versions.enabled"}, matchIfMissing = true)
public class Sunset4jApiVersionAutoConfiguration {

    @Bean
    ApiVersions.Factory sunset4jApiVersions(Environment environment) {
        List<String> supported = Binder.get(environment)
                .bind("spring.mvc.apiversion.supported", Bindable.listOf(String.class)).orElse(List.of());
        return mapping -> {
            ApiVersionStrategy strategy = mapping.getApiVersionStrategy();
            return strategy == null ? null : new SpringApiVersions(strategy, mapping.getHandlerMethods().keySet(), supported);
        };
    }
}
