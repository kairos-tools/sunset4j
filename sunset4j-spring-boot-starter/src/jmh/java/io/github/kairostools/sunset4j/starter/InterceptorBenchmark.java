package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.Sunset;
import io.github.kairostools.sunset4j.core.UsageCounter;
import java.time.Clock;
import java.util.Map;
import java.util.concurrent.TimeUnit;
import org.openjdk.jmh.annotations.Benchmark;
import org.openjdk.jmh.annotations.BenchmarkMode;
import org.openjdk.jmh.annotations.Fork;
import org.openjdk.jmh.annotations.Measurement;
import org.openjdk.jmh.annotations.Mode;
import org.openjdk.jmh.annotations.OutputTimeUnit;
import org.openjdk.jmh.annotations.Scope;
import org.openjdk.jmh.annotations.Setup;
import org.openjdk.jmh.annotations.State;
import org.openjdk.jmh.annotations.TearDown;
import org.openjdk.jmh.annotations.Threads;
import org.openjdk.jmh.annotations.Warmup;
import org.springframework.boot.autoconfigure.EnableAutoConfiguration;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.context.annotation.Import;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.HandlerMapping;

/** The interceptor alone, including the cost of the mock request and response (see {@link #mocksOnly}). */
@State(Scope.Benchmark)
@BenchmarkMode(Mode.AverageTime)
@OutputTimeUnit(TimeUnit.MICROSECONDS)
@Fork(1)
@Warmup(iterations = 3, time = 1)
@Measurement(iterations = 5, time = 1)
@Threads(4)
public class InterceptorBenchmark {

    private ConfigurableApplicationContext context;
    private SunsetInterceptor interceptor;
    private HandlerMethod deprecated;
    private HandlerMethod current;

    @Setup
    public void start() throws Exception {
        context = new SpringApplicationBuilder(App.class).run("--server.port=0", "--spring.main.banner-mode=off");
        interceptor = new SunsetInterceptor(context.getBean(SunsetRegistry.class), context.getBean(CallerResolver.class),
                context.getBean(UsageCounter.class),
                context.getBean(EnforcementSwitch.class), context.getBean(Brownouts.class),
                context.getBeanProvider(CallObserver.class).stream().toList(), context.getBean(FailureLog.class),
                Clock.systemUTC(), context.getBean(Sunset4jProperties.class));
        Users users = context.getBean(Users.class);
        deprecated = new HandlerMethod(users, "v1");
        current = new HandlerMethod(users, "v2");
    }

    @TearDown
    public void stop() {
        context.close();
    }

    @Benchmark
    public Object mocksOnly() {
        return new Object[] {request(), new MockHttpServletResponse()};
    }

    @Benchmark
    public Object deprecatedEndpoint() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        interceptor.preHandle(request(), response, deprecated);
        return response;
    }

    @Benchmark
    public Object currentEndpoint() {
        MockHttpServletResponse response = new MockHttpServletResponse();
        interceptor.preHandle(request(), response, current);
        return response;
    }

    private static MockHttpServletRequest request() {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/v1/users/42");
        request.addHeader("X-Client-Id", "billing-svc");
        request.setAttribute(HandlerMapping.BEST_MATCHING_PATTERN_ATTRIBUTE, "/v1/users/{id}");
        request.setAttribute(HandlerMapping.URI_TEMPLATE_VARIABLES_ATTRIBUTE, Map.of("id", "42"));
        return request;
    }

    @Configuration(proxyBeanMethods = false)
    @EnableAutoConfiguration
    @Import(Users.class)
    static class App {
    }

    @RestController
    static class Users {

        @GetMapping("/v1/users/{id}")
        @Sunset(date = "2099-03-01", deprecatedSince = "2026-12-01", replacement = "/v2/users/{id}",
                docs = "https://docs.example.com/migrate-users")
        public void v1() {
        }

        @GetMapping("/v2/users/{id}")
        public void v2() {
        }
    }
}
