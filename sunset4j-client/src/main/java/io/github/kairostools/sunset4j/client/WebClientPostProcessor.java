package io.github.kairostools.sunset4j.client;

import java.util.List;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.beans.factory.config.BeanPostProcessor;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.WebClient;

/** Adds the filter to {@code WebClient} beans and builders. */
class WebClientPostProcessor implements BeanPostProcessor {

    private final ObjectProvider<DeprecationExchangeFilter> filter;

    WebClientPostProcessor(ObjectProvider<DeprecationExchangeFilter> filter) {
        this.filter = filter;
    }

    @Override
    public Object postProcessAfterInitialization(Object bean, String beanName) {
        if (bean instanceof WebClient.Builder builder) {
            builder.filters(this::addIfAbsent);
        } else if (bean instanceof WebClient client) {
            WebClient.Builder builder = client.mutate();
            // A mock returns null here.
            return builder == null ? client : builder.filters(this::addIfAbsent).build();
        }
        return bean;
    }

    private void addIfAbsent(List<ExchangeFilterFunction> filters) {
        if (filters.stream().noneMatch(DeprecationExchangeFilter.class::isInstance)) {
            filters.add(filter.getObject());
        }
    }
}
