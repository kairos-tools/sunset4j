package io.github.kairostools.sunset4j.client;

import org.springframework.web.reactive.function.client.ClientRequest;
import org.springframework.web.reactive.function.client.ClientResponse;
import org.springframework.web.reactive.function.client.ExchangeFilterFunction;
import org.springframework.web.reactive.function.client.ExchangeFunction;
import reactor.core.publisher.Mono;

/** Watches responses to {@code WebClient} calls. */
public class DeprecationExchangeFilter implements ExchangeFilterFunction {

    private final DeprecationWarner warner;

    public DeprecationExchangeFilter(DeprecationWarner warner) {
        this.warner = warner;
    }

    @Override
    public Mono<ClientResponse> filter(ClientRequest request, ExchangeFunction next) {
        return next.exchange(request).doOnNext(response ->
                warner.inspect(request.method().name(), request.url(), response.headers().asHttpHeaders()));
    }
}
