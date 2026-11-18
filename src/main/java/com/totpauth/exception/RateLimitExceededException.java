package com.totpauth.exception;

public class RateLimitExceededException extends RuntimeException {
    public RateLimitExceededException(long retryAfterSeconds) {
        super("Too many verification attempts. Retry after " + retryAfterSeconds + " seconds.");
    }
}
