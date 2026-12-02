package io.github.kairostools.sunset4j.core;

/** What happened to a call to a deprecated endpoint. */
public enum Outcome {
    /** The endpoint handled the call. */
    SERVED,
    /** The call was failed on purpose before the sunset date. */
    BROWNOUT,
    /** The call was refused because the sunset date has passed. */
    GONE
}
