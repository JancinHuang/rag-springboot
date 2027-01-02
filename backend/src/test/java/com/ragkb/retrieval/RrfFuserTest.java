package com.ragkb.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.Arrays;
import java.util.List;

import org.junit.jupiter.api.Test;

import com.ragkb.config.RrfProperties;

class RrfFuserTest {

    private static RrfFuser fuser(int k) {
        RrfProperties properties = new RrfProperties();
        properties.setK(k);
        return new RrfFuser(properties);
    }

    private static RetrievalCandidate candidate(String childId, String parentId, int chunkIndex,
                                                String docId, String content, String childContent,
                                                double score, String source) {
        return new RetrievalCandidate(childId, parentId, chunkIndex, docId, content, childContent, score, source);
    }

    @Test
    void singleListUsesInverseRankScoresAndPreservesMetadata() {
        List<RetrievalCandidate> vector = List.of(
                candidate("c1", "p1", 0, "d1", "parent-1", "child-1", 0.9, "VECTOR"),
                candidate("c2", "p1", 1, "d1", "parent-2", "child-2", 0.8, "VECTOR"),
                candidate("c3", "p2", 0, "d2", "parent-3", "child-3", 0.7, "VECTOR"));

        List<RetrievalCandidate> fused = fuser(60).fuse(vector, null, 10);

        assertEquals(3, fused.size());
        assertEquals(1.0 / 61, fused.get(0).getScore(), 1e-12);
        assertEquals(1.0 / 62, fused.get(1).getScore(), 1e-12);
        assertEquals(1.0 / 63, fused.get(2).getScore(), 1e-12);
        for (RetrievalCandidate result : fused) {
            assertEquals("HYBRID", result.getSource());
        }
        RetrievalCandidate first = fused.get(0);
        assertEquals("c1", first.getChildId());
        assertEquals("p1", first.getParentId());
        assertEquals(0, first.getChunkIndex());
        assertEquals("d1", first.getDocId());
        assertEquals("parent-1", first.getContent());
        assertEquals("child-1", first.getChildContent());
    }

    @Test
    void candidateInBothListsSumsReciprocalRanks() {
        List<RetrievalCandidate> vector = List.of(
                candidate("v1", "p1", 0, "d1", "parent-v", "child-v", 0.9, "VECTOR"),
                candidate("v2", "p2", 0, "d2", "parent-2", "child-2", 0.8, "VECTOR"));
        List<RetrievalCandidate> bm25 = List.of(
                candidate("b1", "p9", 0, "d9", "parent-9", "child-9", 5.0, "BM25"),
                candidate("b2", "p1", 0, "d1", "parent-b", "child-b", 4.0, "BM25"));

        List<RetrievalCandidate> fused = fuser(60).fuse(vector, bm25, 10);

        assertEquals(3, fused.size());
        RetrievalCandidate p1 = fused.get(0);
        assertEquals("p1", p1.getParentId());
        assertEquals(0, p1.getChunkIndex());
        assertEquals(1.0 / 61 + 1.0 / 62, p1.getScore(), 1e-12);
        // Metadata comes from the first list that saw the key (vector list here).
        assertEquals("v1", p1.getChildId());
        assertEquals("parent-v", p1.getContent());
        assertEquals("child-v", p1.getChildContent());
        assertEquals("HYBRID", p1.getSource());

        // 1/61 > 1/62: the BM25-only rank-1 candidate comes before the vector-only rank-2 candidate.
        assertEquals("p9", fused.get(1).getParentId());
        assertEquals(1.0 / 61, fused.get(1).getScore(), 1e-12);
        assertEquals("p2", fused.get(2).getParentId());
        assertEquals(1.0 / 62, fused.get(2).getScore(), 1e-12);
    }

    @Test
    void fusionKeyIsParentIdAndChunkIndexNotChildId() {
        List<RetrievalCandidate> vector = List.of(
                candidate("child-a", "p1", 1, "d1", "content-a", "child-a", 1.0, "VECTOR"),
                candidate("child-c", "p1", 2, "d1", "content-c", "child-c", 1.0, "VECTOR"),
                candidate("child-a", "p2", 1, "d1", "content-d", "child-d", 1.0, "VECTOR"));
        List<RetrievalCandidate> bm25 = List.of(
                candidate("child-b", "p1", 1, "d2", "content-b", "child-b", 2.0, "BM25"));

        List<RetrievalCandidate> fused = fuser(60).fuse(vector, bm25, 10);

        assertEquals(3, fused.size());
        RetrievalCandidate merged = fused.stream()
                .filter(c -> "p1".equals(c.getParentId()) && c.getChunkIndex() == 1)
                .findFirst()
                .orElseThrow();
        assertEquals(1.0 / 61 + 1.0 / 61, merged.getScore(), 1e-12);
        assertEquals("child-a", merged.getChildId());
        assertEquals("d1", merged.getDocId());
        assertEquals("content-a", merged.getContent());

        assertTrue(fused.stream().anyMatch(c -> "p1".equals(c.getParentId()) && c.getChunkIndex() == 2));
        assertTrue(fused.stream().anyMatch(c -> "p2".equals(c.getParentId()) && c.getChunkIndex() == 1));
    }

    @Test
    void resultsSortedByScoreDescThenParentIdThenChunkIndex() {
        List<RetrievalCandidate> vector = List.of(
                candidate("v1", "a", 1, "d", "c", "c", 1.0, "VECTOR"),
                candidate("v2", "a", 0, "d", "c", "c", 1.0, "VECTOR"),
                candidate("v3", null, 0, "d", "c", "c", 1.0, "VECTOR"));
        List<RetrievalCandidate> bm25 = List.of(
                candidate("b1", "b", 0, "d", "c", "c", 1.0, "BM25"),
                candidate("b2", "a", 2, "d", "c", "c", 1.0, "BM25"),
                candidate("b3", "z", 0, "d", "c", "c", 1.0, "BM25"));

        List<RetrievalCandidate> fused = fuser(60).fuse(vector, bm25, 10);

        assertEquals(6, fused.size());
        // Score 1/61: ("a",1) before ("b",0) by parentId asc.
        assertEquals("a", fused.get(0).getParentId());
        assertEquals(1, fused.get(0).getChunkIndex());
        assertEquals(1.0 / 61, fused.get(0).getScore(), 1e-12);
        assertEquals("b", fused.get(1).getParentId());
        assertEquals(0, fused.get(1).getChunkIndex());
        assertEquals(1.0 / 61, fused.get(1).getScore(), 1e-12);
        // Score 1/62: same parentId "a", chunkIndex asc 0 before 2.
        assertEquals("a", fused.get(2).getParentId());
        assertEquals(0, fused.get(2).getChunkIndex());
        assertEquals("a", fused.get(3).getParentId());
        assertEquals(2, fused.get(3).getChunkIndex());
        // Score 1/63: "z" before null (null parentId sorts last).
        assertEquals("z", fused.get(4).getParentId());
        assertEquals(null, fused.get(5).getParentId());
        assertEquals(1.0 / 63, fused.get(5).getScore(), 1e-12);
    }

    @Test
    void topKTruncatesResult() {
        List<RetrievalCandidate> vector = List.of(
                candidate("c1", "p1", 0, "d", "c", "c", 1.0, "VECTOR"),
                candidate("c2", "p2", 0, "d", "c", "c", 1.0, "VECTOR"),
                candidate("c3", "p3", 0, "d", "c", "c", 1.0, "VECTOR"),
                candidate("c4", "p4", 0, "d", "c", "c", 1.0, "VECTOR"),
                candidate("c5", "p5", 0, "d", "c", "c", 1.0, "VECTOR"));

        List<RetrievalCandidate> top2 = fuser(60).fuse(vector, null, 2);
        assertEquals(2, top2.size());
        assertEquals("p1", top2.get(0).getParentId());
        assertEquals("p2", top2.get(1).getParentId());

        assertTrue(fuser(60).fuse(vector, null, 0).isEmpty());
        assertEquals(5, fuser(60).fuse(vector, null, 10).size());
    }

    @Test
    void customKAndZeroK() {
        List<RetrievalCandidate> vector = List.of(
                candidate("c1", "p1", 0, "d", "c", "c", 1.0, "VECTOR"),
                candidate("c2", "p2", 0, "d", "c", "c", 1.0, "VECTOR"));

        List<RetrievalCandidate> k10 = fuser(10).fuse(vector, null, 10);
        assertEquals(1.0 / 11, k10.get(0).getScore(), 1e-12);
        assertEquals(1.0 / 12, k10.get(1).getScore(), 1e-12);

        List<RetrievalCandidate> k0 = fuser(0).fuse(vector, null, 10);
        assertEquals(1.0, k0.get(0).getScore(), 1e-12);
        assertEquals(0.5, k0.get(1).getScore(), 1e-12);

        List<RetrievalCandidate> sameKeyBothLists = fuser(0).fuse(
                List.of(candidate("v1", "p1", 0, "d", "c", "c", 1.0, "VECTOR")),
                List.of(candidate("b1", "p1", 0, "d", "c", "c", 1.0, "BM25")),
                10);
        assertEquals(1, sameKeyBothLists.size());
        assertEquals(2.0, sameKeyBothLists.get(0).getScore(), 1e-12);
    }

    @Test
    void negativeKThrowsIllegalStateException() {
        RrfFuser fuser = fuser(-1);

        IllegalStateException ex = assertThrows(IllegalStateException.class,
                () -> fuser.fuse(List.of(), List.of(), 10));
        assertEquals("app.rrf.k must be >= 0", ex.getMessage());
    }

    @Test
    void nullAndEmptyListsAreHandled() {
        assertTrue(fuser(60).fuse(null, null, 10).isEmpty());
        assertTrue(fuser(60).fuse(List.of(), List.of(), 10).isEmpty());

        List<RetrievalCandidate> bm25 = List.of(candidate("b1", "p1", 0, "d", "c", "c", 1.0, "BM25"));
        List<RetrievalCandidate> fromBm25 = fuser(60).fuse(null, bm25, 10);
        assertEquals(1, fromBm25.size());
        assertEquals(1.0 / 61, fromBm25.get(0).getScore(), 1e-12);
        assertEquals("p1", fromBm25.get(0).getParentId());

        List<RetrievalCandidate> vector = List.of(candidate("v1", "p2", 0, "d", "c", "c", 1.0, "VECTOR"));
        List<RetrievalCandidate> fromVector = fuser(60).fuse(vector, null, 10);
        assertEquals(1, fromVector.size());
        assertEquals("p2", fromVector.get(0).getParentId());
    }

    @Test
    void nullCandidateElementsAreSkippedWithoutConsumingRank() {
        // Null entries are skipped and do not consume a rank position: p3 is the second valid
        // candidate, so its rank is 2 (score 1/(60+2)) and no rank number is skipped.
        List<RetrievalCandidate> vector = Arrays.asList(
                candidate("v1", "p1", 0, "d", "c", "c", 1.0, "VECTOR"),
                null,
                candidate("v3", "p3", 0, "d", "c", "c", 1.0, "VECTOR"));

        List<RetrievalCandidate> fused = fuser(60).fuse(vector, null, 10);

        assertEquals(2, fused.size());
        assertEquals("p1", fused.get(0).getParentId());
        assertEquals(1.0 / 61, fused.get(0).getScore(), 1e-12);
        assertEquals("p3", fused.get(1).getParentId());
        assertEquals(1.0 / 62, fused.get(1).getScore(), 1e-12);

        // A leading null likewise does not consume rank 1.
        List<RetrievalCandidate> leadingNull = Arrays.asList(
                null,
                candidate("v1", "p1", 0, "d", "c", "c", 1.0, "VECTOR"),
                null,
                candidate("v2", "p2", 0, "d", "c", "c", 1.0, "VECTOR"));
        List<RetrievalCandidate> fusedLeadingNull = fuser(60).fuse(leadingNull, null, 10);
        assertEquals(2, fusedLeadingNull.size());
        assertEquals(1.0 / 61, fusedLeadingNull.get(0).getScore(), 1e-12);
        assertEquals(1.0 / 62, fusedLeadingNull.get(1).getScore(), 1e-12);
    }
}
