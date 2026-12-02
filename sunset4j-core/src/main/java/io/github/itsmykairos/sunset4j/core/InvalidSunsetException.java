package io.github.itsmykairos.sunset4j.core;

/** A sunset was declared with values that cannot be right. */
public class InvalidSunsetException extends IllegalArgumentException {

    public InvalidSunsetException(String message) {
        super(message);
    }
}
