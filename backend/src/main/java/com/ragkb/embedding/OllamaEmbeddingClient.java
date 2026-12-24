package com.ragkb.embedding;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.ragkb.config.EmbeddingProperties;

/**
 * Ollama embedding client: POST {EMBEDDING_BASE_URL}/api/embed.
 * Requires EMBEDDING_BASE_URL and EMBEDDING_MODEL; EMBEDDING_API_KEY is optional.
 */
public class OllamaEmbeddingClient extends AbstractHttpEmbeddingClient {

    public OllamaEmbeddingClient(String baseUrl, String model, String apiKey, EmbeddingProperties properties) {
        super("ollama", baseUrl, model, apiKey, properties, false);
    }

    @Override
    protected String endpoint() {
        return baseUrl.replaceAll("/+$", "") + "/api/embed";
    }

    @Override
    protected List<float[]> parseResponse(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode embeddings = root.path("embeddings");
            if (!embeddings.isArray()) {
                throw new EmbeddingException("Embedding response missing embeddings array: provider=" + provider
                        + ", model=" + model);
            }
            return parseEmbeddingArray(embeddings);
        } catch (EmbeddingException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new EmbeddingException("Invalid embedding response: provider=" + provider
                    + ", model=" + model + ", " + ex.getMessage(), ex);
        }
    }
}
