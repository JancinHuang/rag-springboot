package com.ragkb.config;

import java.util.Locale;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cross-encoder reranker settings (app.reranker.*).
 *
 * application.yml maps the RERANKER_PROVIDER / RERANKER_MODEL env vars into these properties
 * (empty values fall back to the defaults below). RERANKER_URL and RERANKER_API_KEY are read
 * directly by RerankerClientConfig.
 */
@ConfigurationProperties(prefix = "app.reranker")
public class RerankerProperties {

    public static final String PROVIDER_LOCAL = "local";
    public static final String PROVIDER_OPENAI = "openai";
    public static final String PROVIDER_DASHSCOPE = "dashscope";

    public static final String DEFAULT_LOCAL_MODEL = "qllama/bge-reranker-v2-m3";
    public static final String DEFAULT_DASHSCOPE_MODEL = "qwen3-rerank";

    /** local (tiebreak flat protocol) | openai (remote OpenAI-compatible flat protocol) | dashscope (qwen3-rerank). */
    private String provider = PROVIDER_LOCAL;

    /** Model sent in the request body; empty falls back to the provider default. */
    private String model = "";
    private int connectTimeoutMs = 3000;
    private int readTimeoutMs = 5000;

    public String getProvider() {
        return normalizeProvider(provider);
    }

    public void setProvider(String provider) {
        this.provider = normalizeProvider(provider);
    }

    /** Unknown providers are kept as-is (lowercased) so misconfiguration is reported clearly. */
    public static String normalizeProvider(String raw) {
        if (raw == null || raw.trim().isEmpty()) {
            return PROVIDER_LOCAL;
        }
        return raw.trim().toLowerCase(Locale.ROOT);
    }

    public boolean isLocal() {
        return PROVIDER_LOCAL.equals(getProvider());
    }

    public boolean isCloud() {
        return !isLocal();
    }

    /** Effective model sent to the reranker: configured model, else the provider default. */
    public String resolvedModel() {
        if (model != null && !model.isEmpty()) {
            return model;
        }
        String p = getProvider();
        if (PROVIDER_DASHSCOPE.equals(p)) {
            return DEFAULT_DASHSCOPE_MODEL;
        }
        if (PROVIDER_LOCAL.equals(p)) {
            return DEFAULT_LOCAL_MODEL;
        }
        // Remote OpenAI-compatible endpoints have no universal default model name.
        return "";
    }

    public String getModel() {
        return model == null ? "" : model;
    }

    public void setModel(String model) {
        this.model = model == null ? "" : model.trim();
    }

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getReadTimeoutMs() {
        return readTimeoutMs;
    }

    public void setReadTimeoutMs(int readTimeoutMs) {
        this.readTimeoutMs = readTimeoutMs;
    }

    /** Cloud API key: RERANKER_API_KEY when set, otherwise falls back to EMBEDDING_API_KEY. */
    public static String resolveApiKey(String rerankerApiKey, String embeddingApiKey) {
        String key = rerankerApiKey == null ? "" : rerankerApiKey.trim();
        if (!key.isEmpty()) {
            return key;
        }
        return embeddingApiKey == null ? "" : embeddingApiKey.trim();
    }
}
