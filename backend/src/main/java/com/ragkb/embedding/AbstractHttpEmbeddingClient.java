package com.ragkb.embedding;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ragkb.config.EmbeddingProperties;

/**
 * Shared HTTP embedding client behavior: timeouts, retry with exponential backoff on
 * IO/timeout/429/5xx, response parsing, and dimension validation (must equal 1024).
 */
abstract class AbstractHttpEmbeddingClient implements EmbeddingClient {

    protected final String provider;
    protected final String baseUrl;
    protected final String model;
    protected final String apiKey;
    protected final EmbeddingProperties properties;
    protected final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;

    AbstractHttpEmbeddingClient(String provider, String baseUrl, String model, String apiKey,
                                EmbeddingProperties properties, boolean apiKeyRequired) {
        this.provider = provider;
        this.baseUrl = baseUrl == null ? "" : baseUrl.trim();
        this.model = model == null ? "" : model.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.properties = properties;
        if (this.baseUrl.isEmpty()) {
            throw new IllegalArgumentException("Missing EMBEDDING_BASE_URL for EMBEDDING_PROVIDER=" + provider);
        }
        if (this.model.isEmpty()) {
            throw new IllegalArgumentException("Missing EMBEDDING_MODEL for EMBEDDING_PROVIDER=" + provider);
        }
        if (apiKeyRequired && this.apiKey.isEmpty()) {
            throw new IllegalArgumentException("Missing EMBEDDING_API_KEY for EMBEDDING_PROVIDER=" + provider);
        }
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .build();
    }

    @Override
    public int dimension() {
        return DIMENSION;
    }

    @Override
    public String provider() {
        return provider;
    }

    @Override
    public float[] embed(String text) {
        return embedBatch(List.of(text)).get(0);
    }

    @Override
    public List<float[]> embedBatch(List<String> texts) {
        if (texts == null || texts.isEmpty()) {
            return new ArrayList<>();
        }
        int maxAttempts = Math.max(1, properties.getMaxRetries() + 1);
        RuntimeException lastFailure = null;
        for (int attempt = 0; attempt < maxAttempts; attempt++) {
            try {
                HttpResponse<String> response = send(texts);
                int status = response.statusCode();
                if (status >= 200 && status < 300) {
                    List<float[]> vectors = parseResponse(response.body());
                    validateVectors(vectors, texts.size());
                    return vectors;
                }
                String message = "Embedding request failed: provider=" + provider + ", model=" + model
                        + ", status=" + status + ", body=" + abbreviate(response.body());
                if (isRetryableStatus(status) && attempt < maxAttempts - 1) {
                    lastFailure = new EmbeddingException(message);
                } else {
                    throw new EmbeddingException(message);
                }
            } catch (HttpTimeoutException ex) {
                lastFailure = new EmbeddingException(
                        "Embedding request timed out: provider=" + provider + ", model=" + model
                                + ", " + describe(ex), ex);
            } catch (IOException ex) {
                lastFailure = new EmbeddingException(
                        "Embedding request IO error: provider=" + provider + ", model=" + model
                                + ", " + describe(ex), ex);
            } catch (InterruptedException ex) {
                Thread.currentThread().interrupt();
                throw new EmbeddingException("Embedding request interrupted", ex);
            }
            if (attempt < maxAttempts - 1) {
                backoff(attempt);
            }
        }
        throw lastFailure == null
                ? new EmbeddingException("Embedding request failed: provider=" + provider + ", model=" + model)
                : lastFailure;
    }

    private HttpResponse<String> send(List<String> texts) throws IOException, InterruptedException {
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(endpoint()))
                .timeout(Duration.ofMillis(properties.getReadTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(buildRequestJson(texts), StandardCharsets.UTF_8));
        if (!apiKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        return httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
    }

    private String buildRequestJson(List<String> texts) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", model);
        ArrayNode input = root.putArray("input");
        for (String text : texts) {
            input.add(text == null ? "" : text);
        }
        try {
            return objectMapper.writeValueAsString(root);
        } catch (IOException ex) {
            throw new EmbeddingException("Failed to serialize embedding request", ex);
        }
    }

    private void backoff(int attempt) {
        long delay = properties.getRetryBackoffMs() * (1L << attempt);
        if (delay <= 0) {
            return;
        }
        try {
            Thread.sleep(delay);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new EmbeddingException("Embedding retry backoff interrupted", ex);
        }
    }

    private boolean isRetryableStatus(int status) {
        return status == 429 || status >= 500;
    }

    private void validateVectors(List<float[]> vectors, int expectedCount) {
        if (vectors == null || vectors.size() != expectedCount) {
            throw new EmbeddingException("Embedding response count mismatch: provider=" + provider
                    + ", model=" + model + ", expected=" + expectedCount
                    + ", actual=" + (vectors == null ? 0 : vectors.size()));
        }
        for (int i = 0; i < vectors.size(); i++) {
            float[] vector = vectors.get(i);
            int actualDim = vector == null ? 0 : vector.length;
            if (actualDim != DIMENSION) {
                throw new EmbeddingException("Embedding dimension mismatch: provider=" + provider
                        + ", model=" + model + ", expected=" + DIMENSION + ", actual=" + actualDim
                        + ", index=" + i);
            }
        }
    }

    protected abstract String endpoint();

    protected abstract List<float[]> parseResponse(String body);

    protected List<float[]> parseEmbeddingArray(JsonNode arrayNode) {
        List<float[]> vectors = new ArrayList<>(arrayNode.size());
        for (JsonNode item : arrayNode) {
            if (!item.isArray()) {
                throw new EmbeddingException("Invalid embedding item: provider=" + provider + ", model=" + model);
            }
            float[] vector = new float[item.size()];
            for (int i = 0; i < item.size(); i++) {
                vector[i] = (float) item.get(i).asDouble();
            }
            vectors.add(vector);
        }
        return vectors;
    }

    private String describe(Throwable ex) {
        String message = ex.getMessage();
        if (message == null || message.isBlank()) {
            return ex.getClass().getSimpleName();
        }
        return message;
    }

    private String abbreviate(String body) {
        if (body == null) {
            return "";
        }
        String trimmed = body.trim();
        return trimmed.length() <= 300 ? trimmed : trimmed.substring(0, 300) + "...";
    }
}
