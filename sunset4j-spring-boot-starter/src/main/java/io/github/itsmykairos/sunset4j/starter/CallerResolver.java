package io.github.itsmykairos.sunset4j.starter;

import jakarta.servlet.http.HttpServletRequest;

/**
 * Names the caller of a request. Define a bean of this type to replace the configured sources. The result is logged
 * and reported, so it must never be a token, email or IP address; pass untrusted input through
 * {@link io.github.itsmykairos.sunset4j.core.CallerId#clean}.
 */
@FunctionalInterface
public interface CallerResolver {

    /** The caller's name, or {@link io.github.itsmykairos.sunset4j.core.CallerId#UNKNOWN}. */
    String resolve(HttpServletRequest request);
}
