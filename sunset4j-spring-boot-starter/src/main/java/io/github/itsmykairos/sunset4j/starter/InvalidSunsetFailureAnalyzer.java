package io.github.itsmykairos.sunset4j.starter;

import io.github.itsmykairos.sunset4j.core.InvalidSunsetException;
import org.springframework.boot.diagnostics.AbstractFailureAnalyzer;
import org.springframework.boot.diagnostics.FailureAnalysis;

/** Replaces the stack trace of an invalid sunset with a short explanation. */
class InvalidSunsetFailureAnalyzer extends AbstractFailureAnalyzer<InvalidSunsetException> {

    @Override
    protected FailureAnalysis analyze(Throwable rootFailure, InvalidSunsetException cause) {
        return new FailureAnalysis(cause.getMessage(), "Correct the listed @Sunset values.", cause);
    }
}
