package io.github.itsmykairos.sunset4j.it;

import static org.assertj.core.api.Assertions.assertThat;

import io.github.itsmykairos.sunset4j.Sunset;
import java.util.Map;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.test.system.CapturedOutput;
import org.springframework.boot.test.system.OutputCaptureExtension;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/** No Spring Security, Micrometer registry or OpenTelemetry here, so this also proves that those are optional. */
@ExtendWith(OutputCaptureExtension.class)
class ProviderAndConsumerTest {

    @Test
    void consumerIsWarnedAndProviderKnowsWhoCalls(CapturedOutput output) {
        try (ConfigurableApplicationContext provider = new SpringApplicationBuilder(Provider.class)
                .properties(Map.of("server.port", "0", "management.endpoints.web.exposure.include", "deprecations")).run();
                ConfigurableApplicationContext consumer = new SpringApplicationBuilder(Consumer.class)
                        .web(WebApplicationType.NONE).run()) {
            String url = "http://localhost:" + provider.getEnvironment().getProperty("local.server.port");
            RestClient client = consumer.getBean(RestClient.Builder.class)
                    .baseUrl(url).defaultHeader("X-Client-Id", "billing-svc").build();

            for (String name : new String[] {"anna", "ben"}) {
                assertThat(client.get().uri("/v1/users/{name}", name).retrieve().body(String.class)).isEqualTo("v1 " + name);
            }
            int gone = client.get().uri("/v1/retired").exchange((request, response) -> response.getStatusCode().value());

            assertThat(gone).isEqualTo(410);
            assertThat(output.getAll().split("/v1/users/", -1)).as("one warning for two URLs").hasSize(2);
            assertThat(output).contains("GET " + url + "/v1/users/anna is deprecated and sunsets on 2099-03-01")
                    .contains("Use /v2/users/anna. Guide: https://docs.example.com/migrate-users")
                    .contains("GET " + url + "/v1/retired reached its sunset date 2020-01-01");
            assertThat(client.get().uri("/actuator/deprecations").retrieve().body(String.class))
                    .contains("\"id\":\"billing-svc\",\"calls\":2,\"refused\":0")
                    .contains("\"id\":\"billing-svc\",\"calls\":1,\"refused\":1")
                    .contains("\"internalErrors\":0");
        }
        assertThat(output).contains("\"caller\":\"billing-svc\",\"calls\":2,\"outcome\":\"served\"")
                .contains("\"caller\":\"billing-svc\",\"calls\":1,\"outcome\":\"gone\"");
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import(Users.class)
    static class Provider {
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    static class Consumer {
    }

    @RestController
    static class Users {

        @GetMapping("/v1/users/{name}")
        @Sunset(date = "2099-03-01", deprecatedSince = "2026-12-01", replacement = "/v2/users/{name}",
                docs = "https://docs.example.com/migrate-users")
        String v1(@PathVariable String name) {
            return "v1 " + name;
        }

        @GetMapping("/v1/retired")
        @Sunset(date = "2020-01-01")
        String retired() {
            return "never seen";
        }
    }
}
