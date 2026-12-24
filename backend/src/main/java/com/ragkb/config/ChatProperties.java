package com.ragkb.config;

import org.springframework.boot.context.properties.ConfigurationProperties;

/**
 * Chat SSE settings (app.chat.*); application properties, not env vars.
 */
@ConfigurationProperties(prefix = "app.chat")
public class ChatProperties {

    private long sseTimeoutMs = 120000;
    private int historyMessages = 6;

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
}
