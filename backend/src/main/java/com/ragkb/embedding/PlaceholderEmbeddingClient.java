package com.ragkb.embedding;

import java.nio.ByteBuffer;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Local-development placeholder provider (EMBEDDING_PROVIDER=placeholder).
 * Produces deterministic pseudo-random 1024-dim vectors derived from SHA-256(text).
 * Never use these vectors for evaluation: eval must reject or mark placeholder output unverified.
 */
public class PlaceholderEmbeddingClient implements EmbeddingClient {

    @Override
    public float[] embed(String text) {
        try {
            byte[] digest = MessageDigest.getInstance("SHA-256")
                    .digest((text == null ? "" : text).getBytes(java.nio.charset.StandardCharsets.UTF_8));
            long seed = ByteBuffer.wrap(digest, 0, 8).getLong();
            Random random = new Random(seed);
            float[] vector = new float[DIMENSION];
            for (int i = 0; i < DIMENSION; i++) {
                vector[i] = (random.nextFloat() * 2.0f) - 1.0f;
            }
            return vector;
        } catch (NoSuchAlgorithmException ex) {
            throw new IllegalStateException("SHA-256 not available", ex);
        }
    }

    @Override
    public List<float[]> embedBatch(List<String> texts) {
        List<float[]> vectors = new ArrayList<>(texts.size());
        for (String text : texts) {
            vectors.add(embed(text));
        }
        return vectors;
    }

    @Override
    public int dimension() {
        return DIMENSION;
    }

    @Override
    public String provider() {
        return "placeholder";
    }
}
