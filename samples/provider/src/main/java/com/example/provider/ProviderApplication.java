package com.example.provider;

import io.github.kairostools.sunset4j.Sunset;
import org.springframework.boot.SpringApplication;
import org.springframework.boot.autoconfigure.SpringBootApplication;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RestController;

@SpringBootApplication
@RestController
public class ProviderApplication {

    public static void main(String[] args) {
        SpringApplication.run(ProviderApplication.class, args);
    }

    record UserV1(String id, String name) {
    }

    record UserV2(String id, String firstName, String lastName) {
    }

    /** Being retired: still works, but announces it. */
    @GetMapping("/v1/users/{id}")
    @Sunset(
            date = "2027-03-01",
            deprecatedSince = "2026-12-01",
            replacement = "/v2/users/{id}",
            docs = "https://docs.example.com/migrate-users")
    public UserV1 userV1(@PathVariable String id) {
        return new UserV1(id, "Asha Rao");
    }

    @GetMapping("/v2/users/{id}")
    public UserV2 userV2(@PathVariable String id) {
        return new UserV2(id, "Asha", "Rao");
    }

    /** Already retired: answers 410 Gone. */
    @GetMapping("/v0/users/{id}")
    @Sunset(date = "2026-06-01", deprecatedSince = "2026-01-01", replacement = "/v2/users/{id}")
    public UserV1 userV0(@PathVariable String id) {
        return new UserV1(id, "Asha Rao");
    }
}
