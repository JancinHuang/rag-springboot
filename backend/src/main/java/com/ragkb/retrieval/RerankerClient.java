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
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

import org.springframework.beans.factory.annotation.Value;
import org.springframework.stereotype.Component;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.ObjectMapper;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ragkb.config.RerankerProperties;

/**
 * Cross-encoder reranker client for an OpenAI-compatible rerank endpoint (RERANKER_URL).
 *
 * Request body is flat: {"model", "query", "documents": [...], "top_n"} and the response
 * carries a top-level "results" array of {"index", "relevance_score"}. The model name comes
 * from app.reranker.model; the service rejects names it cannot serve.
 *
 * Authentication optionally reuses EMBEDDING_API_KEY (Bearer) and is only sent when that
 * variable is non-empty, so local/no-auth rerankers work unchanged. No retries — failures
 * are surfaced as RerankerException so the caller can fall back to HYBRID_RRF.
 */
@Component
public class RerankerClient {

    private final RerankerProperties properties;
    private final String rerankerUrl;
    private final String apiKey;
    private final ObjectMapper objectMapper = new ObjectMapper();
    private final HttpClient httpClient;

    public RerankerClient(RerankerProperties properties,
                          @Value("${RERANKER_URL:}") String rerankerUrl,
                          @Value("${EMBEDDING_API_KEY:}") String apiKey) {
        this.properties = properties;
        this.rerankerUrl = rerankerUrl == null ? "" : rerankerUrl.trim();
        this.apiKey = apiKey == null ? "" : apiKey.trim();
        this.httpClient = HttpClient.newBuilder()
                .connectTimeout(Duration.ofMillis(properties.getConnectTimeoutMs()))
                .build();
    }

    public boolean isConfigured() {
        return !rerankerUrl.isEmpty();
    }

    /**
     * Calls the reranker with the given query and child chunk texts.
     * Returns hits sorted by relevance_score descending; index refers to the input documents list.
     */
    public List<RerankHit> rerank(String query, List<String> documents, int topN) {
        if (!isConfigured()) {
            throw new RerankerException("RERANKER_URL is not configured");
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

    private String buildRequestJson(String query, List<String> documents, int topN) {
        ObjectNode root = objectMapper.createObjectNode();
        String model = properties.getModel();
        if (model != null && !model.isEmpty()) {
            root.put("model", model);
        }
        root.put("query", query == null ? "" : query);
        ArrayNode docs = root.putArray("documents");
        for (String doc : documents) {
            docs.add(doc == null ? "" : doc);
        }
        root.put("top_n", topN);
        try {
            return objectMapper.writeValueAsString(root);
        } catch (IOException ex) {
            throw new RerankerException("Failed to serialize reranker request", ex);
        }
    }

    private List<RerankHit> parseResponse(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            JsonNode results = root.path("results");
            if (!results.isArray()) {
                throw new RerankerException("Reranker response missing results: "
                        + abbreviate(body));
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
        } catch (RerankerException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new RerankerException("Invalid reranker response: " + describe(ex), ex);
        }
    }

    private String describe(Throwable ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    private String abbreviate(String value) {
        if (value == null) {
            return "";
        }
        String trimmed = value.trim();
        return trimmed.length() <= 300 ? trimmed : trimmed.substring(0, 300) + "...";
    }

    public static class RerankHit {
        private final int index;
        private final double score;

        public RerankHit(int index, double score) {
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
