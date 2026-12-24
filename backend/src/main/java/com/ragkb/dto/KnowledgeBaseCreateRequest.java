package com.ragkb.dto;

/**
 * Request body for POST /api/v1/knowledge-bases.
 */
public class KnowledgeBaseCreateRequest {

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
