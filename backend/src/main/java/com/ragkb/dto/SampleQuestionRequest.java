package com.ragkb.dto;

/**
 * Request body for creating/updating a sample question.
 * For updates, null fields keep the existing value.
 */
public class SampleQuestionRequest {

    private String kbId;
    private String question;
    private Integer sortOrder;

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

    public Integer getSortOrder() {
        return sortOrder;
    }

    public void setSortOrder(Integer sortOrder) {
        this.sortOrder = sortOrder;
    }
}
