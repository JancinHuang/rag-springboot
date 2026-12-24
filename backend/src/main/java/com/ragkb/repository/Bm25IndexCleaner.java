package com.ragkb.repository;

/**
 * Removes BM25 index entries for a knowledge base (step 2 of architecture.md §3).
 * Implemented against the local Lucene index once the retrieval slice is added.
 */
public interface Bm25IndexCleaner {

    void removeByKbId(String kbId);

    void removeByDocId(String docId);
}
