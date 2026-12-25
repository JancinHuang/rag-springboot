package com.ragkb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Chat SSE settings (app.chat.*); application properties, not env vars.
 */
@ConfigurationProperties(prefix = "app.chat")
public class ChatProperties {

    private long sseTimeoutMs = 120000;
    private int historyMessages = 6;
    /** Optional LLM query rewrite before retrieval; off by default. */
    private boolean queryRewriteEnabled = false;

    public long getSseTimeoutMs() {
        return sseTimeoutMs;
    }

    public void setSseTimeoutMs(long sseTimeoutMs) {
        this.sseTimeoutMs = sseTimeoutMs;
    }

    public int getHistoryMessages() {
        return historyMessages;
    }

    public void setHistoryMessages(int historyMessages) {
        this.historyMessages = historyMessages;
    }

    public boolean isQueryRewriteEnabled() {
        return queryRewriteEnabled;
    }

    public void setQueryRewriteEnabled(boolean queryRewriteEnabled) {
        this.queryRewriteEnabled = queryRewriteEnabled;
    }
}
