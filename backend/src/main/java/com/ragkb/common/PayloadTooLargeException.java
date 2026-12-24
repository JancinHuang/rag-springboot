package com.ragkb.common;

/**
 * Upload exceeds the allowed size; mapped to HTTP 413 by {@link GlobalExceptionHandler}.
 */
public class PayloadTooLargeException extends RuntimeException {

    public PayloadTooLargeException(String message) {
        super(message);
    }
}
