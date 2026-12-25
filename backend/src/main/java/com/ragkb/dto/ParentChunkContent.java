package com.ragkb.dto;

/**
 * Parent chunk ordinal and full text looked up from PostgreSQL parent_chunk.
 */
public class ParentChunkContent {

    private int parentIndex;
    private String content;

    public ParentChunkContent(int parentIndex, String content) {
        this.parentIndex = parentIndex;
        this.content = content;
    }

    public int getParentIndex() {
        return parentIndex;
    }

    public void setParentIndex(int parentIndex) {
        this.parentIndex = parentIndex;
    }

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }
}
