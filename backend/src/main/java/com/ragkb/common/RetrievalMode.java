package com.ragkb.common;

/**
 * Retrieval configuration enum. Names are part of the API contract and must not be renamed.
 */
public enum RetrievalMode {
    VECTOR,
    BM25,
    HYBRID_RRF,
    HYBRID_RRF_RERANK
}
