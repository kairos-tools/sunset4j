package io.github.kairostools.sunset4j.client;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

import com.sun.net.httpserver.HttpServer;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.util.Map;
import java.util.function.Consumer;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.web.client.RestClient;
import org.springframework.web.client.RestTemplate;
import org.springframework.web.reactive.function.client.WebClient;

@ExtendWith(OutputCaptureExtension.class)
class ClientAutoConfigurationTest {

    private HttpServer server;
    private String url;

    @BeforeEach
    void startServer() throws Exception {
        server = HttpServer.create(new InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0);
        server.createContext("/", exchange -> {
            exchange.getResponseHeaders().add("Sunset", "Sat, 01 Mar 2099 00:00:00 GMT");
            exchange.getResponseHeaders().add("Deprecation", "@1796083200");
            exchange.sendResponseHeaders(exchange.getRequestURI().getPath().equals("/gone") ? 410 : 204, -1);
            exchange.close();
        });
        server.start();
        url = "http://localhost:" + server.getAddress().getPort();
    }

    @AfterEach
    void stopServer() {
        server.stop(0);
    }

    @Test
    void watchesRestClient(CapturedOutput output) {
        run(context -> {
            context.getBean(RestClient.Builder.class).build().get().uri(url + "/rest-client-builder").retrieve().toBodilessEntity();
            context.getBean(RestClient.class).get().uri(url + "/rest-client").retrieve().toBodilessEntity();
        });
        assertWarnedOnce(output, "/rest-client-builder");
        assertWarnedOnce(output, "/rest-client");
    }

    @Test
    void watchesRestTemplate(CapturedOutput output) {
        run(context -> {
            context.getBean("restTemplate", RestTemplate.class).getForEntity(url + "/rest-template", String.class);
            builtRestTemplate(context).getForEntity(url + "/rest-template-builder", String.class);
        });
        assertWarnedOnce(output, "/rest-template");
        assertWarnedOnce(output, "/rest-template-builder");
    }

    @Test
    void watchesWebClient(CapturedOutput output) {
        run(context -> {
            context.getBean(WebClient.Builder.class).build().get().uri(url + "/web-client-builder").retrieve().toBodilessEntity().block();
            context.getBean(WebClient.class).get().uri(url + "/web-client").retrieve().toBodilessEntity().block();
        });
        assertWarnedOnce(output, "/web-client-builder");
        assertWarnedOnce(output, "/web-client");
    }

    @Test
    void warnsAboutRefusedCallsToo(CapturedOutput output) {
        run(context -> context.getBean(RestClient.class).get().uri(url + "/gone")
                .retrieve().onStatus(status -> status.value() == 410, (request, response) -> { }).toBodilessEntity());
        assertWarnedOnce(output, "/gone");
    }

    @Test
    void canBeTurnedOff(CapturedOutput output) {
        run(context -> context.getBean(RestClient.class).get().uri(url + "/off").retrieve().toBodilessEntity(),
                "--sunset4j.client.enabled=false");
        assertThat(output).doesNotContain("is deprecated");
    }

    @Test
    void leavesMocksAlone() {
        RestClient restClient = mock(RestClient.class);
        assertThat(new BlockingClientPostProcessor(null).postProcessAfterInitialization(restClient, "mock")).isSameAs(restClient);
        WebClient webClient = mock(WebClient.class);
        assertThat(new WebClientPostProcessor(null).postProcessAfterInitialization(webClient, "mock")).isSameAs(webClient);
    }

    private void assertWarnedOnce(CapturedOutput output, String path) {
        assertThat(output.getAll().split("GET " + url + path + " is deprecated", -1)).hasSize(2);
    }

    /** RestTemplateBuilder lives in a different package in Boot 4. */
    private static RestTemplate builtRestTemplate(ConfigurableApplicationContext context) {
        try {
            Object builder = context.getBean("restTemplateBuilder");
            return (RestTemplate) builder.getClass().getMethod("build").invoke(builder);
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException(e);
        }
    }

    private static void run(Consumer<ConfigurableApplicationContext> test, String... args) {
        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(App.class)
                .web(WebApplicationType.NONE).properties(Map.of("spring.main.banner-mode", "off")).run(args)) {
            test.accept(context);
        }
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class App {

        @Bean
        RestTemplate restTemplate() {
            return new RestTemplate();
        }

        /** Already watched through its builder, so it must not be watched twice. */
        @Bean
        RestClient restClient(RestClient.Builder builder) {
            return builder.build();
        }

        @Bean
        WebClient webClient() {
            return WebClient.create();
        }
    }
}
