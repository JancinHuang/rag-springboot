package com.ragkb.retrieval;

import java.util.List;

import org.springframework.stereotype.Component;

import com.ragkb.embedding.EmbeddingClient;
import com.ragkb.repository.PgChunkRepository;

/**
 * VECTOR retrieval: embed the query, then pgvector cosine similarity over child chunks in one KB.
 */
@Component
public class VectorRetriever {

    private final EmbeddingClient embeddingClient;
    private final PgChunkRepository pgChunkRepository;

    public VectorRetriever(EmbeddingClient embeddingClient, PgChunkRepository pgChunkRepository) {
        this.embeddingClient = embeddingClient;
        this.pgChunkRepository = pgChunkRepository;
    }

    public List<RetrievalCandidate> search(String kbId, String query, int topK) {
        return search(kbId, embedQuery(query), topK);
    }

    /**
     * Computes and validates the query embedding once, so hybrid retrieval can reuse it.
     */
    public float[] embedQuery(String query) {
        float[] queryVector = embeddingClient.embed(query);
        if (queryVector == null || queryVector.length != EmbeddingClient.DIMENSION) {
            throw new IllegalStateException("Query embedding dimension mismatch: expected="
                    + EmbeddingClient.DIMENSION + ", actual="
                    + (queryVector == null ? 0 : queryVector.length));
        }
        return queryVector;
    }

    public List<RetrievalCandidate> search(String kbId, float[] queryVector, int topK) {
        return pgChunkRepository.searchByVector(kbId, queryVector, topK);
    }
}
