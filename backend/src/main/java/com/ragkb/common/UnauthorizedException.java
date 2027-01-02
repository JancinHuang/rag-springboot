package com.ragkb.common;

/**
 * 401 business error (e.g. bad login credentials). Mapped to the unified envelope by
 * GlobalExceptionHandler without a WWW-Authenticate header.
 */
public class UnauthorizedException extends RuntimeException {

    public UnauthorizedException(String message) {
        super(message);
    }
}
