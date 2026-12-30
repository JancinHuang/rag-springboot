package com.ragkb.service;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.TimeUnit;

import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Service;

import com.ragkb.common.NotFoundException;
import com.ragkb.common.RetrievalMode;
import com.ragkb.dto.RetrievalResponse;
import com.ragkb.dto.RetrievalResult;
import com.ragkb.dto.RetrievalSearchRequest;
import com.ragkb.dto.RetrievalTelemetry;
import com.ragkb.repository.KnowledgeBaseRepository;
import com.ragkb.repository.RetrievalLogRepository;
import com.ragkb.retrieval.Bm25Retriever;
import com.ragkb.retrieval.RerankerClient;
import com.ragkb.retrieval.RerankerClient.RerankHit;
import com.ragkb.retrieval.RerankerException;
import com.ragkb.retrieval.RetrievalCandidate;
import com.ragkb.retrieval.RrfFuser;
import com.ragkb.retrieval.VectorRetriever;

/**
 * Retrieval orchestration for POST /api/v1/retrieval/search.
 * Supports VECTOR, BM25, HYBRID_RRF and HYBRID_RRF_RERANK (with fallback to HYBRID_RRF).
 */
@Service
public class RetrievalService {

    private static final Logger log = LoggerFactory.getLogger(RetrievalService.class);

    public static final int DEFAULT_TOP_K = 20;
    public static final int MAX_TOP_K = 100;
    public static final int DEFAULT_RERANK_TOP_N = 5;
    public static final int MAX_RERANK_TOP_N = 20;
    public static final int MAX_QUERY_LENGTH = 2000;

    private final KnowledgeBaseRepository knowledgeBaseRepository;
    private final VectorRetriever vectorRetriever;
    private final Bm25Retriever bm25Retriever;
    private final RrfFuser rrfFuser;
    private final RerankerClient rerankerClient;
    private final RetrievalLogRepository retrievalLogRepository;

    public RetrievalService(KnowledgeBaseRepository knowledgeBaseRepository,
                            VectorRetriever vectorRetriever,
                            Bm25Retriever bm25Retriever,
                            RrfFuser rrfFuser,
                            RerankerClient rerankerClient,
                            RetrievalLogRepository retrievalLogRepository) {
        this.knowledgeBaseRepository = knowledgeBaseRepository;
        this.vectorRetriever = vectorRetriever;
        this.bm25Retriever = bm25Retriever;
        this.rrfFuser = rrfFuser;
        this.rerankerClient = rerankerClient;
        this.retrievalLogRepository = retrievalLogRepository;
    }

    public RetrievalResponse search(RetrievalSearchRequest request) {
        return executeSearch(request, true);
    }

    /**
     * Runs the same validation and retrieval but does NOT persist retrieval_log telemetry.
     * Used by chat streaming, which persists telemetry once with message_id and chat timings.
     */
    public RetrievalResponse searchRetrievalOnly(RetrievalSearchRequest request) {
        return executeSearch(request, false);
    }

    private RetrievalResponse executeSearch(RetrievalSearchRequest request, boolean persistTelemetry) {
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
        long recallMs;
        long rerankMs = 0L;
        switch (mode) {
            case VECTOR -> {
                candidates = vectorRetriever.search(kbId, query, topK);
                recallMs = elapsedMs(startNanos);
            }
            case BM25 -> {
                candidates = bm25Retriever.search(kbId, query, topK);
                recallMs = elapsedMs(startNanos);
            }
            case HYBRID_RRF -> {
                candidates = hybridRrf(kbId, query, topK);
                recallMs = elapsedMs(startNanos);
            }
            case HYBRID_RRF_RERANK -> {
                List<RetrievalCandidate> rrfCandidates = hybridRrf(kbId, query, topK);
                // recall_ms covers query embedding + VECTOR + BM25 + RRF fusion only.
                recallMs = elapsedMs(startNanos);
                RerankOutcome outcome = rerank(rrfCandidates, query, rerankTopN);
                candidates = outcome.candidates;
                rerankMs = outcome.rerankMs;
            }
            default -> throw new IllegalArgumentException("Unsupported retrieval mode: " + mode);
        }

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

        long totalMs = elapsedMs(startNanos);
        RetrievalResponse response = new RetrievalResponse();
        response.setMode(mode);
        response.setQuery(query);
        response.setResults(results);
        // ttft_ms is 0 for the retrieval endpoint (streaming chat reports it later).
        response.setTelemetry(new RetrievalTelemetry(recallMs, rerankMs, 0L, totalMs));

        // Best-effort telemetry persistence: a DB failure must not break the retrieval response.
        if (persistTelemetry) {
            try {
                retrievalLogRepository.save(kbId, null, mode, query, recallMs, rerankMs, 0L, totalMs, results);
            } catch (Exception ex) {
                log.error("Failed to persist retrieval telemetry for kbId={}, mode={}: {}",
                        kbId, mode, describe(ex));
            }
        }
        return response;
    }

    /**
     * Hybrid recall for HYBRID_RRF / HYBRID_RRF_RERANK: each route recalls at least the default
     * fusion cutoff (20) and the fused list is truncated to the requested topK.
     */
    private List<RetrievalCandidate> hybridRrf(String kbId, String query, int topK) {
        int routeTopK = Math.max(topK, DEFAULT_TOP_K);
        // Embed the query exactly once and reuse it for the vector route.
        float[] queryVector = vectorRetriever.embedQuery(query);
        List<RetrievalCandidate> vectorResults =
                vectorRetriever.search(kbId, queryVector, routeTopK);
        List<RetrievalCandidate> bm25Results =
                bm25Retriever.search(kbId, query, routeTopK);
        return rrfFuser.fuse(vectorResults, bm25Results, topK);
    }

    /**
     * Cross-encoder rerank of RRF candidates using child chunk text. Any timeout / error /
     * non-2xx / parse failure, or an unconfigured RERANKER_URL, falls back to the RRF candidates
     * (source HYBRID, RRF topK count); the response mode remains HYBRID_RRF_RERANK.
     */
    private RerankOutcome rerank(List<RetrievalCandidate> rrfCandidates, String query, int rerankTopN) {
        if (rrfCandidates.isEmpty()) {
            return new RerankOutcome(rrfCandidates, 0L);
        }
        if (!rerankerClient.isConfigured()) {
            log.warn("Reranker is not configured (provider={}); falling back to HYBRID_RRF", rerankerClient.provider());
            return new RerankOutcome(rrfCandidates, 0L);
        }
        long startNanos = System.nanoTime();
        try {
            List<String> documents = new ArrayList<>(rrfCandidates.size());
            for (RetrievalCandidate candidate : rrfCandidates) {
                documents.add(candidate.getChildContent() == null ? "" : candidate.getChildContent());
            }
            List<RerankHit> hits = rerankerClient.rerank(query, documents, rerankTopN);
            List<RetrievalCandidate> reranked = new ArrayList<>();
            Set<Integer> usedIndices = new HashSet<>();
            for (RerankHit hit : hits) {
                if (reranked.size() >= rerankTopN) {
                    break;
                }
                int index = hit.getIndex();
                if (index < 0 || index >= rrfCandidates.size() || !usedIndices.add(index)) {
                    log.warn("Skipping invalid or duplicate reranker index={} for {} candidate(s)",
                            index, rrfCandidates.size());
                    continue;
                }
                RetrievalCandidate source = rrfCandidates.get(index);
                reranked.add(new RetrievalCandidate(
                        source.getChildId(),
                        source.getParentId(),
                        source.getChunkIndex(),
                        source.getDocId(),
                        source.getContent(),
                        source.getChildContent(),
                        hit.getScore(),
                        "RERANK"));
            }
            if (reranked.isEmpty()) {
                throw new RerankerException("Reranker returned no valid candidate indices");
            }
            return new RerankOutcome(reranked, elapsedMs(startNanos));
        } catch (RuntimeException ex) {
            long elapsed = elapsedMs(startNanos);
            log.warn("Reranker failed, falling back to HYBRID_RRF results: {}", describe(ex));
            return new RerankOutcome(rrfCandidates, elapsed);
        }
    }

    private long elapsedMs(long startNanos) {
        return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - startNanos);
    }

    private String describe(Throwable ex) {
        String message = ex.getMessage();
        return message == null || message.isBlank() ? ex.getClass().getSimpleName() : message;
    }

    private static final class RerankOutcome {
        private final List<RetrievalCandidate> candidates;
        private final long rerankMs;

        private RerankOutcome(List<RetrievalCandidate> candidates, long rerankMs) {
            this.candidates = candidates;
            this.rerankMs = rerankMs;
        }
    }
}
