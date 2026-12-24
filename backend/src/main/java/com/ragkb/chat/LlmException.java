package com.ragkb.chat;

/**
 * LLM call failure surfaced as an SSE "error" event with a code and message.
 */
public class LlmException extends RuntimeException {

    private final int code;

    public LlmException(int code, String message) {
        super(message);
        this.code = code;
    }

    public LlmException(int code, String message, Throwable cause) {
        super(message, cause);
        this.code = code;
    }

    public int getCode() {
        return code;
    }
}
