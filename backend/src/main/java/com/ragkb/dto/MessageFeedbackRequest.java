package com.ragkb.dto;

/**
 * Request body for POST /api/v1/messages/{messageId}/feedback.
 */
public class MessageFeedbackRequest {

    /** "UP" or "DOWN". */
    private String rating;

    public String getRating() {
        return rating;
    }

    public void setRating(String rating) {
        this.rating = rating;
    }
}
