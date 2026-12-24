package com.ragkb.dto;

/**
 * Payload of SSE "error" event.
 */
public class ChatErrorEvent {

    private int code;
    private String message;

    public ChatErrorEvent(int code, String message) {
        this.code = code;
        this.message = message;
    }

    public int getCode() {
        return code;
    }

    public void setCode(int code) {
        this.code = code;
    }

    public String getMessage() {
        return message;
    }

    public void setMessage(String message) {
        this.message = message;
    }
}
