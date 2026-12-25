package com.ragkb.dto;

import java.time.LocalDateTime;

/**
 * One retrieval_log row enriched with knowledge base name and (for chat logs) session id.
 */
public class RetrievalLogSummary {

    private Long id;
    private String kbId;
    private String kbName;
    private String messageId;
    private String sessionId;
    private String mode;
    private String queryText;
    private long recallMs;
    private long rerankMs;
    private long ttftMs;
    private long totalMs;
    private int resultCount;
    private LocalDateTime createdAt;

    public Long getId() {
        return id;
    }

    public void setId(Long id) {
        this.id = id;
    }

    public String getKbId() {
        return kbId;
    }

    public void setKbId(String kbId) {
        this.kbId = kbId;
    }

    public String getKbName() {
        return kbName;
    }

    public void setKbName(String kbName) {
        this.kbName = kbName;
    }

    public String getMessageId() {
        return messageId;
    }

    public void setMessageId(String messageId) {
        this.messageId = messageId;
    }

    public String getSessionId() {
        return sessionId;
    }

    public void setSessionId(String sessionId) {
        this.sessionId = sessionId;
    }

    public String getMode() {
        return mode;
    }

    public void setMode(String mode) {
        this.mode = mode;
    }

    public String getQueryText() {
        return queryText;
    }

    public void setQueryText(String queryText) {
        this.queryText = queryText;
    }

    public long getRecallMs() {
        return recallMs;
    }

    public void setRecallMs(long recallMs) {
        this.recallMs = recallMs;
    }

    public long getRerankMs() {
        return rerankMs;
    }

    public void setRerankMs(long rerankMs) {
        this.rerankMs = rerankMs;
    }

    public long getTtftMs() {
        return ttftMs;
    }

    public void setTtftMs(long ttftMs) {
        this.ttftMs = ttftMs;
    }

    public long getTotalMs() {
        return totalMs;
    }

    public void setTotalMs(long totalMs) {
        this.totalMs = totalMs;
    }

    public int getResultCount() {
        return resultCount;
    }

    public void setResultCount(int resultCount) {
        this.resultCount = resultCount;
    }

    public LocalDateTime getCreatedAt() {
        return createdAt;
    }

    public void setCreatedAt(LocalDateTime createdAt) {
        this.createdAt = createdAt;
    }
}
