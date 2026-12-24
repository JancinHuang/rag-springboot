package com.ragkb.dto;

import java.util.List;

/**
 * Payload of SSE "citations" event.
 */
public class ChatCitationsEvent {

    private String sessionId;
    private String messageId;
    private List<ChatCitation> citations;

    public ChatCitationsEvent(String sessionId, String messageId, List<ChatCitation> citations) {
        this.sessionId = sessionId;
        this.messageId = messageId;
        this.citations = citations;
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

    public List<ChatCitation> getCitations() {
        return citations;
    }

    public void setCitations(List<ChatCitation> citations) {
        this.citations = citations;
    }
}
