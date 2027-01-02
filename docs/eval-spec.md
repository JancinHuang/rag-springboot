# Evaluation Spec (v0.1)

Authoritative source for the retrieval experiments in `eval/` and the numbers reported
in the thesis. Derived from the proposals in `docs/`.

## Retrieval configurations (fixed enum values)

| Group | Mode (`mode` in API) | Description |
|---|---|---|
| A | `VECTOR` | Dense vector recall only |
| B | `BM25` | BM25 keyword recall only |
| C | `HYBRID_RRF` | Vector + BM25 recall, fused with Reciprocal Rank Fusion |
| D | `HYBRID_RRF_RERANK` | Same as C, then Cross-encoder reranking of the fused candidates |

The enum strings must be used verbatim in code, API payloads, and result files.

## Pipeline defaults (record any change in the run config)

- Candidate cutoff after RRF / each retriever: **20** (`topK = 20`, per proposals)
- Final passages kept for answer generation after reranking: **3–5** (`rerankTopN = 5` default)
- RRF constant `k`: record the value used (default **60**)
- Child chunk size / overlap and parent chunk size: record exact values per run
- Embedding model (`EMBEDDING_MODEL`), reranker provider/endpoint/model (`RERANKER_PROVIDER`,
  `RERANKER_URL`, `RERANKER_MODEL`; empty model uses the provider default), LLM (`LLM_BASE_URL`)

## Dataset

- Location: `eval/datasets/` (JSONL, one query per line).
- Each record: `{ "id", "question", "groundTruth": [{ "docId", "parentId", "chunkIndex" }], "answer"? , "notes"? }`
- Ground truth is relevance at the child-chunk level identified by `parent_id` + `chunk_index`
  (the same identifiers returned as citations). A hit requires the returned `parentId` and
  `chunkIndex` to both match a ground-truth entry.
- Ground-truth labels are **read-only** unless the user explicitly approves a change. Never
  edit `eval/datasets/` to make a metric look better; add a new dataset version instead.

## Metrics

For each query and each mode, call `POST /api/v1/retrieval/search` with the mode and compute:

- **Authentication**: `/api/v1/retrieval/search` requires an ADMIN bearer token. The runner reads
  `ADMIN_USERNAME` / `ADMIN_PASSWORD` from `.env`, calls `POST /api/v1/auth/login` before creating
  the run directory, and sends `Authorization: Bearer <token>` on every search call. Login failure
  or a missing admin password exits with code 2. `GET /api/v1/health` remains public. Tokens and
  passwords are never written to `config.json`, `results.jsonl` or stdout; `config.json` records
  only `auth: { "mode": "bearer", "user": "<admin username>" }`.

- **Hit Rate@K**: fraction of queries where at least one ground-truth chunk appears in the top K results.
  Primary K values: 5 and 20 (report both; K = 5 reflects what reaches the LLM).
- **MRR**: mean over queries of `1 / rank` of the first relevant result (rank starts at 1); `0` if none in top K.
- **Latency**: average `recall_ms`, `rerank_ms`, `total_ms` per query from API `telemetry`
  (and `ttft_ms` for streaming chat runs, reported separately).
- **Rerank degradation**: when the reranker is not configured or fails, `HYBRID_RRF_RERANK` falls
  back to the un-reranked RRF candidates (up to `topK` rows, `source="HYBRID"`, not truncated to
  `rerankTopN`); `rerank_ms` records the failed attempt (0 when unconfigured). The runner marks the
  mode `verified=false` (and `rerankDegraded=true`) whenever any evaluated query returns no
  `source="RERANK"` row, so a degraded run must not be reported as a reranking result.

Report per mode: number of queries, Hit Rate@5, Hit Rate@20, MRR, mean/median latency, and the
exact config (seed, chunk sizes, RRF k, topK, rerankTopN, model names, dataset file hash).

## Reproducibility rules

- All experiment outputs live under `eval/results/<run-id>/` (this path is the single standard;
  do not write results elsewhere).
- Each run directory must contain `eval/results/<run-id>/config.json` recording at least:
  `embeddingProvider`, `embeddingModel`, `embeddingDim`, `rrfK`, `topK`, `rerankTopN`, `seed`
  (plus chunk sizes, reranker `provider`/model/URL, dataset file hash, and per-mode metrics), so every thesis
  table and chart can be regenerated from the run directory.
- The embedding provider must be identical across all four modes in a run. If
  `embeddingProvider` is `placeholder`, eval must refuse to run or mark the run `unverified`.
  Changing embedding provider/model/dim requires a new `run-id`.
- Use a fixed seed (default `42`) for any sampling or non-deterministic step; log it in `config.json`.
- Do not delete migrations or overwrite previous result directories; create a new run directory per experiment.
- Verification: after any change to retrieval, rerun the eval and report the exact commands and pass/fail output.
