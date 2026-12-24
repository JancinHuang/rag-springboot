package com.ragkb.embedding;

/**
 * Embedding call failure or dimension mismatch (expected 1024).
 */
public class EmbeddingException extends RuntimeException {

    public EmbeddingException(String message) {
        super(message);
    }

    public EmbeddingException(String message, Throwable cause) {
        super(message, cause);
    }
}
