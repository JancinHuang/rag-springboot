package com.ragkb.retrieval;

import java.io.IOException;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.net.http.HttpTimeoutException;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.ragkb.config.RerankerProperties;

/**
 * Shared HTTP behavior for reranker clients: timeouts, optional Bearer authentication,
 * non-2xx handling (surfaced as RerankerException, no retries) and hit sorting.
 */
abstract class AbstractRerankerClient implements RerankerClient {

    protected final RerankerProperties properties;
    protected final String provider;
    protected final String rerankerUrl;
    protected final String model;
    protected final String apiKey;
    protected final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;

    protected AbstractRerankerClient(String provider, RerankerProperties properties,
                                     String rerankerUrl, String model, String apiKey) {
        this.provider = provider;
        this.properties = properties;
        this.rerankerUrl = trim(rerankerUrl);
        this.model = trim(model);
        this.apiKey = trim(apiKey);
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .build();
    }

    @Override
    public String provider() {
        return provider;
    }

    @Override
    public String model() {
        return model;
    }

    @Override
    public boolean isApiKeyConfigured() {
        return !apiKey.isEmpty();
    }

    /** Cloud providers require an API key; local endpoints may run without one. */
    protected abstract boolean apiKeyRequired();

    /** DashScope needs a model name; the flat protocol omits an empty model field. */
    protected boolean modelRequired() {
        return false;
    }

    @Override
    public boolean isConfigured() {
        if (rerankerUrl.isEmpty()) {
            return false;
        }
        if (apiKeyRequired() && apiKey.isEmpty()) {
            return false;
        }
        return !modelRequired() || !model.isEmpty();
    }

    @Override
    public List<RerankHit> rerank(String query, List<String> documents, int topN) {
        if (!isConfigured()) {
            throw new RerankerException("Reranker is not configured: provider=" + provider
                    + ", urlConfigured=" + !rerankerUrl.isEmpty()
                    + ", model=" + (model.isEmpty() ? "<empty>" : model)
                    + ", apiKeyConfigured=" + isApiKeyConfigured());
        }
        if (documents == null || documents.isEmpty()) {
            return new ArrayList<>();
        }
        String body = buildRequestJson(query, documents, topN);
        HttpRequest.Builder builder = HttpRequest.newBuilder(URI.create(rerankerUrl))
                .timeout(Duration.ofMillis(properties.getReadTimeoutMs()))
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .POST(HttpRequest.BodyPublishers.ofString(body, StandardCharsets.UTF_8));
        if (!apiKey.isEmpty()) {
            builder.header("Authorization", "Bearer " + apiKey);
        }
        HttpResponse<String> response;
        try {
            response = httpClient.send(builder.build(), HttpResponse.BodyHandlers.ofString(StandardCharsets.UTF_8));
        } catch (HttpTimeoutException ex) {
            throw new RerankerException("Reranker request timed out: " + describe(ex), ex);
        } catch (IOException ex) {
            throw new RerankerException("Reranker request IO error: " + describe(ex), ex);
        } catch (InterruptedException ex) {
            Thread.currentThread().interrupt();
            throw new RerankerException("Reranker request interrupted", ex);
        }
        int status = response.statusCode();
        if (status < 200 || status >= 300) {
            throw new RerankerException("Reranker request failed: status=" + status
                    + ", body=" + abbreviate(response.body()));
        }
        return parseResponse(response.body());
    }

    protected abstract String buildRequestJson(String query, List<String> documents, int topN);

    protected abstract List<RerankHit> parseResponse(String body);

    /** Parses a results array of {"index", "relevance_score"} objects and sorts them descending. */
    protected List<RerankHit> parseHits(JsonNode results, String body) {
        if (!results.isArray()) {
            throw new RerankerException("Reranker response missing results: " + abbreviate(body));
        }
        List<RerankHit> hits = new ArrayList<>(results.size());
        for (JsonNode item : results) {
            if (!item.has("index") || !item.has("relevance_score")) {
                throw new RerankerException("Reranker result item missing index/relevance_score: "
                        + abbreviate(body));
            }
            hits.add(new RerankHit(item.get("index").asInt(), item.get("relevance_score").asDouble()));
        }
        hits.sort(Comparator.comparingDouble(RerankHit::getScore).reversed()
                .thenComparingInt(RerankHit::getIndex));
        return hits;
    }

    protected String writeJson(JsonNode root) {
        try {
            return objectMapper.writeValueAsString(root);
        } catch (IOException ex) {
            throw new RerankerException("Failed to serialize reranker request", ex);
        }
    }

    protected String describe(Throwable ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    protected String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= 300 ? trimmed : trimmed.substring(0, 300) + "...";
    }

    private static String trim(String value) {
        return value == null ? "" : value.trim();
    }
}
