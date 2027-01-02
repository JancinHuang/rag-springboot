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
    PARSE -->|PDFBox text| CHUNK[Parent 1000 / Child 300 / Overlap 50 (code points)]
    PARSE -->|POI paragraphs| CHUNK
    CHUNK --> PG[(PG rag_kb: parent_chunk)]
    CHUNK --> PG2[(PG rag_kb: child_chunk + embedding vector 1024)]
    CHUNK --> BM25[Local Lucene BM25 index]
    PG2 --> MYSQL2[(MySQL: document READY)]
    PARSE -. failure .-> FAIL[(MySQL: document FAILED + error_message)]
```

- Each document, parent chunk, and child chunk gets an independent UUID; `child_chunk.chunk_index`
  is the ordinal within its parent starting at 0.
- Defaults: parent chunk 1000 **code points**, child chunk 300 code points, overlap 50 code points.
  Chunking counts Unicode code points (not UTF-16 `char` units or bytes): `char_start` /
  `char_end` are absolute code point offsets into the normalized text `[start, end)`, so a
  supplementary character such as an emoji counts as 1 code point. Chunking is fixed-length by
  code point and does **not** guarantee semantic boundaries (a parent/child boundary may cut
  mid-word or mid-sentence). Actual values used per run are still recorded in
  `eval/results/<run-id>/config.json`.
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
- RRF fusion (`RrfFuser`): fusion key is `(parentId, chunkIndex)`; `score = Σ 1/(k + rank)` with
  1-based ranks and `k = app.rrf.k` (default 60; `k = 0` is allowed and yields `1/rank`; `k < 0`
  throws `IllegalStateException("app.rrf.k must be >= 0")`). Fused results sort by score
  descending, then `parentId` ascending (null `parentId` sorts last), then `chunkIndex` ascending,
  and are truncated to `topK`. Metadata comes from the first list that saw the key (vector list
  is added before the BM25 list).
- Telemetry is logged per request in `retrieval_log` (`recall_ms`, `rerank_ms`, `ttft_ms`,
  `total_ms`) with per-result citation rows in `retrieval_log_item` (`parent_id`, `chunk_index`).
  `/api/v1/retrieval/search` persists the log best-effort: a logging/DB failure is logged and never
  breaks the retrieval response. The chat path calls `RetrievalService.searchRetrievalOnly` and
  does not write a retrieval log itself; `ChatService` persists telemetry once on successful
  completion with the assistant `message_id` and chat timings.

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
- **Failed turns leave no records**: when a chat stream fails (LLM not configured, LLM
  HTTP/stream error, an empty or unparseable stream, retrieval failure, or persisting the user
  turn fails), `ChatService` does not write an assistant message, deletes the user message
  persisted by that request, and — when the request created a new session — deletes that
  session (MySQL FKs cascade `chat_message` / `message_citation`). Partial `delta` text already
  streamed is discarded too: the `error` SSE event is still sent, the frontend rolls back its
  optimistic user message, restores the question to the composer and shows a "please retry"
  error instead of keeping a half answer in the list. `retrieval_log` / `retrieval_log_item`
  continue to be written only on the success path. Client disconnect / explicit "停止生成" is
  not treated as a failure and keeps the previous behavior (the user turn and the partial
  assistant message are persisted, with no citations/suggestions).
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
  rename/delete, sample-question create/update/delete, answer feedback submit/overwrite and user
  management (`USER`: create -> `CREATE`; role/enabled update and password reset -> `UPDATE`, with
  minimal snapshots that never contain passwords, password hashes or tokens). Each row stores
  `biz_type`, `biz_id`, `biz_name`, `operation`, `operator` (the authenticated username; `system`
  when there is no authentication context; async/background callers must pass the operator
  explicitly via `AuditLogService.recordAs`) and `before_json`/`after_json` snapshots; the admin
  "审计日志" page filters by business/operation and shows a field-level diff plus raw snapshots.
  Existing databases need `docs/migrations/004_add_audit_log.sql` (USER audit rows reuse the same
  table; the `user` table and `chat_session.user_id` come from
  `docs/migrations/005_add_user_and_session_owner.sql`).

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
- Concurrent state transitions use conditional updates (`WHERE id = ? AND status = expected`). If
  `CHUNKING → EMBEDDING` returns 0 (another request deleted or failed the document while chunks
  were being written), the ingest worker deletes the PostgreSQL chunks and returns; if
  `EMBEDDING → READY` returns 0 (another request took over after embeddings and BM25 indexing), it
  deletes the PostgreSQL chunks and removes the BM25 entries, then returns. These branches
  intentionally do **not** call `DocumentCleanupService.failAndCleanup` and do **not** mark the
  document `FAILED` — another request already owns the document's state. A `PARSING → CHUNKING`
  return of 0 likewise stops silently.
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
- **Write strategy**: parsing and chunking run in memory (the parser builds the full normalized
  text and `TextChunker` produces all parent/child chunks up front); database writes and
  embeddings are committed in batches: parent/child chunks are inserted in batches of 50 parents
  per PostgreSQL transaction (`PARENT_BATCH_SIZE`), and embeddings are computed/updated in batches
  of `app.embedding.batch-size` (default 10) child chunks. Each batch commits incrementally so a
  timeout leaves a known partial state tied to `doc_id`, which the failure cleanup in §3 removes.
- **Timeouts/failures**: a parse, embedding, or timeout failure marks the document `FAILED` with
  `error_message`, triggers the cleanup in §3, and never leaves the document `READY`.
- Upload size / parse timeout limits are application config properties, not new environment
  variables.

## 5. External dependency degradation and telemetry

- **`RERANKER_URL` unavailable or slow** (any provider: local timeout, cloud auth error, non-2xx,
  invalid response, or no valid candidate indices): on any error, fall back to the `HYBRID_RRF`
  ranking — the full RRF candidate list is returned un-reranked (at most `topK`, default 20, with
  `source="HYBRID"`), not truncated to `rerankTopN` — log a warning, and record `rerank_ms` for the
  failed attempt. When the reranker is not configured (`isConfigured=false`, e.g. empty
  `RERANKER_URL` or a cloud reranker missing key/model) no call is attempted and `rerank_ms` is 0;
  this is also reported as `configured=false` in settings/health. In both cases the response keeps
  the requested `mode` value `HYBRID_RRF_RERANK` (no new enum or field); evaluators should check
  `source` (any `RERANK` row means reranking was applied) and the warning/telemetry when
  interpreting `HYBRID_RRF_RERANK` runs.
- **LLM / embedding endpoints** are read from `LLM_MODEL`, `LLM_BASE_URL`, `LLM_API_KEY`, `EMBEDDING_MODEL` only;
  failures surface via the `error` SSE event or `FAILED` document status — no silent fallbacks.
  The request field `enable_thinking` is sent from the application property
  `app.llm.enable-thinking` (default `false`) for both streaming answer calls and auxiliary
  non-streaming calls (`LlmClient.complete`); keep `false` for models such as
  `deepseek-v4.1-flash-1214` that accept thinking disabled, and set it to `true` in
  `application.yml` for models that only accept thinking mode (e.g. `glm-5.4` on DashScope,
  which otherwise answers HTTP 400). This is an application property, not a new `.env`
  variable name.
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

## 7. Authentication, authorization and data governance (slice 1)

### 7.1 JWT design and boundaries

- **Token**: HS256-signed JWT issued by `POST /api/v1/auth/login` and `POST /api/v1/auth/register`
  (register-as-login). Claims: `sub` (user id, UUID), `username`, `role` (`USER` | `ADMIN`),
  `jti` (UUID), `iat`, `exp`. Default lifetime **30 minutes** (`JWT_EXPIRATION`, Spring Duration
  format). `JWT_SECRET` is a base64 value of at least 32 bytes after decoding (e.g.
  `openssl rand -base64 48`); missing or invalid values fail application startup (no development
  default).
- **Verification**: `JwtAuthenticationFilter` (`OncePerRequestFilter`, not a Spring bean) verifies
  the signature/expiry, requires `jti`/`username`/`role`, and puts an `AuthenticatedUser` principal
  with `ROLE_USER` or `ROLE_ADMIN` into the `SecurityContext`. It performs **no database lookup per
  request**.
- **Disable / role change / password reset boundary**: `enabled` is checked at login only, and
  `JwtAuthenticationFilter` does not re-read the user row. Therefore disabling an account, changing
  its role, or resetting its password takes effect on the **next login**; an already-issued token
  remains valid until its `exp` (up to the configured lifetime). `user.token_version` is reserved
  for a future "invalidate all tokens" mechanism but is not written to tokens or checked in slice 1;
  `jti` is issued so a future Redis deny-list can revoke individual tokens. There is no refresh
  token and no server-side logout (logout only clears the browser copy; tokens live in
  `localStorage`, so XSS can read them).
- **Public routes**: `POST /api/v1/auth/register`, `POST /api/v1/auth/login`, `GET /api/v1/health`
  (health stays public for eval scripts and Docker healthchecks; its top-level `status` remains
  database-only), `/error`. Everything else requires authentication; the role matrix lives in
  `docs/api-contract.md`.
- **Error shape**: security errors keep the project envelope `{code, message, data}`; 401 carries
  `WWW-Authenticate: Bearer` (or `Bearer error="invalid_token"` when a token was sent and rejected);
  login failures return 401 without `WWW-Authenticate`; a disabled account with a correct password
  returns 403. Unknown username and wrong password return the same 401 message (one BCrypt
  comparison runs on both paths).
- **Security configuration**: `SecurityConfig` uses a `SecurityFilterChain` bean (Spring Security
  6.x), disables CSRF (stateless JWT, no cookies or server sessions), disables httpBasic/formLogin/
  logout, and sets `SessionCreationPolicy.STATELESS`. `DispatcherType.ASYNC` and
  `DispatcherType.ERROR` dispatches are permitted so SSE completion (`SseEmitter`) and error
  dispatches do not fail with `AccessDeniedException` after the response is committed (those
  internal container dispatches carry no SecurityContext on their thread); the initial `REQUEST`
  dispatch is still authorized by the rules above. No CORS configuration is added: the browser
  reaches `/api` through the same-origin Vite/nginx proxy.
- **Initial admin**: `AdminBootstrapRunner` reads `ADMIN_USERNAME` / `ADMIN_PASSWORD` at startup and
  creates an ADMIN account only when the username does not exist yet (BCrypt-hashed; existing
  accounts are never overwritten). Empty `ADMIN_PASSWORD` skips bootstrap with a warning; an invalid
  username or weak password fails startup; database errors are retried
  (`app.auth.admin.bootstrap-retry-attempts` default 3, `bootstrap-retry-delay-ms` default 5000)
  and then fail startup so Docker restarts the container once MySQL is ready (compose also waits
  for the mysql healthcheck).
- **Open registration**: `POST /api/v1/auth/register` is public and has no rate limit or captcha in
  slice 1; login/registration rate limiting is a separate future slice.

### 7.2 Conversation ownership and data governance

- `chat_session.user_id` is nullable for legacy rows. Every `/api/v1/conversations` endpoint and
  message feedback is scoped by `user_id = current user`; another user's session/message returns
  404. ADMIN has no bypass and can only see its own conversations.
- Legacy sessions with `user_id IS NULL` stay in the database but are invisible to every user
  (including ADMIN); they are not claimed automatically. A one-off SQL update is required if they
  should be assigned to an admin.
- Data governance boundary: the admin console keeps the existing governance features
  (`GET /api/v1/feedback` for feedback review and `GET /api/v1/retrieval-logs` for retrieval
  troubleshooting) and shows only the minimal content needed for governance; there is no endpoint
  or UI to browse all conversations by user. `GET /api/v1/dashboard/overview` returns aggregate
  numbers only (including `usersTotal`, `activeUsers7d`, `roleDistribution`, `newUsersTrend`);
  `recentConversations` was removed so no conversation titles/ids are exposed.

### 7.3 Async execution and SecurityContext

- `SecurityContextHolder` is **not** propagated to executor threads. All `@Async`/executor paths
  must receive the identity as a method argument instead of reading `SecurityContextHolder`:
  `ChatController` reads `@AuthenticationPrincipal AuthenticatedUser` and calls
  `ChatService.stream(request, userId)`; the async `runStream` worker uses only that parameter.
- Audit logging in async/background paths must call `AuditLogService.recordAs(operator, ...)` with
  an explicit operator; the convenience `record(...)` reads the current username from the
  SecurityContext and falls back to `system` when unauthenticated.
- **Executor convention**: new asynchronous tasks must use their own dedicated thread pool and must
  not share `chatExecutor` (or `ingestExecutor`). High-concurrency changes (virtual threads,
  WebFlux) are a separate slice and are not mixed into the auth work.

### 7.4 User management and audit

- Admin user endpoints: list/create/update role+enabled/reset password (no hard delete; use
  `enabled=false`). Protection rules: an admin cannot disable their own account, and the last
  enabled ADMIN cannot be disabled or demoted (409; checked and updated in one MySQL transaction
  with the enabled-admin rows locked via `SELECT ... FOR UPDATE`).
- Every user-management write records an audit entry with `biz_type=USER`:
  create -> `CREATE`, role/enabled update -> `UPDATE`, password reset -> `UPDATE` with
  `passwordReset: true`. Snapshots contain only `id`, `username`, `role`, `enabled` and never
  passwords, password hashes or tokens. Audit `operator` is the authenticated username.
- Schema: `docs/migrations/005_add_user_and_session_owner.sql` adds the `user` table and
  `chat_session.user_id` (+ index + FK `ON DELETE SET NULL`); fresh installs use
  `docs/db-schema.sql` / `docs/db-schema-mysql.sql`.

## 8. Data access layer (MyBatis-Plus incremental migration)

The MySQL metadata store (`rag_meta`) uses MyBatis-Plus 3.5.7
(`mybatis-plus-spring-boot3-starter`) for single-table repositories, introduced incrementally
on top of the existing JdbcTemplate layer. `DataSourceConfig` (two DataSources, two
JdbcTemplate beans and their transaction managers) is unchanged; no MyBatis XML mapper files are
used (annotations/Wrapper only) and no new environment variables were added.

- **Configuration** (`MybatisPlusConfig`): exactly one `SqlSessionFactory`
  (`mysqlSqlSessionFactory`) and one `SqlSessionTemplate` (`mysqlSqlSessionTemplate`), both
  bound to `mysqlDataSource`; `@MapperScan(basePackages = "com.ragkb.mapper",
  sqlSessionTemplateRef = "mysqlSqlSessionTemplate")`. A `MybatisPlusInterceptor` carrying
  `PaginationInnerInterceptor(DbType.MYSQL)` is attached to this factory only. The
  `MybatisPlusAutoConfiguration` backs off because the factory/template beans are defined
  explicitly; a startup self-check logs the factory/template bean names and confirms the
  factory uses `mysqlDataSource`.
- **Migrated repositories** (public method signatures and API behavior unchanged):
  `UserRepository` (`UserMapper`), `AuditLogRepository` (`AuditLogMapper`),
  `DocumentRepository` (`DocumentMapper`), `KnowledgeBaseRepository` (`KnowledgeBaseMapper`),
  `SampleQuestionRepository` (`SampleQuestionMapper`), `ChatSessionRepository`
  (`ChatSessionMapper`) and `ChatMessageRepository` (`ChatMessageMapper` +
  `MessageCitationMapper`).
- **BaseMapper/Wrapper usage**: simple CRUD (`selectById`, `insert`, `deleteById`),
  count/exists and filtered single-table pagination use `BaseMapper` +
  `LambdaQueryWrapper`/`LambdaUpdateWrapper`; `AuditLogRepository.findPage` uses `Page` +
  `selectPage` with the pagination interceptor. `IdType.INPUT` is used for UUID ids and
  `IdType.AUTO` for `audit_log.id` / `message_citation.id`.
- **Hand-written SQL kept as annotations** (`@Select`/`@Update` on the mappers) wherever the
  exact SQL semantics matter: conditional status-machine UPDATEs in `DocumentMapper`
  (`WHERE id = ? AND status = ?`, `error_message = NULL`), `ChatSessionMapper.touch`
  (`updated_at = CURRENT_TIMESTAMP(3)`), `UserMapper.selectEnabledAdminIdsForUpdate`
  (`FOR UPDATE`), JOIN/aggregate reads (`KnowledgeBaseMapper` document_count subquery,
  `SampleQuestionMapper` kb_name JOIN), ordered `LIMIT/OFFSET` page queries
  (`DocumentMapper.selectByKbIdPage`, `ChatSessionMapper.selectByUserIdPage`),
  `ChatMessageMapper.selectRecentMessages` (latest N then oldest-first) and
  `selectFeedbackRowsForUser` (selects `m.id` plus `m.feedback` so a NULL feedback still
  produces a row).
- **Null-writing updates**: `LambdaUpdateWrapper.set(...)` is used where a column must be
  explicitly written to NULL/empty (`KnowledgeBaseRepository.update` description,
  `DocumentRepository` status transitions via `@Update`), because `updateById` skips null
  fields under the default NOT_NULL strategy. `UserRepository.findPage` keeps LIKE wildcard
  escaping and appends `LIMIT ... OFFSET ...` via `last(...)` with validated ints.
- **Not migrated (remain JdbcTemplate)**: `PgChunkRepository` / `PgChunkDeletionRepository`
  (PostgreSQL + pgvector `<=>` search and chunk deletion), `DashboardRepository`
  (multi-table JOIN/aggregates/P95), `RetrievalLogRepository` (complex filtering + generated
  keys + batch items) and `FeedbackRepository` (JOIN + correlated subquery). There is no
  PostgreSQL `SqlSessionFactory`. If PostgreSQL mappers are added later, create a separate
  `SqlSessionFactory` for `postgresDataSource` with its own `MybatisPlusInterceptor`
  (`DbType.POSTGRE_SQL`) and a distinct mapper package / `@MapperScan`; the pagination plugin
  is attached per `SqlSessionFactory` and must not be shared across data sources.
- **`user` table name**: `UserRecord` is annotated ``@TableName("`user`")`` because USER is a
  MySQL built-in function name; generated SQL uses backticks.
