package com.ragkb.retrieval;

/**
 * Reranker call failure (timeout, IO error, non-2xx, or invalid response).
 * The retrieval service catches this and falls back to HYBRID_RRF results.
 */
public class RerankerException extends RuntimeException {

    public RerankerException(String message) {
        super(message);
    }

    public RerankerException(String message, Throwable cause) {
        super(message, cause);
    }
}
