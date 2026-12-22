package com.atlasmind.atlaswatch.exceptions;

/** Thrown when an account has used all its guesses at an emailed code. Maps to HTTP 429. */
public class TooManyCodeAttemptsException extends RuntimeException {
    public TooManyCodeAttemptsException(String message) {
        super(message);
    }
}
