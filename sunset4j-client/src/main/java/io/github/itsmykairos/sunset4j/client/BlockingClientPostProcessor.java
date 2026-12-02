package io.github.itsmykairos.sunset4j.client;

import java.lang.reflect.InvocationTargetException;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;

/**
 * Adds the interceptor to client beans and builders. Boot's own customizer interfaces moved to another package in
 * Boot 4, so they cannot be used from one jar that supports both.
 */
class BlockingClientPostProcessor implements BeanPostProcessor {

    private static final Set<String> REST_TEMPLATE_BUILDERS = Set.of(
            "org.springframework.boot.web.client.RestTemplateBuilder",
            "org.springframework.boot.restclient.RestTemplateBuilder");

    private final ObjectProvider<DeprecationInterceptor> interceptor;

    BlockingClientPostProcessor(ObjectProvider<DeprecationInterceptor> interceptor) {
        this.interceptor = interceptor;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof RestClient.Builder builder) {
            builder.requestInterceptors(this::addIfAbsent);
        } else if (bean instanceof RestClient client) {
            RestClient.Builder builder = client.mutate();
            // A mock returns null here.
            return builder == null ? client : builder.requestInterceptors(this::addIfAbsent).build();
        } else if (bean instanceof RestTemplate template) {
            List<ClientHttpRequestInterceptor> interceptors = template.getInterceptors();
            if (interceptors != null) {
                addIfAbsent(interceptors);
            }
        } else if (REST_TEMPLATE_BUILDERS.contains(bean.getClass().getName())) {
            return addToRestTemplateBuilder(bean);
        }
        return bean;
    }

    private void addIfAbsent(List<ClientHttpRequestInterceptor> interceptors) {
        if (interceptors.stream().noneMatch(DeprecationInterceptor.class::isInstance)) {
            interceptors.add(interceptor.getObject());
        }
    }

    private Object addToRestTemplateBuilder(Object builder) {
        try {
            return builder.getClass().getMethod("additionalInterceptors", Collection.class)
                    .invoke(builder, List.of(interceptor.getObject()));
        } catch (NoSuchMethodException | IllegalAccessException | InvocationTargetException e) {
            return builder;
        }
    }
}
