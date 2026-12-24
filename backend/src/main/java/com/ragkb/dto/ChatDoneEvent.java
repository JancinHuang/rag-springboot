package com.ragkb.dto;

/**
 * Payload of SSE "done" event.
 */
public class ChatDoneEvent {

    private String sessionId;
    private String messageId;
    private RetrievalTelemetry telemetry;

    public ChatDoneEvent(String sessionId, String messageId, RetrievalTelemetry telemetry) {
        this.sessionId = sessionId;
        this.messageId = messageId;
        this.telemetry = telemetry;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public RetrievalTelemetry getTelemetry() {
        return telemetry;
    }

    public void setTelemetry(RetrievalTelemetry telemetry) {
        this.telemetry = telemetry;
    }
}
