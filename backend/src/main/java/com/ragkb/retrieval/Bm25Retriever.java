package com.ragkb.retrieval;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

import com.ragkb.repository.PgChunkRepository;
import com.ragkb.repository.lucene.LuceneBm25Index;
import com.ragkb.repository.lucene.LuceneBm25Index.Bm25Hit;

/**
 * BM25 retrieval over the local Lucene index, resolving docId and parent content from PostgreSQL
 * by child id (Lucene keeps only id/parentId/chunkIndex and indexed kbId).
 */
@Component
public class Bm25Retriever {

    private static final Logger log = LoggerFactory.getLogger(Bm25Retriever.class);

    private final LuceneBm25Index luceneBm25Index;
    private final PgChunkRepository pgChunkRepository;

    public Bm25Retriever(LuceneBm25Index luceneBm25Index, PgChunkRepository pgChunkRepository) {
        this.luceneBm25Index = luceneBm25Index;
        this.pgChunkRepository = pgChunkRepository;
    }

    public List<RetrievalCandidate> search(String kbId, String query, int topK) {
        List<Bm25Hit> hits = luceneBm25Index.search(kbId, query, topK);
        if (hits.isEmpty()) {
            return new ArrayList<>();
        }
        List<String> childIds = new ArrayList<>(hits.size());
        for (Bm25Hit hit : hits) {
            childIds.add(hit.getChildId());
        }
        Map<String, RetrievalCandidate> pgCandidates = pgChunkRepository.findCandidatesByChildIds(childIds);

        List<RetrievalCandidate> results = new ArrayList<>(hits.size());
        for (Bm25Hit hit : hits) {
            RetrievalCandidate pg = pgCandidates.get(hit.getChildId());
            if (pg == null) {
                log.warn("BM25 hit has no PostgreSQL row (stale index entry), skipped: childId={}, kbId={}",
                        hit.getChildId(), kbId);
                continue;
            }
            RetrievalCandidate candidate = new RetrievalCandidate(
                    pg.getChildId(), pg.getParentId(), pg.getChunkIndex(), pg.getDocId(),
                    pg.getContent(), pg.getChildContent(), hit.getScore(), "BM25");
            results.add(candidate);
        }
        return results;
    }
}
