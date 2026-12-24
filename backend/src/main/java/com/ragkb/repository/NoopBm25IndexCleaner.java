package com.ragkb.repository;

import org.springframework.stereotype.Component;

/**
 * Placeholder until the local Lucene BM25 index is introduced in the retrieval slice.
 */
@Component
public class NoopBm25IndexCleaner implements Bm25IndexCleaner {

    @Override
    public void removeByKbId(String kbId) {
        // No Lucene index exists yet; nothing to purge.
    }

    @Override
    public void removeByDocId(String docId) {
        // No Lucene index exists yet; nothing to purge.
    }
}
