package io.github.itsmykairos.sunset4j.client;

import java.io.IOException;
import org.springframework.http.HttpRequest;
import org.springframework.http.client.ClientHttpRequestExecution;
import org.springframework.http.client.ClientHttpRequestInterceptor;
import org.springframework.http.client.ClientHttpResponse;

/** Watches responses to {@code RestClient} and {@code RestTemplate} calls. */
public class DeprecationInterceptor implements ClientHttpRequestInterceptor {

    private final DeprecationWarner warner;

    public DeprecationInterceptor(DeprecationWarner warner) {
        this.warner = warner;
    }

    @Override
    public ClientHttpResponse intercept(HttpRequest request, byte[] body, ClientHttpRequestExecution execution)
            throws IOException {
        ClientHttpResponse response = execution.execute(request, body);
        warner.inspect(request.getMethod().name(), request.getURI(), response.getHeaders());
        return response;
    }
}
