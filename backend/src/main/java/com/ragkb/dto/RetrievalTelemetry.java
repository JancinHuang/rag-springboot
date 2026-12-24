package com.ragkb.dto;

import com.fasterxml.jackson.annotation.JsonProperty;

/**
 * Telemetry object; JSON fields are snake_case per docs/api-contract.md.
 */
public class RetrievalTelemetry {

    private long recallMs;
    private long rerankMs;
    private long ttftMs;
    private long totalMs;

    public RetrievalTelemetry() {
    }

    public RetrievalTelemetry(long recallMs, long rerankMs, long ttftMs, long totalMs) {
        this.recallMs = recallMs;
        this.rerankMs = rerankMs;
        this.ttftMs = ttftMs;
        this.totalMs = totalMs;
    }

    @JsonProperty("recall_ms")
    public long getRecallMs() {
        return recallMs;
    }

    @JsonProperty("recall_ms")
    public void setRecallMs(long recallMs) {
        this.recallMs = recallMs;
    }

    @JsonProperty("rerank_ms")
    public long getRerankMs() {
        return rerankMs;
    }

    @JsonProperty("rerank_ms")
    public void setRerankMs(long rerankMs) {
        this.rerankMs = rerankMs;
    }

    @JsonProperty("ttft_ms")
    public long getTtftMs() {
        return ttftMs;
    }

    @JsonProperty("ttft_ms")
    public void setTtftMs(long ttftMs) {
        this.ttftMs = ttftMs;
    }

    @JsonProperty("total_ms")
    public long getTotalMs() {
        return totalMs;
    }

    @JsonProperty("total_ms")
    public void setTotalMs(long totalMs) {
        this.totalMs = totalMs;
    }
}
