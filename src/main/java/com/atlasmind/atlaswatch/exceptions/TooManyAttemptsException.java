package com.atlasmind.atlaswatch.exceptions;

/** Thrown when someone has used up a limit and must wait. Maps to HTTP 429. */
public class TooManyAttemptsException extends RuntimeException {
    public TooManyAttemptsException(String message) {
        super(message);
    }
}
