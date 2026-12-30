package com.ragkb.retrieval;

import java.util.List;

/**
 * Cross-encoder reranker abstraction. Implementations are selected by RERANKER_PROVIDER
 * (see RerankerClientConfig); any failure surfaces as RerankerException so RetrievalService
 * can fall back to HYBRID_RRF.
 */
public interface RerankerClient {

    boolean isConfigured();

    /** Effective provider: local, openai or dashscope. */
    String provider();

    /** Effective model sent in the request body (never empty for local/dashscope). */
    String model();

    /** Whether an API key (RERANKER_API_KEY or fallback EMBEDDING_API_KEY) is present. */
    boolean isApiKeyConfigured();

    /**
     * Calls the reranker with the given query and child chunk texts.
     * Returns hits sorted by relevance_score descending; index refers to the input documents list.
     */
    List<RerankHit> rerank(String query, List<String> documents, int topN);

    final class RerankHit {
        private final int index;
        private final double score;

        RerankHit(int index, double score) {
            this.index = index;
            this.score = score;
        }

        public int getIndex() {
            return index;
        }

        public double getScore() {
            return score;
        }
    }
}
