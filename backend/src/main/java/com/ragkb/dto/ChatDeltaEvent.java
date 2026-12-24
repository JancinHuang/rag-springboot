package com.ragkb.dto;

/**
 * Payload of SSE "delta" event.
 */
public class ChatDeltaEvent {

    private String text;

    public ChatDeltaEvent(String text) {
        this.text = text;
    }

    public String getText() {
        return text;
    }

    public void setText(String text) {
        this.text = text;
    }
}
