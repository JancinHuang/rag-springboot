package com.ragkb.retrieval;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import org.springframework.stereotype.Component;

import com.ragkb.config.RrfProperties;

/**
 * Reciprocal Rank Fusion over vector and BM25 result lists.
 * Fusion key is (parentId, chunkIndex); rank_i is 1-based within each list;
 * rrfScore = sum 1 / (k + rank_i). Candidates absent from a list contribute nothing.
 */
@Component
public class RrfFuser {

    private final RrfProperties properties;

    public RrfFuser(RrfProperties properties) {
        this.properties = properties;
    }

    public List<RetrievalCandidate> fuse(List<RetrievalCandidate> vectorResults,
                                         List<RetrievalCandidate> bm25Results,
                                         int topK) {
        int k = properties.getK();
        if (k < 0) {
            throw new IllegalStateException("app.rrf.k must be >= 0");
        }
        Map<FusionKey, FusedEntry> byKey = new LinkedHashMap<>();
        addList(byKey, vectorResults, k);
        addList(byKey, bm25Results, k);

        List<FusedEntry> entries = new ArrayList<>(byKey.values());
        entries.sort(Comparator
                .comparingDouble(FusedEntry::getScore).reversed()
                .thenComparing(entry -> entry.candidate.getParentId(),
                        Comparator.nullsLast(Comparator.naturalOrder()))
                .thenComparingInt(entry -> entry.candidate.getChunkIndex()));

        List<RetrievalCandidate> fused = new ArrayList<>(Math.min(topK, entries.size()));
        for (int i = 0; i < entries.size() && i < topK; i++) {
            RetrievalCandidate source = entries.get(i).candidate;
            fused.add(new RetrievalCandidate(
                    source.getChildId(),
                    source.getParentId(),
                    source.getChunkIndex(),
                    source.getDocId(),
                    source.getContent(),
                    source.getChildContent(),
                    entries.get(i).score,
                    "HYBRID"));
        }
        return fused;
    }

    private void addList(Map<FusionKey, FusedEntry> byKey, List<RetrievalCandidate> results, int k) {
        if (results == null) {
            return;
        }
        // rank counts only non-null candidates (1-based), so a null entry is skipped without
        // consuming a rank position or shifting the ranks of later candidates.
        int rank = 0;
        for (RetrievalCandidate candidate : results) {
            if (candidate == null) {
                continue;
            }
            rank++;
            double contribution = 1.0 / (k + rank);
            FusionKey key = new FusionKey(candidate.getParentId(), candidate.getChunkIndex());
            FusedEntry entry = byKey.get(key);
            if (entry == null) {
                byKey.put(key, new FusedEntry(candidate, contribution));
            } else {
                // Keep the first seen metadata; only accumulate the RRF score.
                entry.score += contribution;
            }
        }
    }

    private record FusionKey(String parentId, int chunkIndex) {
    }

    private static final class FusedEntry {
        private final RetrievalCandidate candidate;
        private double score;

        private FusedEntry(RetrievalCandidate candidate, double score) {
            this.candidate = candidate;
            this.score = score;
        }

        private double getScore() {
            return score;
        }
    }
}
