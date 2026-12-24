# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Repository state

This is an early-stage scaffold. As of the initial commit, the only content is infrastructure config and planning docs:

- `docker-compose.yml` — local PostgreSQL (pgvector) + MySQL services
- `.env.example` — environment variable template
- `docs/` — Word `.doc` proposals (Chinese) describing the planned RAG knowledge-base system, plus the authoritative contracts:
  - `docs/api-contract.md` — endpoints, retrieval modes, telemetry fields
  - `docs/db-schema.sql` — MySQL (`rag_meta`) + PostgreSQL/pgvector (`rag_kb`) tables
  - `docs/eval-spec.md` — retrieval experiment configs, dataset format, metrics
- `backend/`, `frontend/`, `eval/`, `scripts/` — empty directories reserved for code

There is no build system, source code, or test suite yet; do not assume Maven/npm commands exist until those are added.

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

Both services expose healthchecks and named volumes (`pgdata`, `mysqldata`). Connection settings are driven by `DB_*` / `MYSQL_*` env vars in `.env.example`; embedding/LLM settings (`EMBEDDING_PROVIDER`, `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`, `LLM_MODEL`, `LLM_API_KEY`, `LLM_BASE_URL`, `RERANKER_URL`) are also passed through environment variables, not committed.

## Planned architecture (from `docs/`)

The design documents describe a Java-based RAG knowledge-base application; treat this as design intent, not existing code:

- **Stack**: Spring Boot 3 (Java, local toolchain is Java 17 / Maven 3.9), Vue 3 frontend, MySQL for business metadata, PostgreSQL + pgvector for vector storage.
- **Ingestion/retrieval pipeline**: document parsing (PDF/Word) → chunking → embeddings into pgvector (`EMBEDDING_PROVIDER`, `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`; `placeholder` is local-dev only and eval must reject/mark it); BM25 full-text retrieval (Lucene style); hybrid retrieval combining BM25 + dense vectors via RRF (Reciprocal Rank Fusion); optional Cross-encoder reranking (`RERANKER_URL`); answer generation via an LLM (`LLM_MODEL`, `LLM_BASE_URL` / `LLM_API_KEY`).
- **Evaluation** (`eval/`): compare retrieval strategies — BM25, vector, BM25+vector+RRF, and +RRF+Cross-encoder — using Hit Rate@K and MRR (top-20 recall/fusion cutoff, top-5 rerank cutoff).

## Conventions

- `.env` and `*.local` are gitignored; keep credentials out of tracked files.
- Local dev MySQL: connect as `root` with `MYSQL_PASSWORD` from `.env` (matches `docker-compose.yml`, which only sets `MYSQL_ROOT_PASSWORD`). `MYSQL_USER` in `.env.example` is `root` too — do not add new env vars for datasource config; reuse `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DB`, `MYSQL_USER`, `MYSQL_PASSWORD`.
- `scripts/run-backend.ps1` loads the 10 datasource variables (`DB_*`, `MYSQL_*`, all required non-empty) plus the 4 optional embedding variables (`EMBEDDING_PROVIDER`, `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`, may be empty for placeholder mode) and 1 optional reranker variable (`RERANKER_URL`, empty means rerank falls back to `HYBRID_RRF`) plus the optional LLM variables (`LLM_MODEL`, `LLM_BASE_URL`, `LLM_API_KEY`, empty means chat streaming is unavailable) from `.env`, injects them into the child process, never prints values, and removes them in `finally`.
- Directories are laid out by role: `backend/` (Spring Boot service), `frontend/` (Vue 3 app), `eval/` (retrieval benchmarks), `scripts/` (dev/ops helpers). Keep new code in the matching directory.

## Working rules for lightweight models (deepseek-flash)

- **Plan before edit**: For any multi-file change, list affected files, API/DB contracts, and risks first; wait for confirmation before editing.
- **Single source of truth**: Treat `docs/api-contract.md` and `docs/db-schema.sql` as authoritative. Never invent endpoints, table columns, or env var names.
- **Small vertical slices**: Implement one feature end-to-end (schema -> backend -> API -> frontend/eval) rather than dumping large cross-layer drafts.
- **Strict retrieval enums & telemetry**: Keep `VECTOR`, `BM25`, `HYBRID_RRF`, `HYBRID_RRF_RERANK` unchanged; log `recall_ms`, `rerank_ms`, `ttft_ms`, `total_ms`, and `parent_id`/`chunk_index` citations.
- **Verification required**: Report exact commands run and pass/fail results. Do not modify `eval/datasets/` ground truth or delete migrations without explicit approval.
- **Thesis integrity**: Keep code comments and docs clear and original; record experiment configs and seeds so tables/charts are reproducible.
