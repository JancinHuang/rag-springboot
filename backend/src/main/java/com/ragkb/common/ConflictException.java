package com.ragkb.common;

/**
 * Resource conflicts with an existing one (e.g. duplicate knowledge base name);
 * mapped to HTTP 409 by {@link GlobalExceptionHandler}.
 */
public class ConflictException extends RuntimeException {

    public ConflictException(String message) {
        super(message);
    }
}
