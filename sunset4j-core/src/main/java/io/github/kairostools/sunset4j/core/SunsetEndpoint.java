package io.github.kairostools.sunset4j.core;

import java.util.Objects;

/**
 * A deprecated endpoint.
 *
 * @param route HTTP method and path pattern, for example {@code GET /v1/users/{id}}
 * @param policy its retirement policy
 */
public record SunsetEndpoint(String route, SunsetPolicy policy) {

    public SunsetEndpoint {
        Objects.requireNonNull(route, "route");
        Objects.requireNonNull(policy, "policy");
    }
}
