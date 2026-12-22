package com.atlasmind.atlaswatch.exceptions;

/** Thrown when something AtlasWatch depends on, such as TMDB or the mail server, is not working. Maps to HTTP 503. */
public class ServiceUnavailableException extends RuntimeException {
    public ServiceUnavailableException(String message) {
        super(message);
    }
}
