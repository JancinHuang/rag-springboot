package com.ragkb.embedding;

import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.ragkb.config.EmbeddingProperties;

/**
 * OpenAI-compatible embedding client: POST {EMBEDDING_BASE_URL}/embeddings.
 * Requires EMBEDDING_BASE_URL, EMBEDDING_MODEL and EMBEDDING_API_KEY.
 */
public class OpenAiEmbeddingClient extends AbstractHttpEmbeddingClient {

    public OpenAiEmbeddingClient(String baseUrl, String model, String apiKey, EmbeddingProperties properties) {
        super("openai", baseUrl, model, apiKey, properties, true);
    }

    @Override
    protected String endpoint() {
        return baseUrl.replaceAll("/+$", "") + "/embeddings";
    }

    @Override
    protected List<float[]> parseResponse(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode data = root.path("data");
            if (!data.isArray()) {
                throw new EmbeddingException("Embedding response missing data array: provider=" + provider
                        + ", model=" + model);
            }
            List<float[]> ordered = new ArrayList<>();
            for (int i = 0; i < data.size(); i++) {
                ordered.add(null);
            }
            for (int i = 0; i < data.size(); i++) {
                JsonNode item = data.get(i);
                int index = item.has("index") ? item.get("index").asInt(i) : i;
                if (index < 0 || index >= ordered.size()) {
                    throw new EmbeddingException("Embedding response index out of range: provider=" + provider
                            + ", model=" + model + ", index=" + index);
                }
                List<float[]> single = parseEmbeddingArray(objectMapper.createArrayNode().add(item.path("embedding")));
                ordered.set(index, single.get(0));
            }
            return ordered;
        } catch (EmbeddingException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new EmbeddingException("Invalid embedding response: provider=" + provider
                    + ", model=" + model + ", " + ex.getMessage(), ex);
        }
    }
}
