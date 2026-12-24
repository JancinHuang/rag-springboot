# Architecture Design (v0.1)

Companion to `docs/api-contract.md`, `docs/db-schema.sql`, and `docs/eval-spec.md`.
Those files stay authoritative for endpoints, tables, modes, and metrics; this card
describes how the pieces fit together and the operational rules around them.

## 1. Overall architecture and boundaries

Monolithic, layered backend with a single-repo frontend hosting two UIs:

- **Backend**: Spring Boot 3 / Java 17, one deployable service in `backend/` with layered
  packages (controller → service → retrieval → repository). It owns all writes to the stores below.
- **Frontend**: Vue 3 in `frontend/`, two interfaces in the same repo:
  - **Admin console** — knowledge bases, document upload/status, chunk inspection, deletion.
  - **Client Q&A** — chat with streaming answers and citations, conversation history.
- **Stores** (all local on Windows dev; no Docker required for this card):
  - MySQL `rag_meta` — business metadata, chat history, citations, retrieval logs (`MYSQL_*` env vars).
  - PostgreSQL `rag_kb` + pgvector — `parent_chunk` / `child_chunk` with `vector(1024)` (`DB_*` env vars).
  - Local Lucene index — BM25 keyword index owned by `backend/`; its directory is an application
    config property, not an environment variable (no new env vars are introduced).
- **External**: LLM (`LLM_MODEL`, `LLM_BASE_URL` / `LLM_API_KEY`), embeddings (`EMBEDDING_PROVIDER`,
  `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`), reranker (`RERANKER_URL`).
  `EMBEDDING_PROVIDER` accepts `placeholder` (local development only; eval rejects or marks
  placeholder output `unverified`), `openai`, or `ollama`.

## 2. Core data flows

### 2.1 Document ingestion and parent/child chunking

```mermaid
flowchart LR
    U[Upload PDF/DOCX] --> API[POST /api/v1/knowledge-bases/{kbId}/documents]
    API --> MYSQL[(MySQL: document PENDING)]
    API --> PARSE[Parse]
    PARSE -->|PDFBox text| CHUNK[Parent 1000 / Child 300 / Overlap 50]
    PARSE -->|POI paragraphs| CHUNK
    CHUNK --> PG[(PG rag_kb: parent_chunk)]
    CHUNK --> PG2[(PG rag_kb: child_chunk + embedding vector 1024)]
    CHUNK --> BM25[Local Lucene BM25 index]
    PG2 --> MYSQL2[(MySQL: document READY)]
    PARSE -. failure .-> FAIL[(MySQL: document FAILED + error_message)]
```

- Each document, parent chunk, and child chunk gets an independent UUID; `child_chunk.chunk_index`
  is the ordinal within its parent starting at 0.
- Defaults: parent chunk 1000 chars, child chunk 300 chars, overlap 50 chars. Actual values used
  per run are still recorded in `eval/results/<run-id>/config.json`.
- Embeddings must have dimension 1024 to match `vector(1024)` (placeholder until `EMBEDDING_MODEL`
  is fixed; a change needs a migration in both this doc and `docs/db-schema.sql`).

### 2.2 Retrieval and SSE streaming Q&A

```mermaid
flowchart LR
    Q[Question] --> R[POST /api/v1/retrieval/search or /chat/stream]
    R --> M{mode}
    M -->|VECTOR| V[pgvector cosine topK 20]
    M -->|BM25| B[Lucene BM25 topK 20]
    M -->|HYBRID_RRF| V
    M -->|HYBRID_RRF| B
    V -->|VECTOR| C[Prompt assembly with parent chunks]
    B -->|BM25| C
    V -->|HYBRID_RRF / RERANK| F[RRF fusion, k=60, topK 20]
    B -->|HYBRID_RRF / RERANK| F
    F -->|HYBRID_RRF| C
    F -->|HYBRID_RRF_RERANK| RR[Cross-encoder rerank, rerankTopN 5]
    RR --> C
    C --> SSE[SSE: citations -> delta* -> done or error]
```

- Enums are fixed: `VECTOR`, `BM25`, `HYBRID_RRF`, `HYBRID_RRF_RERANK`.
- Stream contract: `citations` (with `parentId`, `chunkIndex`, `docId`, `rank`, `score`) →
  `delta` (zero or more) → `done` (with telemetry) or `error`.
- Telemetry is logged per request in `retrieval_log` (`recall_ms`, `rerank_ms`, `ttft_ms`,
  `total_ms`) with per-result citation rows in `retrieval_log_item` (`parent_id`, `chunk_index`).

### 2.3 Cross-database deletion and evaluation loop

```mermaid
flowchart TD
    DEL[DELETE KB or document] --> PG1[1. PG rag_kb: child_chunk then parent_chunk]
    PG1 --> BM[2. Remove document entries from local BM25 index]
    BM --> MY[3. MySQL rag_meta: metadata last]
    MY --> OK[Done]
    subgraph EvalLoop[Evaluation loop]
      D[eval/datasets JSONL ground truth] --> RUN[Run 4 modes via /api/v1/retrieval/search]
      RUN --> OUT[eval/results/run-id/config.json + metrics]
      OUT --> CHART[Thesis tables and charts]
    end
```

- Deletion order is fixed because MySQL and PostgreSQL cannot cascade across databases (see §3).
- Eval outputs always go to `eval/results/<run-id>/`; `config.json` records at minimum
  `embeddingModel`, `embeddingDim`, `rrfK`, `topK`, `rerankTopN`, `seed` (see `docs/eval-spec.md`).

## 3. Cross-database delete order and idempotency

Fixed application-layer order for deleting a knowledge base or a document:

1. **PostgreSQL `rag_kb`**: delete `child_chunk` rows first, then `parent_chunk` rows
   (scoped by `doc_id` for a document, or `kb_id` for a knowledge base).
2. **Local BM25 index**: remove the document's (or KB's) entries from the Lucene index.
3. **MySQL `rag_meta`**: delete `document` / `knowledge_base` metadata last; FK cascades handle
   dependent rows (`chat_session`, `chat_message`, `message_citation`, `retrieval_log` via `kb_id`,
   `retrieval_log_item` via `retrieval_log`).

Idempotency and cleanup rules:

- Every step is delete-by-id and safe to repeat: missing rows/index entries are treated as success,
  so a retried DELETE resumes cleanly from step 1.
- If a document enters `FAILED` during ingest, the same cleanup sequence runs for that `doc_id`
  before the status is finalized, so no orphan `parent_chunk`/`child_chunk`/BM25 entries remain.
- Re-uploading a file with the same name creates a new document UUID; it never overwrites an
  existing document. The old document must be deleted explicitly (same 3-step sequence) first.
- A delete that fails at step 1 or 2 stops and returns an error; MySQL metadata is deleted only
  after PG and the BM25 index succeed.
- Documents left mid-ingest (status `PENDING`/`PARSING`/`CHUNKING`/`EMBEDDING`) after a crash are
  cleaned up with the same sequence on startup or when deleted.

## 4. Large-file and parsing degradation strategy

- **PDF**: PDFBox text extraction only. No OCR and no reconstruction of complex cross-page tables;
  pages without extractable text contribute no content and a parse warning is recorded.
- **DOCX**: Apache POI paragraph extraction. Tables degrade to row text (cells joined per row as
  plain text), preserving reading order.
- **Write strategy**: process documents in batches (parse → chunk → embed → write) instead of
  loading the whole file into memory; each batch commits chunks incrementally so a timeout leaves
  a known partial state tied to `doc_id`.
- **Timeouts/failures**: a parse, embedding, or timeout failure marks the document `FAILED` with
  `error_message`, triggers the cleanup in §3, and never leaves the document `READY`.
- Upload size / parse timeout limits are application config properties, not new environment
  variables.

## 5. External dependency degradation and telemetry

- **`RERANKER_URL` unavailable or slow**: on timeout or any error, fall back to the `HYBRID_RRF`
  ranking (RRF results returned un-reranked), log a warning, and record `rerank_ms` for the failed
  attempt. The response keeps the requested `mode` value (no new enum or field); evaluators should
  read the warning/telemetry when interpreting `HYBRID_RRF_RERANK` runs.
- **LLM / embedding endpoints** are read from `LLM_MODEL`, `LLM_BASE_URL`, `LLM_API_KEY`, `EMBEDDING_MODEL` only;
  failures surface via the `error` SSE event or `FAILED` document status — no silent fallbacks.
- **Telemetry**: every retrieval/chat call logs `recall_ms` (vector + BM25 recall and RRF),
  `rerank_ms` (Cross-encoder), `ttft_ms` (streaming answer only; 0 otherwise), `total_ms` (whole
  request), and persists each citation's `parent_id` + `chunk_index` in `retrieval_log_item` /
  `message_citation`.

## 6. Directory and module map

| Directory | Responsibility |
|---|---|
| `backend/` | Spring Boot 3 service: ingest pipeline, retrieval modes, RRF, reranker client, SSE chat, datasource/repository layer, local Lucene BM25 index |
| `frontend/` | Vue 3 single-repo app with admin console (KB/document management) and client Q&A (streaming chat, citations, history) |
| `eval/` | `eval/datasets/` ground truth (read-only), eval runner calling `/api/v1/retrieval/search`, `eval/results/<run-id>/` outputs |
| `scripts/` | Local Windows dev helpers (starting services, loading schema, running eval) |
| `docs/` | Contracts (`api-contract.md`, `db-schema.sql`, `eval-spec.md`) and this card |

**Windows local dev (no Docker)**:

- Run MySQL 8.0 and PostgreSQL 16 with the pgvector extension installed natively; create databases
  `rag_meta` (MySQL) and `rag_kb` (PostgreSQL) and apply `docs/db-schema.sql` per section.
- Connection config uses only existing env vars: MySQL `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DB`,
  `MYSQL_USER` (`root`), `MYSQL_PASSWORD`; PostgreSQL `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`,
  `DB_PASSWORD`. Do not introduce new datasource env var names.
- `docker-compose.yml` remains available as a reference for service ports and database names but is
  not used in this environment.
- Integration commands are run from PowerShell; `eval/` scripts should be runnable without Docker.
