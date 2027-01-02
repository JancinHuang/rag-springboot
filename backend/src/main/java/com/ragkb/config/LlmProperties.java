package com.ragkb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Chat LLM HTTP settings (app.llm.*); application properties, not env vars.
 */
@ConfigurationProperties(prefix = "app.llm")
public class LlmProperties {

    private int connectTimeoutMs = 5000;
    private int responseTimeoutMs = 30000;
    private int streamTimeoutMs = 120000;
    private int maxRetries = 2;
    private int retryBackoffMs = 500;
    private double temperature = 0.3;
    private boolean enableThinking = false;

    public int getConnectTimeoutMs() {
        return connectTimeoutMs;
    }

    public void setConnectTimeoutMs(int connectTimeoutMs) {
        this.connectTimeoutMs = connectTimeoutMs;
    }

    public int getResponseTimeoutMs() {
        return responseTimeoutMs;
    }

    public void setResponseTimeoutMs(int responseTimeoutMs) {
        this.responseTimeoutMs = responseTimeoutMs;
    }

    public int getStreamTimeoutMs() {
        return streamTimeoutMs;
    }

    public void setStreamTimeoutMs(int streamTimeoutMs) {
        this.streamTimeoutMs = streamTimeoutMs;
    }

    public int getMaxRetries() {
        return maxRetries;
    }

    public void setMaxRetries(int maxRetries) {
        this.maxRetries = Math.max(0, maxRetries);
    }

    public int getRetryBackoffMs() {
        return retryBackoffMs;
    }

    public void setRetryBackoffMs(int retryBackoffMs) {
        this.retryBackoffMs = Math.max(0, retryBackoffMs);
    }

    public double getTemperature() {
        return temperature;
    }

    public void setTemperature(double temperature) {
        this.temperature = temperature;
    }

    public boolean isEnableThinking() {
        return enableThinking;
    }

    public void setEnableThinking(boolean enableThinking) {
        this.enableThinking = enableThinking;
    }
}
