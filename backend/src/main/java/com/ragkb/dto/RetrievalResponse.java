package com.ragkb.dto;

import java.util.List;

import com.ragkb.common.RetrievalMode;

/**
 * data payload of POST /api/v1/retrieval/search.
 */
public class RetrievalResponse {

    private RetrievalMode mode;
    private String query;
    private List<RetrievalResult> results;
    private RetrievalTelemetry telemetry;

    public RetrievalMode getMode() {
        return mode;
    }

    public void setMode(RetrievalMode mode) {
        this.mode = mode;
    }

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public List<RetrievalResult> getResults() {
        return results;
    }

    public void setResults(List<RetrievalResult> results) {
        this.results = results;
    }

    public RetrievalTelemetry getTelemetry() {
        return telemetry;
    }

    public void setTelemetry(RetrievalTelemetry telemetry) {
        this.telemetry = telemetry;
    }
}
