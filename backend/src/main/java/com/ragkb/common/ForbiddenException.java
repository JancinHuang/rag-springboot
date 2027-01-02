package com.ragkb.common;

/**
 * 403 business error (e.g. a disabled account trying to log in). Mapped to the unified
 * envelope by GlobalExceptionHandler.
 */
public class ForbiddenException extends RuntimeException {

    public ForbiddenException(String message) {
        super(message);
    }
}
