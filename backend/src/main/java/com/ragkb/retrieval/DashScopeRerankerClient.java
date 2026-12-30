package com.ragkb.retrieval;

import java.util.List;

import com.fasterxml.jackson.databind.JsonNode;
import com.fasterxml.jackson.databind.node.ArrayNode;
import com.fasterxml.jackson.databind.node.ObjectNode;
import com.ragkb.config.RerankerProperties;

/**
 * DashScope native qwen3-rerank protocol (restored from retrieval 3C):
 *
 *   POST RERANKER_URL {"model": "qwen3-rerank",
 *                      "input": {"query": "...", "documents": [...]},
 *                      "parameters": {"top_n": N, "return_documents": false}}
 *   -> {"output": {"results": [{"index", "relevance_score"}, ...]}}
 */
public class DashScopeRerankerClient extends AbstractRerankerClient {

    public DashScopeRerankerClient(RerankerProperties properties, String rerankerUrl,
                                   String model, String apiKey) {
        super(properties.getProvider(), properties, rerankerUrl, model, apiKey);
    }

    @Override
    protected boolean apiKeyRequired() {
        return true;
    }

    @Override
    protected boolean modelRequired() {
        return true;
    }

    @Override
    protected String buildRequestJson(String query, List<String> documents, int topN) {
        ObjectNode root = objectMapper.createObjectNode();
        root.put("model", model);
        ObjectNode input = root.putObject("input");
        input.put("query", query == null ? "" : query);
        ArrayNode docs = input.putArray("documents");
        for (String doc : documents) {
            docs.add(doc == null ? "" : doc);
        }
        ObjectNode parameters = root.putObject("parameters");
        parameters.put("top_n", topN);
        parameters.put("return_documents", false);
        return writeJson(root);
    }

    @Override
    protected List<RerankHit> parseResponse(String body) {
        try {
            JsonNode root = objectMapper.readTree(body);
            return parseHits(root.path("output").path("results"), body);
        } catch (RerankerException ex) {
            throw ex;
        } catch (Exception ex) {
            throw new RerankerException("Invalid reranker response: " + describe(ex), ex);
        }
    }
}
