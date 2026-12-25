package com.ragkb.dto;

/**
 * Request body for PUT /api/v1/conversations/{sessionId}.
 */
public class ConversationRenameRequest {

    private String title;

    public String getTitle() {
        return title;
    }

    public void setTitle(String title) {
        this.title = title;
    }
}
