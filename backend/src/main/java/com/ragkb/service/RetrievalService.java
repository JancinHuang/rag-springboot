package com.ragkb.service;

import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.TimeUnit;

import org.springframework.stereotype.Service;

import com.ragkb.common.NotFoundException;
import com.ragkb.common.RetrievalMode;
import com.ragkb.dto.RetrievalResponse;
import com.ragkb.dto.RetrievalResult;
import com.ragkb.dto.RetrievalSearchRequest;
import com.ragkb.dto.RetrievalTelemetry;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.retrieval.Bm25Retriever;
import com.ragkb.retrieval.RetrievalCandidate;
import com.ragkb.retrieval.RrfFuser;
import com.ragkb.retrieval.VectorRetriever;

/**
 * Retrieval orchestration for POST /api/v1/retrieval/search.
 * Slice 3B supports VECTOR, BM25 and HYBRID_RRF; HYBRID_RRF_RERANK returns 400 until slice 3C.
 */
@Service
public class RetrievalService {

    public static final int DEFAULT_TOP_K = 20;
    public static final int MAX_TOP_K = 100;
    public static final int DEFAULT_RERANK_TOP_N = 5;
    public static final int MAX_RERANK_TOP_N = 20;
    public static final int MAX_QUERY_LENGTH = 2000;

    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final VectorRetriever vectorRetriever;
    private final Bm25Retriever bm25Retriever;
    private final RrfFuser rrfFuser;

    public RetrievalService(KnowledgeBaseRepository knowledgeBaseRepository,
                            VectorRetriever vectorRetriever,
                            Bm25Retriever bm25Retriever,
                            RrfFuser rrfFuser) {
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.vectorRetriever = vectorRetriever;
        this.bm25Retriever = bm25Retriever;
        this.rrfFuser = rrfFuser;
    }

    public RetrievalResponse search(RetrievalSearchRequest request) {
        long startNanos = System.nanoTime();
        if (request == null) {
            throw new IllegalArgumentException("Request body is required");
        }
        String kbId = request.getKbId() == null ? "" : request.getKbId().trim();
        if (kbId.isEmpty()) {
            throw new IllegalArgumentException("kbId is required");
        }
        String rawQuery = request.getQuery();
        if (rawQuery == null || rawQuery.trim().isEmpty()) {
            throw new IllegalArgumentException("query must not be blank");
        }
        String query = rawQuery.trim();
        if (query.length() > MAX_QUERY_LENGTH) {
            throw new IllegalArgumentException("query must be at most " + MAX_QUERY_LENGTH + " characters");
        }
        RetrievalMode mode = request.getMode();
        if (mode == null) {
            throw new IllegalArgumentException("mode is required");
        }
        int topK = request.getTopK() == null ? DEFAULT_TOP_K : request.getTopK();
        if (topK < 1 || topK > MAX_TOP_K) {
            throw new IllegalArgumentException("topK must be between 1 and " + MAX_TOP_K);
        }
        int rerankTopN = request.getRerankTopN() == null ? DEFAULT_RERANK_TOP_N : request.getRerankTopN();
        if (rerankTopN < 1 || rerankTopN > MAX_RERANK_TOP_N) {
            throw new IllegalArgumentException("rerankTopN must be between 1 and " + MAX_RERANK_TOP_N);
        }
        if (!knowledgeBaseRepository.existsById(kbId)) {
            throw new NotFoundException("Knowledge base not found: " + kbId);
        }

        List<RetrievalCandidate> candidates;
        switch (mode) {
            case VECTOR -> candidates = vectorRetriever.search(kbId, query, topK);
            case BM25 -> candidates = bm25Retriever.search(kbId, query, topK);
            case HYBRID_RRF -> {
                // Each route recalls at least the default fusion cutoff (20); the fused list is
                // then truncated to the requested topK.
                int routeTopK = Math.max(topK, DEFAULT_TOP_K);
                // Embed the query exactly once and reuse it for the vector route.
                float[] queryVector = vectorRetriever.embedQuery(query);
                List<RetrievalCandidate> vectorResults =
                        vectorRetriever.search(kbId, queryVector, routeTopK);
                List<RetrievalCandidate> bm25Results =
                        bm25Retriever.search(kbId, query, routeTopK);
                candidates = rrfFuser.fuse(vectorResults, bm25Results, topK);
            }
            case HYBRID_RRF_RERANK ->
                    throw new IllegalArgumentException("Mode not implemented in slice 3B: " + mode);
            default -> throw new IllegalArgumentException("Unsupported retrieval mode: " + mode);
        }
        // recall_ms covers query embedding + vector/BM25 recall + RRF fusion.
        long recallMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);

        List<RetrievalResult> results = new ArrayList<>(candidates.size());
        int rank = 1;
        for (RetrievalCandidate candidate : candidates) {
            RetrievalResult result = new RetrievalResult();
            result.setParentId(candidate.getParentId());
            result.setChunkIndex(candidate.getChunkIndex());
            result.setDocId(candidate.getDocId());
            result.setContent(candidate.getContent());
            result.setScore(candidate.getScore());
            result.setRank(rank++);
            result.setSource(candidate.getSource());
            results.add(result);
        }

        long totalMs = TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
        RetrievalResponse response = new RetrievalResponse();
        response.setMode(mode);
        response.setQuery(query);
        response.setResults(results);
        // Slice 3B: no rerank or persistence yet; ttft_ms is 0 for the retrieval endpoint.
        response.setTelemetry(new RetrievalTelemetry(recallMs, 0L, 0L, totalMs));
        return response;
    }
}
