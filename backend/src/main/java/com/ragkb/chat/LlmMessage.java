package com.ragkb.chat;

/**
 * One prior chat message injected into the LLM messages array as history.
 */
public class LlmMessage {

    private final String role;
    private final String content;

    public LlmMessage(String role, String content) {
        this.role = role;
        this.content = content;
    }

    public String getRole() {
        return role;
    }

    public String getContent() {
        return content;
    }
}
