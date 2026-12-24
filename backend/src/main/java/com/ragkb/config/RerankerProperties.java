package com.ragkb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Cross-encoder reranker tuning (app.reranker.*); application properties, not env vars.
 */
@ConfigurationProperties(prefix = "app.reranker")
public class RerankerProperties {

    private String model = "";
    private int connectTimeoutMs = 3000;
    private int readTimeoutMs = 5000;

    public String getModel() {
        return model;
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
}
