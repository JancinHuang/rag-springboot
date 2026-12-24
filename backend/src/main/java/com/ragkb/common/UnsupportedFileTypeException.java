package com.ragkb.common;

/**
 * Uploaded file type is not supported; mapped to HTTP 415 by {@link GlobalExceptionHandler}.
 */
public class UnsupportedFileTypeException extends RuntimeException {

    public UnsupportedFileTypeException(String message) {
        super(message);
    }
}
