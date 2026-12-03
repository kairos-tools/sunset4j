package io.github.kairostools.sunset4j.starter;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.time.LocalDate;
import java.util.List;
import org.springframework.web.method.HandlerMethod;
import org.springframework.web.servlet.mvc.method.RequestMappingInfo;
import org.springframework.web.servlet.mvc.method.RequestMappingInfoHandlerMapping;

/**
 * The API versions of one handler mapping, which exist since Spring Framework 7. This interface keeps the classes of
 * that version out of code that also has to load on Spring Framework 6.
 */
interface ApiVersions {

    /** The version a mapping was declared with, or null. */
    Object mappedVersion(RequestMappingInfo info);

    /** The versions that Spring announces as deprecated and that reach this mapping by this method and pattern. */
    List<Deprecation> deprecations(RequestMappingInfo info, HandlerMethod handler, String method, String pattern);

    /** Whether the request asks for this version and Spring announces its sunset in the response. */
    boolean isAnnounced(Object version, HttpServletRequest request, HandlerMethod handler);

    /** Writes Spring's headers now, for a response that will not get as far as Spring's own interceptor. */
    void announce(Object version, HttpServletRequest request, HttpServletResponse response, HandlerMethod handler);

    /**
     * What Spring announces about a version.
     *
     * @param deprecatedSince null if not configured
     * @param sunset null if not configured; the next day if the configured time is not midnight UTC, so that no call is
     *     refused before the announced moment
     * @param hasLink whether Spring sends a link to a guide
     * @param docs that link if it is an absolute URL, otherwise null
     */
    record Deprecation(Object version, LocalDate deprecatedSince, LocalDate sunset, boolean hasLink, String docs) {
    }

    /** Present on Spring Framework 7. */
    interface Factory {

        /** Null if the mapping does not use API versions. */
        ApiVersions create(RequestMappingInfoHandlerMapping mapping);
    }
}
