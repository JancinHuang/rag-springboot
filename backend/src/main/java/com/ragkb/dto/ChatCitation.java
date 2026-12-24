package com.ragkb.dto;

/**
 * Citation entry in the SSE citations event (subset of RetrievalResult per api-contract).
 */
public class ChatCitation {

    private String parentId;
    private int chunkIndex;
    private String docId;
    private int rank;
    private double score;

    public ChatCitation() {
    }

    public ChatCitation(String parentId, int chunkIndex, String docId, int rank, double score) {
        this.parentId = parentId;
        this.chunkIndex = chunkIndex;
        this.docId = docId;
        this.rank = rank;
        this.score = score;
    }

    public String getParentId() {
        return parentId;
    }

    public void setParentId(String parentId) {
        this.parentId = parentId;
    }

    public int getChunkIndex() {
        return chunkIndex;
    }

    public void setChunkIndex(int chunkIndex) {
        this.chunkIndex = chunkIndex;
    }

    public String getDocId() {
        return docId;
    }

    public void setDocId(String docId) {
        this.docId = docId;
    }

    public int getRank() {
        return rank;
    }

    public void setRank(int rank) {
        this.rank = rank;
    }

    public double getScore() {
        return score;
    }

    public void setScore(double score) {
        this.score = score;
    }
}
