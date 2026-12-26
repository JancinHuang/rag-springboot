package com.ragkb.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * Payload of SSE "done" event.
 */
public class ChatDoneEvent {

    private String sessionId;
    private String messageId;
    private RetrievalTelemetry telemetry;
    /** LLM-suggested follow-up questions (2-3 items, empty when unavailable). */
    private List<String> suggestedQuestions;
    /** DocIds whose content the final answer actually used (empty when none). */
    private List<String> usedDocIds;

    public ChatDoneEvent(String sessionId, String messageId, RetrievalTelemetry telemetry,
                         List<String> suggestedQuestions, List<String> usedDocIds) {
        this.sessionId = sessionId;
        this.messageId = messageId;
        this.telemetry = telemetry;
        this.suggestedQuestions = suggestedQuestions == null
                ? new ArrayList<>()
                : new ArrayList<>(suggestedQuestions);
        this.usedDocIds = usedDocIds == null
                ? new ArrayList<>()
                : new ArrayList<>(usedDocIds);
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

    public List<String> getSuggestedQuestions() {
        return suggestedQuestions;
    }

    public void setSuggestedQuestions(List<String> suggestedQuestions) {
        this.suggestedQuestions = suggestedQuestions == null
                ? new ArrayList<>()
                : new ArrayList<>(suggestedQuestions);
    }

    public List<String> getUsedDocIds() {
        return usedDocIds;
    }

    public void setUsedDocIds(List<String> usedDocIds) {
        this.usedDocIds = usedDocIds == null
                ? new ArrayList<>()
                : new ArrayList<>(usedDocIds);
    }
}
