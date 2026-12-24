package com.ragkb.dto;

import com.ragkb.common.RetrievalMode;

/**
 * Request body for POST /api/v1/chat/stream.
 */
public class ChatStreamRequest {

    private String kbId;
    private String question;
    private RetrievalMode mode;
    private String sessionId;

    public String getKbId() {
        return kbId;
    }

    public void setKbId(String kbId) {
        this.kbId = kbId;
    }

    public String getQuestion() {
        return question;
    }

    public void setQuestion(String question) {
        this.question = question;
    }

    public RetrievalMode getMode() {
        return mode;
    }

    public void setMode(RetrievalMode mode) {
        this.mode = mode;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }
}
