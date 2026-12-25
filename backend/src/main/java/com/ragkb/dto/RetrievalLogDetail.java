package com.ragkb.dto;

import java.util.ArrayList;
import java.util.List;

/**
 * Retrieval log detail: the log summary plus its ranked result items.
 */
public class RetrievalLogDetail extends RetrievalLogSummary {

    private List<RetrievalLogItemResponse> items = new ArrayList<>();

    public List<RetrievalLogItemResponse> getItems() {
        return items;
    }

    public void setItems(List<RetrievalLogItemResponse> items) {
        this.items = items == null ? new ArrayList<>() : items;
    }
}
