package com.ragkb.retrieval;

/**
 * Internal retrieval candidate keyed by (parentId, chunkIndex).
 * content is the parent chunk content returned to API callers; childContent is the matched
 * child chunk text used for BM25 matching and (later) Cross-encoder reranking.
 */
public class RetrievalCandidate {

    private String childId;
    private String parentId;
    private int chunkIndex;
    private String docId;
    private String content;
    private String childContent;
    private double score;
    private String source;

    public RetrievalCandidate() {
    }

    public RetrievalCandidate(String childId, String parentId, int chunkIndex, String docId,
                              String content, String childContent, double score, String source) {
        this.childId = childId;
        this.parentId = parentId;
        this.chunkIndex = chunkIndex;
        this.docId = docId;
        this.content = content;
        this.childContent = childContent;
        this.score = score;
        this.source = source;
    }

    public String getChildId() {
        return childId;
    }

    public void setChildId(String childId) {
        this.childId = childId;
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

    public String getContent() {
        return content;
    }

    public void setContent(String content) {
        this.content = content;
    }

    public String getChildContent() {
        return childContent;
    }

    public void setChildContent(String childContent) {
        this.childContent = childContent;
    }

    public double getScore() {
        return score;
    }

    public void setScore(double score) {
        this.score = score;
    }

    public String getSource() {
        return source;
    }

    public void setSource(String source) {
        this.source = source;
    }
}
