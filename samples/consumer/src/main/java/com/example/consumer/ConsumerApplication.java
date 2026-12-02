package com.example.consumer;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.client.RestClient;

/** Nothing here mentions Sunset4j: having the client module on the classpath is enough. */
@SpringBootApplication
@RestController
public class ConsumerApplication {

    private final RestClient users;

    public ConsumerApplication(RestClient.Builder builder, @Value("${users.url}") String url) {
        this.users = builder.baseUrl(url).defaultHeader("X-Client-Id", "billing-svc").build();
    }

    public static void main(String[] args) {
        SpringApplication.run(ConsumerApplication.class, args);
    }

    @GetMapping("/invoices/{userId}")
    public String invoice(@PathVariable String userId) {
        return "Invoice for " + users.get().uri("/v1/users/{id}", userId).retrieve().body(String.class);
    }
}
