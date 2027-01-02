package com.ragkb.retrieval;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyInt;
import static org.mockito.ArgumentMatchers.anyList;
import static org.mockito.ArgumentMatchers.anyLong;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.ArgumentMatchers.isNull;
import static org.mockito.ArgumentMatchers.same;
import static org.mockito.Mockito.doThrow;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.times;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

import java.util.List;

import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;

import com.ragkb.common.NotFoundException;
import com.ragkb.common.RetrievalMode;
import com.ragkb.dto.RetrievalResponse;
import com.ragkb.dto.RetrievalResult;
import com.ragkb.dto.RetrievalSearchRequest;
import com.ragkb.dto.RetrievalTelemetry;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.RetrievalLogRepository;
import com.ragkb.service.RetrievalService;

@ExtendWith(MockitoExtension.class)
class RetrievalServiceTest {

    private static final String KB_ID = "kb1";
    private static final String QUERY = "esp32";

    @Mock
    private KnowledgeBaseRepository knowledgeBaseRepository;
    @Mock
    private VectorRetriever vectorRetriever;
    @Mock
    private Bm25Retriever bm25Retriever;
    @Mock
    private RrfFuser rrfFuser;
    @Mock
    private RerankerClient rerankerClient;
    @Mock
    private RetrievalLogRepository retrievalLogRepository;

    private RetrievalService retrievalService;

    @BeforeEach
    void setUp() {
        retrievalService = new RetrievalService(knowledgeBaseRepository, vectorRetriever, bm25Retriever,
                rrfFuser, rerankerClient, retrievalLogRepository);
    }

    private RetrievalSearchRequest request(RetrievalMode mode, String query, Integer topK, Integer rerankTopN) {
        RetrievalSearchRequest request = new RetrievalSearchRequest();
        request.setKbId(KB_ID);
        request.setQuery(query);
        request.setMode(mode);
        request.setTopK(topK);
        request.setRerankTopN(rerankTopN);
        return request;
    }

    private RetrievalCandidate candidate(String parentId, int chunkIndex, String docId, String content,
                                         String childContent, double score, String source) {
        return new RetrievalCandidate("child-" + parentId + "-" + chunkIndex, parentId, chunkIndex, docId,
                content, childContent, score, source);
    }

    private float[] stubHybridFlow(int routeTopK, List<RetrievalCandidate> rrfCandidates) {
        float[] vector = new float[1024];
        when(vectorRetriever.embedQuery(QUERY)).thenReturn(vector);
        when(vectorRetriever.search(eq(KB_ID), same(vector), eq(routeTopK))).thenReturn(List.of());
        when(bm25Retriever.search(KB_ID, QUERY, routeTopK)).thenReturn(List.of());
        when(rrfFuser.fuse(anyList(), anyList(), anyInt())).thenReturn(rrfCandidates);
        return vector;
    }

    @Test
    void rejectsNullRequest() {
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(null));
        assertEquals("Request body is required", ex.getMessage());
    }

    @Test
    void rejectsBlankKbIdAndBlankQuery() {
        RetrievalSearchRequest noKb = request(RetrievalMode.VECTOR, QUERY, null, null);
        noKb.setKbId("  ");
        IllegalArgumentException kbEx = assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(noKb));
        assertEquals("kbId is required", kbEx.getMessage());

        RetrievalSearchRequest blankQuery = request(RetrievalMode.VECTOR, "   ", null, null);
        IllegalArgumentException queryEx = assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(blankQuery));
        assertEquals("query must not be blank", queryEx.getMessage());
    }

    @Test
    void rejectsQueryLongerThan2000() {
        RetrievalSearchRequest tooLong = request(RetrievalMode.VECTOR, "a".repeat(2001), null, null);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(tooLong));
        assertEquals("query must be at most 2000 characters", ex.getMessage());

        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        when(vectorRetriever.search(KB_ID, "a".repeat(2000), 20)).thenReturn(List.of());
        assertNotNull(retrievalService.search(request(RetrievalMode.VECTOR, "a".repeat(2000), null, null)));
    }

    @Test
    void rejectsNullMode() {
        RetrievalSearchRequest request = request(null, QUERY, null, null);
        IllegalArgumentException ex = assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(request));
        assertEquals("mode is required", ex.getMessage());
    }

    @Test
    void validatesTopKAndRerankTopNBounds() {
        IllegalArgumentException topKLow = assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(request(RetrievalMode.VECTOR, QUERY, 0, null)));
        assertEquals("topK must be between 1 and 100", topKLow.getMessage());

        IllegalArgumentException topKHigh = assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(request(RetrievalMode.VECTOR, QUERY, 101, null)));
        assertEquals("topK must be between 1 and 100", topKHigh.getMessage());

        IllegalArgumentException rerankLow = assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, 20, 0)));
        assertEquals("rerankTopN must be between 1 and 20", rerankLow.getMessage());

        IllegalArgumentException rerankHigh = assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, 20, 21)));
        assertEquals("rerankTopN must be between 1 and 20", rerankHigh.getMessage());

        // rerankTopN is validated even for modes that do not use the reranker.
        assertThrows(IllegalArgumentException.class,
                () -> retrievalService.search(request(RetrievalMode.VECTOR, QUERY, 20, 21)));
        verifyNoInteractions(knowledgeBaseRepository, vectorRetriever, bm25Retriever, rrfFuser,
                rerankerClient, retrievalLogRepository);
    }

    @Test
    void appliesDefaultTopK20AndRerankTopN5() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        when(vectorRetriever.search(KB_ID, QUERY, 20)).thenReturn(List.of());

        RetrievalResponse vectorResponse = retrievalService.search(request(RetrievalMode.VECTOR, QUERY, null, null));

        assertTrue(vectorResponse.getResults().isEmpty());
        verify(vectorRetriever).search(KB_ID, QUERY, 20);

        float[] vector = new float[1024];
        when(vectorRetriever.embedQuery(QUERY)).thenReturn(vector);
        when(vectorRetriever.search(eq(KB_ID), same(vector), eq(20))).thenReturn(List.of());
        when(bm25Retriever.search(KB_ID, QUERY, 20)).thenReturn(List.of());
        RetrievalCandidate rrfCandidate = candidate("p1", 0, "d1", "parent", "child", 0.03, "HYBRID");
        when(rrfFuser.fuse(anyList(), anyList(), eq(1))).thenReturn(List.of(rrfCandidate));
        when(rerankerClient.isConfigured()).thenReturn(true);
        when(rerankerClient.rerank(QUERY, List.of("child"), 5))
                .thenReturn(List.of(new RerankerClient.RerankHit(0, 0.9)));

        RetrievalResponse rerankResponse = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, 1, null));

        assertEquals(1, rerankResponse.getResults().size());
        verify(rerankerClient).rerank(QUERY, List.of("child"), 5);
    }

    @Test
    void unknownKnowledgeBaseThrowsNotFound() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(false);

        NotFoundException ex = assertThrows(NotFoundException.class,
                () -> retrievalService.search(request(RetrievalMode.VECTOR, QUERY, null, null)));
        assertEquals("Knowledge base not found: kb1", ex.getMessage());
        verifyNoInteractions(vectorRetriever, bm25Retriever, rrfFuser, rerankerClient, retrievalLogRepository);
    }

    @Test
    void vectorModeCallsOnlyVectorRetrieverAndMapsResults() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        List<RetrievalCandidate> candidates = List.of(
                candidate("p1", 0, "d1", "parent-1", "child-1", 0.9, "VECTOR"),
                candidate("p2", 1, "d2", "parent-2", "child-2", 0.8, "VECTOR"));
        when(vectorRetriever.search(KB_ID, QUERY, 20)).thenReturn(candidates);

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.VECTOR, "  " + QUERY + "  ", null, null));

        assertEquals(RetrievalMode.VECTOR, response.getMode());
        assertEquals(QUERY, response.getQuery());
        assertEquals(2, response.getResults().size());
        RetrievalResult first = response.getResults().get(0);
        assertEquals("p1", first.getParentId());
        assertEquals(0, first.getChunkIndex());
        assertEquals("d1", first.getDocId());
        assertEquals("parent-1", first.getContent());
        assertEquals(0.9, first.getScore(), 1e-12);
        assertEquals(1, first.getRank());
        assertEquals("VECTOR", first.getSource());
        RetrievalResult second = response.getResults().get(1);
        assertEquals("p2", second.getParentId());
        assertEquals(1, second.getChunkIndex());
        assertEquals(2, second.getRank());
        assertEquals("VECTOR", second.getSource());

        RetrievalTelemetry telemetry = response.getTelemetry();
        assertTrue(telemetry.getRecallMs() >= 0);
        assertEquals(0L, telemetry.getRerankMs());
        assertEquals(0L, telemetry.getTtftMs());
        assertTrue(telemetry.getTotalMs() >= telemetry.getRecallMs());

        verifyNoInteractions(bm25Retriever, rrfFuser, rerankerClient);
    }

    @Test
    void bm25ModeCallsOnlyBm25RetrieverAndMapsResults() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        List<RetrievalCandidate> candidates = List.of(
                candidate("p1", 0, "d1", "parent-1", "child-1", 4.5, "BM25"));
        when(bm25Retriever.search(KB_ID, QUERY, 20)).thenReturn(candidates);

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.BM25, QUERY, null, null));

        assertEquals(RetrievalMode.BM25, response.getMode());
        assertEquals(1, response.getResults().size());
        RetrievalResult result = response.getResults().get(0);
        assertEquals("p1", result.getParentId());
        assertEquals(4.5, result.getScore(), 1e-12);
        assertEquals(1, result.getRank());
        assertEquals("BM25", result.getSource());
        assertEquals(0L, response.getTelemetry().getRerankMs());
        assertEquals(0L, response.getTelemetry().getTtftMs());
        verifyNoInteractions(vectorRetriever, rrfFuser, rerankerClient);
    }

    @Test
    void hybridRrfEmbedsQueryOnceAndRecallsAtLeast20PerRoute() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        float[] vector = new float[1024];
        List<RetrievalCandidate> vectorResults = List.of(
                candidate("v1", 0, "d1", "parent-v", "child-v", 0.9, "VECTOR"));
        List<RetrievalCandidate> bm25Results = List.of(
                candidate("b1", 0, "d2", "parent-b", "child-b", 3.0, "BM25"));
        List<RetrievalCandidate> fused = List.of(
                candidate("f1", 0, "d1", "parent-f", "child-f", 0.03, "HYBRID"));
        when(vectorRetriever.embedQuery(QUERY)).thenReturn(vector);
        when(vectorRetriever.search(eq(KB_ID), same(vector), eq(20))).thenReturn(vectorResults);
        when(bm25Retriever.search(KB_ID, QUERY, 20)).thenReturn(bm25Results);
        when(rrfFuser.fuse(vectorResults, bm25Results, 5)).thenReturn(fused);

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF, QUERY, 5, null));

        assertEquals(1, response.getResults().size());
        assertEquals("HYBRID", response.getResults().get(0).getSource());
        verify(vectorRetriever, times(1)).embedQuery(QUERY);
        verify(vectorRetriever).search(eq(KB_ID), same(vector), eq(20));
        verify(bm25Retriever).search(KB_ID, QUERY, 20);
        verify(rrfFuser).fuse(vectorResults, bm25Results, 5);
        // The string-based vector overload is not used by the hybrid route.
        verify(vectorRetriever, never()).search(eq(KB_ID), eq(QUERY), anyInt());
        verifyNoInteractions(rerankerClient);
    }

    @Test
    void hybridRrfUsesTopKWhenAbove20() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        float[] vector = new float[1024];
        when(vectorRetriever.embedQuery(QUERY)).thenReturn(vector);
        when(vectorRetriever.search(eq(KB_ID), same(vector), eq(50))).thenReturn(List.of());
        when(bm25Retriever.search(KB_ID, QUERY, 50)).thenReturn(List.of());
        when(rrfFuser.fuse(anyList(), anyList(), eq(50))).thenReturn(List.of());

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF, QUERY, 50, null));

        assertTrue(response.getResults().isEmpty());
        verify(vectorRetriever, times(1)).embedQuery(QUERY);
        verify(vectorRetriever).search(eq(KB_ID), same(vector), eq(50));
        verify(bm25Retriever).search(KB_ID, QUERY, 50);
        verify(rrfFuser).fuse(anyList(), anyList(), eq(50));
    }

    @Test
    void hybridRrfRerankSendsChildContentAndMapsRerankHits() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        List<RetrievalCandidate> rrfCandidates = List.of(
                candidate("p0", 0, "d0", "parent-0", "child-0", 0.03, "HYBRID"),
                candidate("p1", 1, "d1", "parent-1", null, 0.02, "HYBRID"),
                candidate("p2", 2, "d2", "parent-2", "child-2", 0.01, "HYBRID"));
        stubHybridFlow(20, rrfCandidates);
        when(rerankerClient.isConfigured()).thenReturn(true);
        when(rerankerClient.rerank(QUERY, List.of("child-0", "", "child-2"), 5))
                .thenReturn(List.of(new RerankerClient.RerankHit(2, 0.9),
                        new RerankerClient.RerankHit(0, 0.7)));

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, null, null));

        assertEquals(RetrievalMode.HYBRID_RRF_RERANK, response.getMode());
        assertEquals(2, response.getResults().size());
        RetrievalResult first = response.getResults().get(0);
        assertEquals("p2", first.getParentId());
        assertEquals(2, first.getChunkIndex());
        assertEquals("d2", first.getDocId());
        assertEquals("parent-2", first.getContent());
        assertEquals(0.9, first.getScore(), 1e-12);
        assertEquals(1, first.getRank());
        assertEquals("RERANK", first.getSource());
        RetrievalResult second = response.getResults().get(1);
        assertEquals("p0", second.getParentId());
        assertEquals("parent-0", second.getContent());
        assertEquals(0.7, second.getScore(), 1e-12);
        assertEquals(2, second.getRank());
        assertEquals("RERANK", second.getSource());

        RetrievalTelemetry telemetry = response.getTelemetry();
        assertEquals(0L, telemetry.getTtftMs());
        assertTrue(telemetry.getRecallMs() >= 0);
        assertTrue(telemetry.getRerankMs() >= 0);
        assertTrue(telemetry.getTotalMs() >= telemetry.getRecallMs() + telemetry.getRerankMs());
    }

    @Test
    void rerankSkipsInvalidAndDuplicateIndicesAndHonorsRerankTopN() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        List<RetrievalCandidate> rrfCandidates = List.of(
                candidate("p0", 0, "d0", "parent-0", "child-0", 0.03, "HYBRID"),
                candidate("p1", 1, "d1", "parent-1", "child-1", 0.02, "HYBRID"),
                candidate("p2", 2, "d2", "parent-2", "child-2", 0.01, "HYBRID"));
        stubHybridFlow(20, rrfCandidates);
        when(rerankerClient.isConfigured()).thenReturn(true);
        when(rerankerClient.rerank(QUERY, List.of("child-0", "child-1", "child-2"), 2))
                .thenReturn(List.of(
                        new RerankerClient.RerankHit(2, 0.9),
                        new RerankerClient.RerankHit(2, 0.8),   // duplicate index, ignored
                        new RerankerClient.RerankHit(99, 0.7),  // out of range, ignored
                        new RerankerClient.RerankHit(-1, 0.6),  // out of range, ignored
                        new RerankerClient.RerankHit(0, 0.5),
                        new RerankerClient.RerankHit(1, 0.4))); // would exceed rerankTopN

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, null, 2));

        assertEquals(2, response.getResults().size());
        assertEquals("p2", response.getResults().get(0).getParentId());
        assertEquals(0.9, response.getResults().get(0).getScore(), 1e-12);
        assertEquals("RERANK", response.getResults().get(0).getSource());
        assertEquals("p0", response.getResults().get(1).getParentId());
        assertEquals(0.5, response.getResults().get(1).getScore(), 1e-12);
        assertEquals("RERANK", response.getResults().get(1).getSource());
    }

    @Test
    void rerankReturnsNoValidIndicesFallsBackToRrf() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        List<RetrievalCandidate> rrfCandidates = List.of(
                candidate("p1", 0, "d1", "parent-1", "child-1", 0.03, "HYBRID"),
                candidate("p2", 1, "d2", "parent-2", "child-2", 0.02, "HYBRID"));
        stubHybridFlow(20, rrfCandidates);
        when(rerankerClient.isConfigured()).thenReturn(true);
        when(rerankerClient.rerank(QUERY, List.of("child-1", "child-2"), 5))
                .thenReturn(List.of(new RerankerClient.RerankHit(99, 0.5)), List.of());

        RetrievalResponse invalidIndex = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, null, null));
        RetrievalResponse emptyHits = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, null, null));

        for (RetrievalResponse response : List.of(invalidIndex, emptyHits)) {
            assertEquals(RetrievalMode.HYBRID_RRF_RERANK, response.getMode());
            assertEquals(2, response.getResults().size());
            assertEquals("p1", response.getResults().get(0).getParentId());
            assertEquals(0.03, response.getResults().get(0).getScore(), 1e-12);
            assertEquals("HYBRID", response.getResults().get(0).getSource());
            assertEquals(1, response.getResults().get(0).getRank());
            assertEquals("p2", response.getResults().get(1).getParentId());
            assertEquals("HYBRID", response.getResults().get(1).getSource());
            assertEquals(2, response.getResults().get(1).getRank());
            assertTrue(response.getTelemetry().getRerankMs() >= 0);
        }
    }

    @Test
    void rerankerNotConfiguredFallsBackWithoutCallingReranker() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        List<RetrievalCandidate> rrfCandidates = List.of(
                candidate("p1", 0, "d1", "parent-1", "child-1", 0.03, "HYBRID"),
                candidate("p2", 1, "d2", "parent-2", "child-2", 0.02, "HYBRID"));
        stubHybridFlow(20, rrfCandidates);
        when(rerankerClient.isConfigured()).thenReturn(false);

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, null, null));

        assertEquals(RetrievalMode.HYBRID_RRF_RERANK, response.getMode());
        assertEquals(2, response.getResults().size());
        assertEquals("HYBRID", response.getResults().get(0).getSource());
        assertEquals(0.03, response.getResults().get(0).getScore(), 1e-12);
        assertEquals("p1", response.getResults().get(0).getParentId());
        assertEquals(0L, response.getTelemetry().getRerankMs());
        verify(rerankerClient, never()).rerank(anyString(), anyList(), anyInt());
    }

    @Test
    void rerankerThrowsFallsBackToRrfAndRecordsElapsed() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        List<RetrievalCandidate> rrfCandidates = List.of(
                candidate("p1", 0, "d1", "parent-1", "child-1", 0.03, "HYBRID"),
                candidate("p2", 1, "d2", "parent-2", "child-2", 0.02, "HYBRID"),
                candidate("p3", 2, "d3", "parent-3", "child-3", 0.01, "HYBRID"));
        stubHybridFlow(20, rrfCandidates);
        when(rerankerClient.isConfigured()).thenReturn(true);
        when(rerankerClient.rerank(anyString(), anyList(), anyInt()))
                .thenThrow(new RerankerException("timeout"));

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, 10, 1));

        assertEquals(RetrievalMode.HYBRID_RRF_RERANK, response.getMode());
        // Fallback returns the full RRF candidate list (up to topK), not truncated to rerankTopN.
        assertEquals(3, response.getResults().size());
        assertEquals("p1", response.getResults().get(0).getParentId());
        assertEquals("HYBRID", response.getResults().get(0).getSource());
        assertEquals(0.03, response.getResults().get(0).getScore(), 1e-12);
        assertEquals("p3", response.getResults().get(2).getParentId());
        assertEquals(3, response.getResults().get(2).getRank());
        assertTrue(response.getTelemetry().getRerankMs() >= 0);
    }

    @Test
    void emptyRrfCandidatesSkipRerankerCall() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        stubHybridFlow(20, List.of());

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.HYBRID_RRF_RERANK, QUERY, null, null));

        assertEquals(RetrievalMode.HYBRID_RRF_RERANK, response.getMode());
        assertTrue(response.getResults().isEmpty());
        assertEquals(0L, response.getTelemetry().getRerankMs());
        verifyNoInteractions(rerankerClient);
    }

    @Test
    void searchPersistsRetrievalLogWithNullMessageId() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        List<RetrievalCandidate> candidates = List.of(
                candidate("p1", 0, "d1", "parent-1", "child-1", 0.9, "VECTOR"),
                candidate("p2", 1, "d2", "parent-2", "child-2", 0.8, "VECTOR"));
        when(vectorRetriever.search(KB_ID, QUERY, 20)).thenReturn(candidates);

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.VECTOR, "  " + QUERY + "  ", null, null));

        ArgumentCaptor<String> kbCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<RetrievalMode> modeCaptor = ArgumentCaptor.forClass(RetrievalMode.class);
        ArgumentCaptor<String> queryCaptor = ArgumentCaptor.forClass(String.class);
        ArgumentCaptor<Long> recallCaptor = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<Long> rerankCaptor = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<Long> ttftCaptor = ArgumentCaptor.forClass(Long.class);
        ArgumentCaptor<Long> totalCaptor = ArgumentCaptor.forClass(Long.class);
        @SuppressWarnings("unchecked")
        ArgumentCaptor<List<RetrievalResult>> resultsCaptor = ArgumentCaptor.forClass(List.class);
        verify(retrievalLogRepository).save(kbCaptor.capture(), isNull(), modeCaptor.capture(),
                queryCaptor.capture(), recallCaptor.capture(), rerankCaptor.capture(),
                ttftCaptor.capture(), totalCaptor.capture(), resultsCaptor.capture());

        assertEquals(KB_ID, kbCaptor.getValue());
        assertEquals(RetrievalMode.VECTOR, modeCaptor.getValue());
        assertEquals(QUERY, queryCaptor.getValue());
        RetrievalTelemetry telemetry = response.getTelemetry();
        assertEquals(telemetry.getRecallMs(), recallCaptor.getValue().longValue());
        assertEquals(0L, rerankCaptor.getValue().longValue());
        assertEquals(0L, ttftCaptor.getValue().longValue());
        assertEquals(telemetry.getTotalMs(), totalCaptor.getValue().longValue());

        List<RetrievalResult> logged = resultsCaptor.getValue();
        assertEquals(response.getResults().size(), logged.size());
        assertEquals("p1", logged.get(0).getParentId());
        assertEquals(0, logged.get(0).getChunkIndex());
        assertEquals("d1", logged.get(0).getDocId());
        assertEquals(1, logged.get(0).getRank());
        assertEquals(0.9, logged.get(0).getScore(), 1e-12);
    }

    @Test
    void searchRetrievalOnlyDoesNotPersistRetrievalLog() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        when(vectorRetriever.search(KB_ID, QUERY, 20)).thenReturn(List.of(
                candidate("p1", 0, "d1", "parent-1", "child-1", 0.9, "VECTOR")));

        RetrievalResponse response = retrievalService.searchRetrievalOnly(
                request(RetrievalMode.VECTOR, QUERY, null, null));

        assertEquals(1, response.getResults().size());
        verifyNoInteractions(retrievalLogRepository);
    }

    @Test
    void retrievalLogSaveFailureDoesNotBreakResponse() {
        when(knowledgeBaseRepository.existsById(KB_ID)).thenReturn(true);
        when(vectorRetriever.search(KB_ID, QUERY, 20)).thenReturn(List.of(
                candidate("p1", 0, "d1", "parent-1", "child-1", 0.9, "VECTOR")));
        doThrow(new RuntimeException("db down")).when(retrievalLogRepository)
                .save(any(), any(), any(), any(), anyLong(), anyLong(), anyLong(), anyLong(), anyList());

        RetrievalResponse response = retrievalService.search(
                request(RetrievalMode.VECTOR, QUERY, null, null));

        assertEquals(RetrievalMode.VECTOR, response.getMode());
        assertEquals(1, response.getResults().size());
        assertEquals("p1", response.getResults().get(0).getParentId());
        assertNotNull(response.getTelemetry());
        assertEquals(0L, response.getTelemetry().getTtftMs());
        verify(retrievalLogRepository).save(any(), any(), any(), any(), anyLong(), anyLong(),
                anyLong(), anyLong(), anyList());
    }
}
