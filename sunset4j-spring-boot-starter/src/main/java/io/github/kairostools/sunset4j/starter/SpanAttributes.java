package io.github.kairostools.sunset4j.starter;

import io.github.kairostools.sunset4j.core.Outcome;
import io.github.kairostools.sunset4j.core.SunsetEndpoint;
import io.opentelemetry.api.trace.Span;
import java.util.Locale;

/** Marks the current server span, so that traces show which upstream request led to a deprecated call. */
final class SpanAttributes implements CallObserver {

    @Override
    public void onCall(SunsetEndpoint endpoint, String caller, Outcome outcome) {
        Span span = Span.current();
        if (span.isRecording()) {
            span.setAttribute("sunset4j.route", endpoint.route());
            span.setAttribute("sunset4j.caller", caller);
            span.setAttribute("sunset4j.outcome", outcome.name().toLowerCase(Locale.ROOT));
            span.setAttribute("sunset4j.sunset", endpoint.policy().sunset().toString());
        }
    }
}
