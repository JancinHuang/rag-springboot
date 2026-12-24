package com.ragkb.dto;

/**
 * Request body for PUT /api/v1/knowledge-bases/{kbId}. Null fields are left unchanged.
 */
public class KnowledgeBaseUpdateRequest {

    private String name;
    private String description;

    public String getName() {
        return name;
    }

    public void setName(String name) {
        this.name = name;
    }

    public String getDescription() {
        return description;
    }

    public void setDescription(String description) {
        this.description = description;
    }
}
