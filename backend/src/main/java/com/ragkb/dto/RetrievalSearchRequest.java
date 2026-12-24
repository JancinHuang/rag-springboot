package com.ragkb.dto;

import com.ragkb.common.RetrievalMode;

/**
 * Request body for POST /api/v1/retrieval/search.
 */
public class RetrievalSearchRequest {

    private String kbId;
    private String query;
    private RetrievalMode mode;
    private Integer topK;
    private Integer rerankTopN;

    public String getKbId() {
        return kbId;
    }

    public void setKbId(String kbId) {
        this.kbId = kbId;
    }

    public String getQuery() {
        return query;
    }

    public void setQuery(String query) {
        this.query = query;
    }

    public RetrievalMode getMode() {
        return mode;
    }

    public void setMode(RetrievalMode mode) {
        this.mode = mode;
    }

    public Integer getTopK() {
        return topK;
    }

    public void setTopK(Integer topK) {
        this.topK = topK;
    }

    public Integer getRerankTopN() {
        return rerankTopN;
    }

    public void setRerankTopN(Integer rerankTopN) {
        this.rerankTopN = rerankTopN;
    }
}
