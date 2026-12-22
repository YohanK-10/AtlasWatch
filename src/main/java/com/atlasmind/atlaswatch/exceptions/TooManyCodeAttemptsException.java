package com.atlasmind.atlaswatch.exceptions;

/** Thrown when an account has used all its guesses at an emailed code. */
public class TooManyCodeAttemptsException extends TooManyAttemptsException {
    public TooManyCodeAttemptsException(String message) {
        super(message);
    }
}
