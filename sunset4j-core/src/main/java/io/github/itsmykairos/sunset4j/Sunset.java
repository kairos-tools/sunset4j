package io.github.itsmykairos.sunset4j;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;

/**
 * Declares that an endpoint, or every endpoint of a controller, is being retired. An annotation on a method replaces
 * the one on its class completely. Invalid values stop the application from starting.
 *
 * <pre>{@code
 * @GetMapping("/v1/users/{id}")
 * @Sunset(date = "2027-03-01", replacement = "/v2/users/{id}")
 * }</pre>
 */
@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
public @interface Sunset {

    /** First day the endpoint is gone, as {@code yyyy-MM-dd}. It goes away at midnight UTC. */
    String date();

    /** Day the endpoint was deprecated, as {@code yyyy-MM-dd}. Without it no {@code Deprecation} header is sent. */
    String deprecatedSince() default "";

    /**
     * Path (without the context path) or absolute URL that replaces the endpoint. {@code {name}} is filled in from the
     * request's path variable of the same name, and {@code {*name}} from a multi-segment one.
     */
    String replacement() default "";

    /** Absolute URL of the migration guide. */
    String docs() default "";
}
