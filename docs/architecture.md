# Architecture Design (v0.2)

Companion to `docs/api-contract.md`, `docs/db-schema.sql`, and `docs/eval-spec.md`.
Those files stay authoritative for endpoints, tables, modes, and metrics; this card
describes how the pieces fit together and the operational rules around them.

## 1. Overall architecture and boundaries

Monolithic, layered backend with a single-repo frontend hosting two UIs:

- **Backend**: Spring Boot 3 / Java 17, one deployable service in `backend/` with layered
  packages (controller → service → retrieval → repository). It owns all writes to the stores below.
- **Frontend**: Vue 3 in `frontend/`, two interfaces in the same repo sharing one layout shell
  (248px sidebar with brand + 56px top bar with breadcrumb/actions, both collapsible):
  - **Admin console** — dashboard overview, knowledge base CRUD, document upload/status and
    chunk inspection, retrieval logs, retrieval debug, system settings (read-only, sanitized).
  - **Client Q&A** — streaming chat with document-level reference sources (whole-PDF preview),
    conversation history/rename/delete, answer feedback, suggested follow-up questions,
    collapsible retrieval process details, Markdown rendering, light/dark theme.
- **Stores** (all local on Windows dev; no Docker required for this card):
  - MySQL `rag_meta` — business metadata, chat history, citations, feedback, retrieval logs (`MYSQL_*` env vars).
  - PostgreSQL `rag_kb` + pgvector — `parent_chunk` / `child_chunk` with `vector(1024)` (`DB_*` env vars).
  - Local Lucene index — BM25 keyword index owned by `backend/`; its directory is an application
    config property, not an environment variable (no new env vars are introduced).
- **External**: LLM (`LLM_MODEL`, `LLM_BASE_URL` / `LLM_API_KEY`), embeddings (`EMBEDDING_PROVIDER`,
  `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`), reranker (`RERANKER_PROVIDER`,
  `RERANKER_URL`, `RERANKER_API_KEY`, `RERANKER_MODEL`).
  `EMBEDDING_PROVIDER` accepts `placeholder` (local development only; eval rejects or marks
  placeholder output `unverified`), `openai`, or `ollama`; `openai` targets any OpenAI-compatible
  `/embeddings` endpoint (e.g. DashScope compatible-mode `text-embedding-v3`, default 1024 dims).
  `RERANKER_PROVIDER` accepts `local` (default; tiebreak flat protocol `{model, query, documents,
  top_n}` -> top-level `results`), `openai` (remote OpenAI-compatible flat protocol, key + model
  required), or `dashscope` (DashScope native `qwen3-rerank`: `{model, input: {query, documents},
  parameters: {top_n, return_documents: false}}` -> `output.results`). `RERANKER_API_KEY` falls back
  to `EMBEDDING_API_KEY` when empty; `RERANKER_MODEL` empty uses the provider default (local
  `qllama/bge-reranker-v2-m3`, dashscope `qwen3-rerank`; openai requires an explicit model).
  Both embedding and reranker therefore switch between local and cloud APIs by configuration only
  (no GPU required on the server).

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
  is fixed; a change needs a migration in both this doc and `docs/db-schema.sql`). The client does
  not send a `dimensions` parameter and relies on the model default being 1024 (e.g. DashScope
  `text-embedding-v3`).
- Switching the embedding model (local <-> cloud or another model) changes the vector space:
  existing `child_chunk.embedding` rows must be re-vectorized (re-upload documents or rebuild the
  embeddings) before vector/hybrid retrieval is meaningful. BM25 and reranking are unaffected.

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
- The evaluation knowledge base must contain only the corpus the dataset ground truth refers to
  (e.g. `esp32_qa.jsonl` -> only `esp32_datasheet_cn.pdf`); extra documents change recall and
  invalidate comparisons with earlier runs.

### 2.4 Chat enhancements (query rewrite, feedback, suggested questions, PDF sources)

```mermaid
flowchart LR
    Q[User question] --> RW{app.chat.query-rewrite-enabled?}
    RW -->|true| LLM1[LLM non-stream rewrite JSON query]
    LLM1 -->|ok| RQ[Rewritten retrieval query]
    LLM1 -->|fail/blank/unparseable| ORIG[Original question]
    RW -->|false| ORIG
    RQ --> RET[Retrieval as in 2.2]
    ORIG --> RET
    RET --> ANS[LLM streaming answer<br/>prompt asks for no inline n markers]
    ANS --> SEL[Best-effort used-document selection<br/>LLM non-stream JSON array of doc indices]
    SEL --> SQ[Best-effort suggested questions<br/>LLM non-stream JSON array]
    SEL --> DONE[SSE done: sessionId, messageId, telemetry,<br/>suggestedQuestions, usedDocIds]
```

- **Query rewrite** (`app.chat.query-rewrite-enabled`, default `false`): when enabled, the LLM
  rewrites the question into `{"query": "..."}` (strict JSON parse, <= 200 chars); only the
  retrieval query changes. The original question remains in the answer prompt, session title,
  user message content and `retrieval_log.query_text`. Any failure falls back to the original
  question without failing the request.
- **Answer prompt / citations**: the prompt no longer asks for `[n]` citation markers and the
  frontend strips legacy markers from rendered text (code blocks preserved). The backend still
  persists chunk-level citations (`message_citation`) for traceability and evaluation; the UI
  collapses them into one source chip per document (`docId`) and opens the whole original PDF via
  `GET /api/v1/documents/{docId}/file` (inline preview / `?download=true`).
- **Used-document filtering**: after the answer completes, `CitationSelector` runs one
  best-effort non-streaming LLM call that selects which candidate documents the answer actually
  used (single-document retrieval skips the call); only those documents' citations are persisted
  and shown as source chips. The `done` event carries `usedDocIds`, and the chat client hides
  candidate citations while streaming and renders only the selected documents. Any selection
  failure falls back to the top-ranked document; an explicit empty selection shows no sources.
  `retrieval_log` / `retrieval_log_item` still record every retrieval candidate.
- **Feedback** (`POST /api/v1/messages/{messageId}/feedback`, `GET /api/v1/feedback`):
  feedback writes `UP`/`DOWN` to `chat_message.feedback` (overwrites previous value) and is
  returned by `GET /api/v1/conversations/{id}/messages` so the chat UI restores the highlighted
  thumb after reload. Feedback is a manual quality signal (it does not change retrieval or answer
  generation): the admin "回答反馈" page lists UP/DOWN records with the knowledge base, the
  preceding user question, the answer (Markdown), mode and time, supports rating filtering, a
  detail dialog and a "查看会话" jump for bad-case review; the dashboard shows UP/DOWN counts and
  the positive-feedback rate. Existing databases need
  `docs/migrations/001_add_chat_message_feedback.sql`.
- **Suggested questions**: generated after the answer completes and before the `done` event from
  the question + answer (answer truncated to 3000 chars); parsed tolerantly (JSON array, dedupe,
  max 3). Any failure degrades to `suggestedQuestions: []`. Suggestion generation time is included
  in `done.telemetry.total_ms`. Suggestions are persisted as a JSON array in
  `chat_message.suggested_questions` together with the assistant message and returned by
  `GET /api/v1/conversations/{id}/messages`, so historical answers keep their follow-up chips.
  Existing databases need `docs/migrations/002_add_chat_message_suggested_questions.sql`.

### 2.5 Admin observability: dashboard, retrieval logs, system settings, health

- **Dashboard** (`GET /api/v1/dashboard/overview`): read-only aggregates over MySQL
  (`knowledge_base`, `document`, `chat_session`, `chat_message`, `retrieval_log`): counts,
  feedback UP/DOWN, average `recall_ms`/`rerank_ms`/`ttft_ms`/`total_ms`, P95 `total_ms`
  (nearest-rank), retrieval mode distribution, 7-day message/retrieval trend, recent 5 sessions.
- **Retrieval logs** (`GET /api/v1/retrieval-logs`, `GET /api/v1/retrieval-logs/{id}`): paginated
  `retrieval_log` with mode/KB/query filters; detail joins `retrieval_log_item` + `document`
  (filename) and looks up parent `parent_index`/`content` from PostgreSQL. `message_id` links a
  chat call to its session (`chat_message.session_id`); retrieval-debug calls have null message.
- **System settings** (`GET /api/v1/system/settings`): read-only view of bound properties and
  non-secret env values (engine architecture, chat/retrieval parameters and feature flags,
  LLM/embedding/reranker settings, storage paths, datasource host/port/database + live `SELECT 1`
  status). Passwords and API keys are never returned (only `configured`/`apiKeyConfigured`
  booleans); URLs are stripped of userinfo and query strings.
- **Health** (`GET /api/v1/health`): top-level `status` keeps its original meaning (MySQL and
  PostgreSQL both `UP`), so eval scripts stay compatible. Additional fields report LLM
  `configured`. `embedding` reports `provider`, `configured`, `status`: local `ollama` uses a TCP
  reachability probe (`UP`/`DOWN`), cloud `openai` reports `CONFIGURED` once base URL and model are
  set, placeholder/incomplete -> `SKIPPED`. `reranker` reports `configured`, `provider`, `model`,
  `apiKeyConfigured`, `status`: `local` is TCP-probed (`UP`/`DOWN`), cloud providers (`dashscope` /
  `openai`) return `CONFIGURED` when URL + model + key (RERANKER_API_KEY or EMBEDDING_API_KEY
  fallback) are present and are never TCP-probed, otherwise `SKIPPED` with a warning. `warnings`
  lists dependency hints with sanitized URLs.
- **Sample questions** (`/api/v1/sample-questions`, `/api/v1/knowledge-bases/{kbId}/sample-questions`):
  per-KB welcome-screen example questions stored in MySQL `sample_question` (FK `kb_id` cascades on
  KB delete), ordered by `sort_order`; the admin page manages CRUD, the chat welcome screen loads
  only the selected KB's questions and shows nothing when none are configured. Existing databases
  need `docs/migrations/003_add_sample_question.sql`.
- **Audit logs** (`GET /api/v1/audit-logs`): best-effort mutation audit trail in MySQL `audit_log`
  written by `AuditLogService.record(...)` (never fails the business operation) for knowledge base
  create/update/delete (with stored-file cleanup), document upload/delete, conversation
  rename/delete, sample-question create/update/delete and answer feedback submit/overwrite. Each row
  stores `biz_type`, `biz_id`, `biz_name`, `operation`, `operator` (`admin` until auth exists) and
  `before_json`/`after_json` snapshots; the admin "审计日志" page filters by business/operation and
  shows a field-level diff plus raw snapshots. Existing databases need
  `docs/migrations/004_add_audit_log.sql`.

## 3. Cross-database delete order and idempotency

Fixed application-layer order for deleting a knowledge base or a document:

1. **PostgreSQL `rag_kb`**: delete `child_chunk` rows first, then `parent_chunk` rows
   (scoped by `doc_id` for a document, or `kb_id` for a knowledge base).
2. **Local BM25 index**: remove the document's (or KB's) entries from the Lucene index.
3. **MySQL `rag_meta`**: delete `document` / `knowledge_base` metadata last; FK cascades handle
   dependent rows (`chat_session`, `chat_message`, `message_citation`, `retrieval_log` via `kb_id`,
   `retrieval_log_item` via `retrieval_log`).
4. **Stored files**: after the metadata delete succeeds, best-effort remove the original uploaded
   files (and their now-empty document/KB directories) from `app.storage.root`; failures are logged
   and never roll back the metadata delete. Document deletion removes its single file; KB deletion
   collects all document storage paths before the cascade and removes them afterwards.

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

- **`RERANKER_URL` unavailable or slow** (any provider: local timeout, cloud auth error, non-2xx,
  invalid response): on any error, fall back to the `HYBRID_RRF` ranking (RRF results returned
  un-reranked), log a warning, and record `rerank_ms` for the failed attempt. The response keeps the
  requested `mode` value (no new enum or field); evaluators should read the warning/telemetry when
  interpreting `HYBRID_RRF_RERANK` runs. A misconfigured cloud reranker (missing key/model) is
  reported as `configured=false` in settings/health and also falls back to `HYBRID_RRF`.
- **LLM / embedding endpoints** are read from `LLM_MODEL`, `LLM_BASE_URL`, `LLM_API_KEY`, `EMBEDDING_MODEL` only;
  failures surface via the `error` SSE event or `FAILED` document status — no silent fallbacks.
  Transient LLM IO failures (e.g. `Connection reset` on a stale keep-alive socket) and retryable
  HTTP statuses (429/5xx) are retried up to `app.llm.max-retries` (default 2) with exponential
  backoff (`app.llm.retry-backoff-ms`, default 500 ms). A streaming call is only retried while no
  `delta` has been emitted yet, so partial answer text is never duplicated; after all attempts
  fail the error still surfaces via SSE `error` (502/504/etc.).
- **Query rewrite / suggested questions**: auxiliary non-streaming LLM calls
  (`LlmClient.complete`, `stream=false`). Rewrite failure/unusable output falls back to the
  original question; suggested-question failure returns an empty array; neither fails the answer.
- **Telemetry**: every retrieval/chat call logs `recall_ms` (vector + BM25 recall and RRF),
  `rerank_ms` (Cross-encoder), `ttft_ms` (streaming answer only; 0 otherwise), `total_ms` (whole
  request), and persists each citation's `parent_id` + `chunk_index` in `retrieval_log_item` /
  `message_citation`.

## 6. Directory and module map

| Directory | Responsibility |
|---|---|
| `backend/` | Spring Boot 3 service: ingest pipeline, retrieval modes, RRF, reranker client, SSE chat (rewrite/feedback/suggested questions), dashboard/retrieval-log/settings/health APIs, datasource/repository layer, local Lucene BM25 index; JUnit tests under `src/test` |
| `frontend/` | Vue 3 single-repo app: admin console (dashboard, KB/document management, retrieval logs, retrieval debug, system settings) and client Q&A (streaming chat, document-level PDF sources, feedback, suggested questions, history) sharing one layout shell |
| `eval/` | `eval/datasets/` ground truth (read-only), eval runner calling `/api/v1/retrieval/search`, `eval/results/<run-id>/` outputs |
| `scripts/` | Local Windows dev helpers (starting services, loading schema, running eval) |
| `docs/` | Contracts (`api-contract.md`, `db-schema.sql`, `eval-spec.md`), migrations and this card |

**Windows local dev (no Docker)**:

- Run MySQL 8.0 and PostgreSQL 16 with the pgvector extension installed natively; create databases
  `rag_meta` (MySQL) and `rag_kb` (PostgreSQL) and apply `docs/db-schema.sql` per section
  (plus `docs/migrations/001_add_chat_message_feedback.sql` for databases created before the
  `feedback` column existed).
- Connection config uses only existing env vars: MySQL `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DB`,
  `MYSQL_USER` (`root`), `MYSQL_PASSWORD`; PostgreSQL `DB_HOST`, `DB_PORT`, `DB_NAME`, `DB_USER`,
  `DB_PASSWORD`. Do not introduce new datasource env var names.
- `docker-compose.yml` remains available as a reference for service ports and database names but is
  not used in this environment.
- Integration commands are run from PowerShell; `eval/` scripts should be runnable without Docker.
- `GET /api/v1/health` reports database status plus LLM/embedding/reranker dependency hints;
  check it before demos/eval runs (in local mode the Ollama embedding service and tiebreak
  reranker must be up; in cloud mode the corresponding statuses are `CONFIGURED`).
- `scripts/start-demo.ps1` reads only the provider switches from `.env`: it skips starting Ollama
  when `EMBEDDING_PROVIDER=openai` and skips starting the local tiebreak reranker when
  `RERANKER_PROVIDER` is not `local`.
