package io.github.kairostools.sunset4j.core;

/** What happened to a call to a deprecated endpoint. */
public enum Outcome {
    /** The endpoint handled the call. */
    SERVED,
    /** The endpoint handled the call, but a brownout would have failed it if brownouts were not in dry-run mode. */
    BROWNOUT_DRY_RUN,
    /** The call was failed on purpose before the sunset date. */
    BROWNOUT,
    /** The call was refused because the sunset date has passed. */
    GONE;

    /** Whether the caller got an error instead of an answer. */
    public boolean isRefused() {
        return this == BROWNOUT || this == GONE;
    }
}
