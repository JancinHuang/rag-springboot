package com.ragkb.embedding;

import java.util.List;

/**
 * Embedding provider abstraction. Vectors must have exactly {@link #DIMENSION} dimensions
 * to match child_chunk.embedding vector(1024) in docs/db-schema.sql.
 */
public interface EmbeddingClient {

    int DIMENSION = 1024;

    float[] embed(String text);

    List<float[]> embedBatch(List<String> texts);

    int dimension();

    String provider();
}
