package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.Sunset;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.Callable;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.web.bind.annotation.DeleteMapping;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

/** A real application on a random port, driven over HTTP so that it works the same on every Boot version. */
class TestApp implements AutoCloseable {

    private static final HttpClient HTTP = HttpClient.newHttpClient();

    final ConfigurableApplicationContext context;

    private TestApp(ConfigurableApplicationContext context) {
        this.context = context;
    }

    static TestApp start(String... properties) {
        return start(new Class<?>[] {Config.class}, properties);
    }

    static TestApp start(Class<?>[] sources, String... properties) {
        List<String> args = new ArrayList<>(List.of("--server.port=0", "--spring.main.banner-mode=off"));
        if (Arrays.stream(properties).noneMatch(p -> p.startsWith("management.endpoints.web.exposure.include="))) {
            args.add("--management.endpoints.web.exposure.include=*");
        }
        Arrays.stream(properties).map(p -> "--" + p).forEach(args::add);
        return new TestApp(new SpringApplicationBuilder(sources).run(args.toArray(String[]::new)));
    }

    MutableClock clock() {
        return context.getBean(MutableClock.class);
    }

    HttpResponse<String> get(String path, String... headers) {
        return send("GET", path, null, headers);
    }

    HttpResponse<String> send(String method, String path, String json, String... headers) {
        HttpRequest.Builder request = HttpRequest.newBuilder(
                URI.create("http://localhost:" + context.getEnvironment().getProperty("local.server.port") + path));
        if (headers.length > 0) {
            request.headers(headers);
        }
        if (json != null) {
            request.header("Content-Type", "application/json");
        }
        request.method(method, json == null
                ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(json));
        try {
            return HTTP.send(request.build(), HttpResponse.BodyHandlers.ofString());
        } catch (Exception e) {
            throw new IllegalStateException(e);
        }
    }

    @Override
    public void close() {
        context.close();
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import({Users.class, Legacy.class})
    static class Config {

        @Bean
        MutableClock clock() {
            return new MutableClock();
        }
    }

    @RestController
    static class Users {

        @GetMapping("/v1/users/{id}")
        @Sunset(date = "2027-03-01", deprecatedSince = "2026-12-01", replacement = "/v2/users/{id}",
                docs = "https://docs.example.com/migrate-users")
        String v1(@PathVariable String id) {
            return "v1 " + id;
        }

        @GetMapping("/v2/users/{id}")
        String v2(@PathVariable String id) {
            return "v2 " + id;
        }

        @GetMapping("/v1/files/{*path}")
        @Sunset(date = "2027-03-01", replacement = "/v2/files{*path}")
        String files(@PathVariable String path) {
            return path;
        }

        @GetMapping("/v1/pages/{*path}")
        @Sunset(date = "2027-03-01", replacement = "/v2/pages/{*path}")
        String pages(@PathVariable String path) {
            return path;
        }

        @GetMapping("/v1/async")
        @Sunset(date = "2027-03-01")
        Callable<String> async() {
            return () -> "async";
        }

        @GetMapping("/v1/broken")
        @Sunset(date = "2027-03-01")
        String broken() {
            throw new IllegalStateException("application bug");
        }
    }

    @RestController
    @RequestMapping("/legacy")
    @Sunset(date = "2027-06-01", replacement = "/new/{missing}")
    static class Legacy {

        @GetMapping({"/a", "/b"})
        String read() {
            return "read";
        }

        @DeleteMapping("/a")
        @Sunset(date = "2027-01-15")
        String delete() {
            return "deleted";
        }

        @RequestMapping("/any")
        String any() {
            return "any";
        }
    }
}
