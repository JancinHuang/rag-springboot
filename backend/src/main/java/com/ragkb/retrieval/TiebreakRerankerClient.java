package com.ragkb.retrieval;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;

/**
 * Flat OpenAI-compatible rerank protocol used by the local tiebreak service and remote
 * OpenAI-compatible rerank endpoints:
 *
 *   POST RERANKER_URL {"model"?, "query", "documents": [...], "top_n"}
 *   -> {"results": [{"index", "relevance_score"}, ...]}
 */
public class TiebreakRerankerClient extends AbstractRerankerClient {

    private final boolean apiKeyRequired;

    public TiebreakRerankerClient(String provider, com.ragkb.config.RerankerProperties properties,
                                  String rerankerUrl, String model, String apiKey,
                                  boolean apiKeyRequired) {
        super(provider, properties, rerankerUrl, model, apiKey);
        this.apiKeyRequired = apiKeyRequired;
    }

    @Override
    protected boolean apiKeyRequired() {
        return apiKeyRequired;
    }

    @Override
    protected boolean modelRequired() {
        // Remote OpenAI-compatible endpoints require an explicit model; local tiebreak does not.
        return apiKeyRequired;
    }

    @Override
    protected String buildRequestJson(String query, List<String> documents, int topN) {
        ObjectNode root = objectMapper.createObjectNode();
        if (!model.isEmpty()) {
            root.put("model", model);
        }
        root.put("query", query == null ? "" : query);
        ArrayNode docs = root.putArray("documents");
        for (String doc : documents) {
            docs.add(doc == null ? "" : doc);
        }
        root.put("top_n", topN);
        return writeJson(root);
    }

    @Override
    protected List<RerankHit> parseResponse(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            return parseHits(root.path("results"), body);
        } catch (RerankerException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new RerankerException("Invalid reranker response: " + describe(ex), ex);
        }
    }
}
