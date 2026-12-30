# API Contract (v0.1)

Authoritative source for HTTP endpoints, request/response fields, and telemetry.
Derived from the project proposals in `docs/` and `.env.example`. Do not add or rename
endpoints or env vars without updating this file first.

## Conventions

- Base path: `/api/v1`
- Content type: `application/json; charset=UTF-8` (file upload uses `multipart/form-data`; chat stream uses `text/event-stream`)
- Response envelope: `{ "code": 0, "message": "ok", "data": ... }`; errors use non-zero `code` and a matching HTTP status.
- IDs are string UUIDs. Timestamps are ISO-8601 strings.
- Retrieval modes (enum, case-sensitive, never renamed):
  `VECTOR`, `BM25`, `HYBRID_RRF`, `HYBRID_RRF_RERANK`.
- Configuration comes only from env vars already declared in `.env.example`:
  `DB_*`, `MYSQL_*`, `LLM_MODEL`, `LLM_API_KEY`, `LLM_BASE_URL`, `EMBEDDING_MODEL`, `EMBEDDING_PROVIDER`,
  `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `RERANKER_PROVIDER`, `RERANKER_URL`, `RERANKER_API_KEY`,
  `RERANKER_MODEL`.
  Empty `LLM_MODEL` means chat streaming is unavailable.
  Do not invent new env var names here without adding them to `.env.example` first.
- `EMBEDDING_MODEL` must produce vectors of exactly 1024 dimensions to match `vector(1024)`.
  `EMBEDDING_PROVIDER` accepts `placeholder` (local development only; evaluation must reject or
  mark placeholder output `unverified`), `openai`, or `ollama`. `openai` calls the OpenAI-compatible
  `POST {EMBEDDING_BASE_URL}/embeddings` without a `dimensions` parameter (model default must be
  1024, e.g. DashScope `text-embedding-v3` on `https://dashscope.aliyuncs.com/compatible-mode/v1`).
  Switching the embedding model requires re-vectorizing existing documents.
- `RERANKER_PROVIDER` accepts `local` (default; flat `{model, query, documents, top_n}` request,
  top-level `results` response), `openai` (remote flat protocol; requires `RERANKER_API_KEY` and
  `RERANKER_MODEL`), or `dashscope` (native `qwen3-rerank`: `{model, input: {query, documents},
  parameters: {top_n, return_documents: false}}` request, `output.results` response). `RERANKER_URL`
  is the full endpoint URL. `RERANKER_API_KEY` is sent as `Authorization: Bearer` when non-empty and
  otherwise falls back to `EMBEDDING_API_KEY`. `RERANKER_MODEL` empty uses the provider default
  (local `qllama/bge-reranker-v2-m3`, dashscope `qwen3-rerank`). Any failure degrades to `HYBRID_RRF`.
- Error codes use HTTP status numbers; upload failures additionally use 413 (file too large,
  max 100MB) and 415 (unsupported file type, only PDF/DOCX).
- MySQL in local dev: connect as `root` with `MYSQL_PASSWORD` from `.env` (docker-compose only sets
  `MYSQL_ROOT_PASSWORD`; `.env.example` has `MYSQL_USER=root`). Backend datasource config must use
  these existing variable names — do not add new datasource env vars.

## Resources

### Knowledge bases

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/knowledge-bases` | List knowledge bases |
| POST | `/api/v1/knowledge-bases` | Create: `{ "name": string, "description": string }` |
| GET | `/api/v1/knowledge-bases/{kbId}` | Get one |
| PUT | `/api/v1/knowledge-bases/{kbId}` | Update `{ "name"?, "description"? }` |
| DELETE | `/api/v1/knowledge-bases/{kbId}` | Delete KB and its documents/chunks. Cross-DB delete order is fixed (MySQL and PostgreSQL cannot cascade across databases): (1) delete PostgreSQL `rag_kb` rows (`child_chunk` → `parent_chunk`), (2) purge the KB's entries from the local BM25 index, (3) delete MySQL `rag_meta` metadata last |

Knowledge base object: `{ "id", "name", "description", "documentCount", "createdAt", "updatedAt" }`.

### Documents

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/knowledge-bases/{kbId}/documents` | List documents (paginated: `page`, `size`) |
| POST | `/api/v1/knowledge-bases/{kbId}/documents` | Upload `multipart/form-data` field `file` (PDF / Word) |
| GET | `/api/v1/documents/{docId}` | Document metadata + parse/chunk status |
| DELETE | `/api/v1/documents/{docId}` | Delete document, its chunks, and index entries. Fixed cross-DB order: (1) delete PostgreSQL `rag_kb` (`child_chunk` → `parent_chunk`) for the document, (2) remove the document's entries from the local BM25 index, (3) delete MySQL `rag_meta` document metadata last |
| GET | `/api/v1/documents/{docId}/chunks` | List parent chunks with child chunk counts |
| GET | `/api/v1/documents/{docId}/file` | Stream the stored original file (`application/pdf` or DOCX); inline by default for browser preview, `?download=true` forces attachment; supports single-range `Range: bytes=...` requests (`206 Partial Content`, `Accept-Ranges: bytes`, `Content-Range`; invalid/unsatisfiable range -> `416`); unknown document or missing file -> 404; binary response (not the JSON envelope) |

Document object: `{ "id", "kbId", "filename", "mimeType", "sizeBytes", "status", "errorMessage", "chunkCount", "createdAt" }`.
`status` enum: `PENDING`, `PARSING`, `CHUNKING`, `EMBEDDING`, `READY`, `FAILED`.
`chunkCount` is the number of child chunks (`child_chunk` rows) for the document.
Upload returns `201` with the document in `PENDING`; parsing/chunking/embedding run asynchronously.
Document lists are paginated with 1-based `page` (default 1) and `size` (default 20, max 100).

### Retrieval (used by chat and by `eval/`)

`POST /api/v1/retrieval/search`

Request:
```json
{
  "kbId": "string",
  "query": "string",
  "mode": "VECTOR | BM25 | HYBRID_RRF | HYBRID_RRF_RERANK",
  "topK": 20,
  "rerankTopN": 5
}
```

- `topK`: final candidate count returned (default 20, matching the proposals' top-20 fusion cutoff).
- `rerankTopN`: max results after reranking, only meaningful for `HYBRID_RRF_RERANK` (default 5).
- For `VECTOR` / `BM25`, only that single retriever runs and `rerankTopN` is ignored.
- For `HYBRID_RRF`, vector and BM25 candidates are fused with RRF.
- For `HYBRID_RRF_RERANK`, RRF results are rescored by the Cross-encoder at `RERANKER_URL`.

Response `data`:
```json
{
  "mode": "HYBRID_RRF_RERANK",
  "query": "string",
  "results": [
    {
      "parentId": "string",
      "chunkIndex": 0,
      "docId": "string",
      "content": "string",
      "score": 0.0,
      "rank": 1,
      "source": "VECTOR | BM25 | HYBRID | RERANK"
    }
  ],
  "telemetry": {
    "recall_ms": 0,
    "rerank_ms": 0,
    "ttft_ms": 0,
    "total_ms": 0
  }
}
```

- `chunkIndex` is the child chunk's ordinal within its parent (starting at 0) and must be
  returned with every result so citations can point at `parent_id` + `chunk_index`.
- `telemetry.ttft_ms` is `0` for non-streaming retrieval; it is populated on chat streams.

### Chat (SSE streaming)

`POST /api/v1/chat/stream` — response `text/event-stream`

Request:
```json
{
  "kbId": "string",
  "question": "string",
  "mode": "HYBRID_RRF_RERANK",
  "sessionId": "string | null"
}
```

Event order:
1. `event: citations` — `data`: `{ "sessionId", "messageId", "citations": [{ "parentId", "chunkIndex", "docId", "rank", "score" }] }` (all retrieved candidates, used for the in-client filter)
2. `event: delta` (zero or more) — `data`: `{ "text": "string" }`
3. `event: done` — `data`: `{ "sessionId", "messageId", "telemetry": { "recall_ms", "rerank_ms", "ttft_ms", "total_ms" }, "suggestedQuestions": ["string"], "usedDocIds": ["string"] }`
4. `event: error` — `data`: `{ "code", "message" }`

`ttft_ms` is measured from request receipt to the first `delta` event.

`suggestedQuestions` contains 2-3 LLM-suggested follow-up questions derived from the current
question and the final answer; it is always present and is `[]` when generation fails or yields
nothing usable. Suggestion generation runs before the `done` event is sent, so `total_ms`
includes it.

`usedDocIds` lists the documents the final answer actually used. After the answer completes, a
best-effort non-streaming LLM call selects used documents from the retrieved candidates; a
single-document retrieval short-circuits without that call. Only citations belonging to
`usedDocIds` are persisted in `message_citation` and shown as source chips (the retrieval log
still records all candidates). If selection fails or returns unusable output, the top-ranked
document is used; an explicit `[]` shows no sources. Selection time is included in
`done.telemetry.total_ms`. The `citations` event itself still carries the full retrieval
candidate list; the chat client hides candidate chips while streaming and renders only the
documents allowed by `done.usedDocIds`.

Optional query rewriting: when the application property `app.chat.query-rewrite-enabled` is
`true`, the question is rewritten by the LLM before retrieval and the rewritten query is used
for retrieval only. The original question is still used in the answer prompt, the session
title, the persisted user message (`chat_message.content`) and `retrieval_log.query_text`.
Rewrite failure or unusable output falls back to the original question. Default is `false`.

### Conversations

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/conversations` | List sessions, paginated: `page` 1-based (default 1), `size` (default 20, range 1-100); ordered by `updatedAt` DESC; returns `ApiResponse<PageResponse<ConversationResponse>>` |
| GET | `/api/v1/conversations/{sessionId}/messages` | Messages with citations, ordered by `createdAt` ASC then `id` ASC; citations ordered by `rank_no` ASC; unknown session -> 404; returns `ApiResponse<List<MessageResponse>>` |
| DELETE | `/api/v1/conversations/{sessionId}` | Delete session (FK cascades to `chat_message` -> `message_citation`; `retrieval_log` rows are kept, no FK); unknown session -> 404; returns `ApiResponse.ok(null)` |
| PUT | `/api/v1/conversations/{sessionId}` | Rename session: body `{ "title": "string" }`; `title` is trimmed, must be non-blank and at most 255 characters (otherwise 400); unknown session -> 404; returns `ApiResponse.ok(null)` |

`ConversationResponse`: `{ "id", "kbId", "title", "createdAt", "updatedAt" }`.
`MessageResponse`: `{ "id", "sessionId", "role", "content", "mode", "feedback", "suggestedQuestions": ["string"], "createdAt", "citations": [{ "parentId", "chunkIndex", "docId", "rank", "score" }] }` (`feedback` is `"UP"`, `"DOWN"` or `null`; `suggestedQuestions` is persisted for assistant messages and is `[]` when none; `citations` contains only the documents actually used by the answer).

### Messages

| Method | Path | Description |
|---|---|---|
| POST | `/api/v1/messages/{messageId}/feedback` | Save (or overwrite) feedback on a message: body `{ "rating": "UP" | "DOWN" }`; rating must be exactly `UP` or `DOWN` (otherwise 400); unknown messageId -> 404; stores the value in `chat_message.feedback`; returns `ApiResponse.ok(null)` |

### Retrieval logs

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/retrieval-logs` | Paginated retrieval logs (newest first): `page` 1-based (default 1), `size` (default 20, range 1-100), optional `mode` (`VECTOR`/`BM25`/`HYBRID_RRF`/`HYBRID_RRF_RERANK`), optional `kbId`, optional `keyword` (LIKE match on `query_text`); invalid params -> 400; returns `ApiResponse<PageResponse<RetrievalLogSummary>>` |
| GET | `/api/v1/retrieval-logs/{id}` | Retrieval log detail with its ranked items (`parentIndex`/`content` looked up from PostgreSQL `parent_chunk`, `filename` from MySQL `document`); non-numeric id -> 400; unknown id -> 404; returns `ApiResponse<RetrievalLogDetail>` |

`RetrievalLogSummary`: `{ "id", "kbId", "kbName", "messageId", "sessionId", "mode", "queryText", "recallMs", "rerankMs", "ttftMs", "totalMs", "resultCount", "createdAt" }` (`messageId`/`sessionId` are null for `/api/v1/retrieval/search` logs; `kbName`/`sessionId` may be null if deleted).
`RetrievalLogDetail`: `RetrievalLogSummary` + `items: [{ "rank", "parentId", "parentIndex", "chunkIndex", "docId", "filename", "score", "content" }]` (`parentIndex`/`content`/`filename` may be null if the chunk/document was deleted).

### System

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/system/settings` | Read-only view of the current process configuration for the admin system settings page: server limits, engine architecture, chat/retrieval parameters and feature flags, LLM/embedding/reranker settings, storage paths, datasource host/port/database and live `UP`/`DOWN` status. Secrets (passwords, API keys) are never returned; only `apiKeyConfigured`/`configured` booleans. URLs are stripped of credentials/query strings. Returns `ApiResponse<SystemSettingsResponse>` |
| GET | `/api/v1/health` | Connectivity probe: `status` is `UP` when MySQL and PostgreSQL are both reachable (`DEGRADED` otherwise); `mysql`/`postgres` carry `status` (+ `error` when down); `llm` reports `configured`/`status`; `embedding` reports `provider`/`configured`/`status` (local `ollama` TCP reachability `UP`/`DOWN`, remote `CONFIGURED`, or `SKIPPED`); `reranker` reports `configured`/`provider`/`model`/`apiKeyConfigured`/`status` (local `UP`/`DOWN` via TCP probe; cloud providers `dashscope`/`openai` `CONFIGURED` when URL + model + key are complete, no TCP probe; `SKIPPED` otherwise); `warnings` lists dependency hints with sanitized URLs |

### Dashboard

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/dashboard/overview` | Aggregated admin dashboard metrics: knowledge bases, documents (total/ready/processing/failed), conversations, messages, assistant messages, feedback UP/DOWN counts, retrieval logs (total and chat), average `recallMs`/`rerankMs`/`ttftMs`/`totalMs`, P95 `totalMs`, retrieval `modeDistribution`, 7-day `dailyTrend` (`date`, `messages`, `retrievals`), and `recentConversations` (top 5). Returns `ApiResponse<DashboardOverviewResponse>` |

### Feedback review

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/feedback` | Admin review of answer feedback (newest first): `page` 1-based (default 1), `size` (default 20, range 1-100), optional `rating` (`UP` or `DOWN`; other values -> 400); each item contains `messageId`, `sessionId`, `sessionTitle`, `kbId`, `kbName`, `question` (nearest preceding user message), `answer`, `mode`, `rating`, `createdAt`; returns `ApiResponse<PageResponse<FeedbackRecordResponse>>` |

### Audit logs

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/audit-logs` | Paginated business mutation audit trail (newest first): `page` 1-based (default 1), `size` (default 20, range 1-100), optional `bizType` (`KNOWLEDGE_BASE`/`DOCUMENT`/`CONVERSATION`/`SAMPLE_QUESTION`/`MESSAGE_FEEDBACK`), optional `operation` (`CREATE`/`UPDATE`/`DELETE`/`FEEDBACK`); invalid filters -> 400; items contain `id`, `bizType`, `bizId`, `bizName`, `operation`, `operator`, `before`/`after` (JSON snapshots or null), `createdAt`; returns `ApiResponse<PageResponse<AuditLogResponse>>` |

### Sample questions

| Method | Path | Description |
|---|---|---|
| GET | `/api/v1/sample-questions` | Admin list of configured welcome-screen example questions; optional `kbId` filter; ordered by KB name, `sortOrder` ASC, `createdAt` ASC; unknown `kbId` -> 404; returns `ApiResponse<List<SampleQuestionResponse>>` |
| GET | `/api/v1/knowledge-bases/{kbId}/sample-questions` | Chat welcome screen: example questions configured for one KB (`sortOrder` ASC, `createdAt` ASC); unknown KB -> 404; returns `ApiResponse<List<SampleQuestionResponse>>` |
| POST | `/api/v1/sample-questions` | Create example question: body `{ "kbId", "question", "sortOrder"? }`; `question` trimmed non-blank and at most 500 characters (otherwise 400); `sortOrder` 0-9999 (default 0); unknown KB -> 404; returns `ApiResponse<SampleQuestionResponse>` |
| PUT | `/api/v1/sample-questions/{id}` | Update example question: body fields optional (null keeps existing value); same validation as create; unknown question id or KB -> 404; returns `ApiResponse<SampleQuestionResponse>` |
| DELETE | `/api/v1/sample-questions/{id}` | Delete example question; unknown id -> 404; returns `ApiResponse.ok(null)` |

`SampleQuestionResponse`: `{ "id", "kbId", "kbName", "question", "sortOrder", "createdAt", "updatedAt" }`.

## Telemetry fields (required everywhere retrieval is logged)

`recall_ms` (vector + BM25 recall + RRF fusion), `rerank_ms` (Cross-encoder), `ttft_ms` (streaming answer only), `total_ms` (whole request).
Retrieval logs must also persist `parent_id` and `chunk_index` for every citation; per-result rows
are stored in MySQL `retrieval_log_item` (linked to `retrieval_log.id`, `ON DELETE CASCADE`).
