package com.ragkb.dto;

import java.time.LocalDateTime;
import java.util.ArrayList;
import java.util.List;

/**
 * Chat message with citations per docs/api-contract.md.
 */
public class MessageResponse {

    private String id;
    private String sessionId;
    private String role;
    private String content;
    private String mode;
    /** "UP", "DOWN" or null (answer feedback stored on chat_message.feedback). */
    private String feedback;
    /** Follow-up questions stored for an assistant message (empty when none). */
    private List<String> suggestedQuestions = new ArrayList<>();
    private LocalDateTime createdAt;
    private List<ChatCitation> citations = new ArrayList<>();

    public String getId() {
        return id;
    }

    public void setId(String id) {
        this.id = id;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getRole() {
        return role;
    }

    public void setRole(String role) {
        this.role = role;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getFeedback() {
        return feedback;
    }

    public void setFeedback(String feedback) {
        this.feedback = feedback;
    }

    public List<String> getSuggestedQuestions() {
        return suggestedQuestions;
    }

    public void setSuggestedQuestions(List<String> suggestedQuestions) {
        this.suggestedQuestions = suggestedQuestions == null ? new ArrayList<>() : suggestedQuestions;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }

    public List<ChatCitation> getCitations() {
        return citations;
    }

    public void setCitations(List<ChatCitation> citations) {
        this.citations = citations;
    }
}
