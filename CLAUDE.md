# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Repository state

This is an implemented graduation-project RAG knowledge-base system, now in its wrap-up phase. Do not add new large features (audit-log extensions, keyword mapping, Agent, authentication, etc.).

- `backend/` — Spring Boot 3.4.4 / Java 17 / Maven service: knowledge-base and document CRUD, PDF/DOCX ingest with parent/child chunking and pgvector embeddings, four retrieval modes (`VECTOR`, `BM25`, `HYBRID_RRF`, `HYBRID_RRF_RERANK`) with RRF and cross-encoder rerank, SSE chat streaming (query rewrite, suggested questions, answer feedback), admin APIs (dashboard, retrieval logs, retrieval debug, sample questions, feedback review, audit logs, system settings, health). JUnit 5 + Mockito tests under `src/test` (9 test classes, 32 cases).
- `frontend/` — Vue 3 + TypeScript + Vite 7 + TDesign + Pinia app with an admin console (`/admin/*`: dashboard, knowledge bases, documents, retrieval logs, retrieval debug, sample questions, feedback, audit logs, system settings) and a chat UI (`/chat/*`: SSE streaming, conversation history, PDF source preview, feedback, suggested questions).
- `eval/` — retrieval benchmark runner (`run_eval.py`), ground-truth dataset (`datasets/esp32_qa.jsonl`), eval corpus (`esp32_datasheet_cn.pdf`) and committed results (`results/<run-id>/config.json` + metrics).
- `scripts/` — local Windows helpers: `run-backend.ps1` (loads `.env` and starts the backend), `start-demo.ps1` (starts Ollama, reranker, backend, frontend and waits for health).
- `e2e/` — `smoke.mjs` headless-Chrome smoke test over the admin pages and chat welcome screen.
- `docs/` — authoritative contracts and design docs:
  - `docs/api-contract.md` — endpoints, retrieval modes, telemetry fields
  - `docs/db-schema.sql` — MySQL (`rag_meta`) + PostgreSQL/pgvector (`rag_kb`) tables
  - `docs/architecture.md` — architecture, data flows, degradation and deletion rules
  - `docs/eval-spec.md` — retrieval experiment configs, dataset format, metrics
  - `docs/testing.md` — test strategy and recorded unit/API/UI/eval results
  - `docs/migrations/` — incremental migrations for existing databases (`001`–`004`)
- `docker-compose.yml` / `.env.example` — optional containerized databases and env template (local dev runs MySQL/PostgreSQL natively).

Key commands: `cd backend && mvn test`, `cd frontend && npm run build`, `node e2e/smoke.mjs` (requires backend 8080 + frontend 5173 running), and `python eval/run_eval.py --kb-id <id> --dataset eval/datasets/esp32_qa.jsonl`.

## Local infrastructure

Start the databases (Docker Compose automatically reads `.env` from the repo root; copy `.env.example` to `.env` first and fill in secrets):

```powershell
Copy-Item .env.example .env
docker compose up -d
docker compose ps
docker compose down
```

Services defined in `docker-compose.yml`:

| Service  | Image                  | Default port | Default DB | Purpose (from env/docs)        |
|----------|------------------------|--------------|------------|--------------------------------|
| postgres | `pgvector/pgvector:pg16` | 5432       | `rag_kb`   | Vector store (embeddings)      |
| mysql    | `mysql:8.0`            | 3306         | `rag_meta` | Relational metadata/MySQL      |

**MySQL timezone caveat**: MySQL `DATETIME` columns store wall-clock time in the MySQL session's timezone, and the JDBC URL intentionally has no `serverTimezone` parameter; the driver interprets those values in the JVM's default timezone. On Windows the local MySQL server and the JVM are both UTC+8, so they match. If you switch to `docker-compose`, the `mysql:8.0` container defaults to UTC and `CURRENT_TIMESTAMP` writes UTC, which will read back 8 hours off under a UTC+8 JVM. Set `TZ=Asia/Shanghai` on the mysql service (or otherwise align the container timezone with the JVM) before relying on timestamps.

Both services expose healthchecks and named volumes (`pgdata`, `mysqldata`). Connection settings are driven by `DB_*` / `MYSQL_*` env vars in `.env.example`; embedding/reranker/LLM settings (`EMBEDDING_PROVIDER`, `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`, `LLM_MODEL`, `LLM_API_KEY`, `LLM_BASE_URL`, `RERANKER_PROVIDER`, `RERANKER_URL`, `RERANKER_API_KEY`, `RERANKER_MODEL`) are also passed through environment variables, not committed.

## Planned architecture (from `docs/`)

The design documents describe a Java-based RAG knowledge-base application; treat this as design intent, not existing code:

- **Stack**: Spring Boot 3 (Java, local toolchain is Java 17 / Maven 3.9), Vue 3 frontend, MySQL for business metadata, PostgreSQL + pgvector for vector storage.
- **Ingestion/retrieval pipeline**: document parsing (PDF/Word) → chunking → embeddings into pgvector (`EMBEDDING_PROVIDER`, `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`; `placeholder` is local-dev only and eval must reject/mark it); BM25 full-text retrieval (Lucene style); hybrid retrieval combining BM25 + dense vectors via RRF (Reciprocal Rank Fusion); optional Cross-encoder reranking (`RERANKER_URL`); answer generation via an LLM (`LLM_MODEL`, `LLM_BASE_URL` / `LLM_API_KEY`).
- **Evaluation** (`eval/`): compare retrieval strategies — BM25, vector, BM25+vector+RRF, and +RRF+Cross-encoder — using Hit Rate@K and MRR (top-20 recall/fusion cutoff, top-5 rerank cutoff).

## Conventions

- `.env` and `*.local` are gitignored; keep credentials out of tracked files.
- Local dev MySQL: connect as `root` with `MYSQL_PASSWORD` from `.env` (matches `docker-compose.yml`, which only sets `MYSQL_ROOT_PASSWORD`). `MYSQL_USER` in `.env.example` is `root` too — do not add new env vars for datasource config; reuse `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DB`, `MYSQL_USER`, `MYSQL_PASSWORD`.
- `scripts/run-backend.ps1` loads the 10 datasource variables (`DB_*`, `MYSQL_*`, all required non-empty) plus the 4 optional embedding variables (`EMBEDDING_PROVIDER`, `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`, may be empty for placeholder mode) and 4 optional reranker variables (`RERANKER_PROVIDER` local/dashscope/openai, `RERANKER_URL`, `RERANKER_API_KEY` falling back to `EMBEDDING_API_KEY`, `RERANKER_MODEL`; empty `RERANKER_URL` means rerank falls back to `HYBRID_RRF`) plus the optional LLM variables (`LLM_MODEL`, `LLM_BASE_URL`, `LLM_API_KEY`, empty means chat streaming is unavailable) from `.env`, injects them into the child process, never prints values, and removes them in `finally`.
- Directories are laid out by role: `backend/` (Spring Boot service), `frontend/` (Vue 3 app), `eval/` (retrieval benchmarks), `scripts/` (dev/ops helpers). Keep new code in the matching directory.

## Working rules for lightweight models (deepseek-flash)

- **Plan before edit**: For any multi-file change, list affected files, API/DB contracts, and risks first; wait for confirmation before editing.
- **Single source of truth**: Treat `docs/api-contract.md` and `docs/db-schema.sql` as authoritative. Never invent endpoints, table columns, or env var names.
- **Small vertical slices**: Implement one feature end-to-end (schema -> backend -> API -> frontend/eval) rather than dumping large cross-layer drafts.
- **Strict retrieval enums & telemetry**: Keep `VECTOR`, `BM25`, `HYBRID_RRF`, `HYBRID_RRF_RERANK` unchanged; log `recall_ms`, `rerank_ms`, `ttft_ms`, `total_ms`, and `parent_id`/`chunk_index` citations.
- **Verification required**: Report exact commands run and pass/fail results. Do not modify `eval/datasets/` ground truth or delete migrations without explicit approval.
- **Thesis integrity**: Keep code comments and docs clear and original; record experiment configs and seeds so tables/charts are reproducible.
