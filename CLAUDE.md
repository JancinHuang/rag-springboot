# CLAUDE.md

This file provides guidance to Claude Code (claude.ai/code) when working with code in this repository.

## Repository state

This repository's main branch is now a portfolio-oriented secondary development branch. The graduation-thesis branch preserves the frozen thesis version. New features and refactoring are allowed on main, including authentication, multi-user support, and data-access-layer improvements. The original wrap-up constraints no longer apply to main.

- `backend/` — Spring Boot 3.4.4 / Java 17 / Maven service: JWT authentication and two roles (`USER`/`ADMIN`) via Spring Security 6 (`SecurityFilterChain`, HS256 jjwt, BCrypt; initial ADMIN bootstrapped from `ADMIN_USERNAME`/`ADMIN_PASSWORD`; admin user management `/api/v1/admin/users`; per-user conversation ownership; `USER` audit entries), knowledge-base and document CRUD, PDF/DOCX ingest with parent/child chunking and pgvector embeddings, four retrieval modes (`VECTOR`, `BM25`, `HYBRID_RRF`, `HYBRID_RRF_RERANK`) with RRF and cross-encoder rerank, SSE chat streaming (query rewrite, suggested questions, answer feedback), admin APIs (dashboard, retrieval logs, retrieval debug, sample questions, feedback review, audit logs, system settings, health). MySQL single-table repositories use MyBatis-Plus 3.5.7 (BaseMapper/Wrapper + annotated SQL, single MySQL SqlSessionFactory + pagination interceptor); PostgreSQL/pgvector, dashboard, retrieval logs and feedback review remain JdbcTemplate. JUnit 5 + Mockito tests under `src/test` (30 test classes, 218 cases).
- `frontend/` — Vue 3 + TypeScript + Vite 7 + TDesign + Pinia app with an admin console (`/admin/*`: dashboard, knowledge bases, documents, retrieval logs, retrieval debug, sample questions, feedback, audit logs, system settings) and a chat UI (`/chat/*`: SSE streaming, conversation history, PDF source preview, feedback, suggested questions).
- `eval/` — retrieval benchmark runner (`run_eval.py`), ground-truth dataset (`datasets/esp32_qa.jsonl`), eval corpus (`esp32_datasheet_cn.pdf`) and committed results (`results/<run-id>/config.json` + metrics).
- `scripts/` — local Windows helpers: `run-backend.ps1` (loads `.env` and starts the backend), `start-demo.ps1` (starts Ollama, reranker, backend, frontend and waits for health).
- `e2e/` — `smoke.mjs` headless-Chrome smoke test over the admin pages and chat welcome screen.
- `docs/` — authoritative contracts and design docs:
  - `docs/api-contract.md` — endpoints, retrieval modes, telemetry fields
  - `docs/db-schema.sql` — authoritative MySQL (`rag_meta`) + PostgreSQL/pgvector (`rag_kb`) schema; `docs/db-schema-mysql.sql` / `docs/db-schema-pg.sql` are the per-database split copies mounted into `docker-entrypoint-initdb.d` (keep in sync)
  - `docs/architecture.md` — architecture, data flows, degradation and deletion rules
  - `docs/eval-spec.md` — retrieval experiment configs, dataset format, metrics
  - `docs/testing.md` — test strategy and recorded unit/API/UI/eval results
  - `docs/migrations/` — incremental migrations for existing databases (`001`–`004`)
- `docker-compose.yml` — full Docker + Nginx deployment stack (no-GPU server): `mysql:8.0` (`rag-mysql`, `TZ=Asia/Shanghai`, `--default-time-zone=+08:00`, initialized from `docs/db-schema-mysql.sql`), `pgvector/pgvector:pg17` (`rag-pgvector`, `TZ=Asia/Shanghai`, initialized from `docs/db-schema-pg.sql`), `backend` (`build: ./backend`, server-side Maven → Temurin 17 JRE, `DB_HOST=postgres` / `MYSQL_HOST=mysql`, cloud `EMBEDDING_PROVIDER=openai` + `RERANKER_PROVIDER=dashscope` + `LLM_*` injected from `.env`, `TZ=Asia/Shanghai`, `backend_data` volume at `/app/data` for uploads + BM25 index) and `frontend` (`build: ./frontend`, Node 22 build → `nginx:1.27-alpine`, `frontend/nginx.conf` static + `/api` proxy with SSE buffering off, the only published port `${HTTP_PORT:-80}:80`). Volumes: `mysql_data`, `pg_data`, `backend_data`. Local dev still runs MySQL/PostgreSQL natively via `scripts/*.ps1`; `.env.example` documents both modes.

Key commands: `cd backend && mvn test`, `cd frontend && npm run build`, `node e2e/smoke.mjs` (requires backend 8080 + frontend 5173 running, plus `ADMIN_USERNAME`/`ADMIN_PASSWORD` in `.env`), and `python eval/run_eval.py --kb-id <id> --dataset eval/datasets/esp32_qa.jsonl` (logs in as admin first; `/api/v1/retrieval/search` is ADMIN-only).

## Local infrastructure

Local development runs MySQL and PostgreSQL natively (the `scripts/*.ps1` helpers). The repo-root `docker-compose.yml` is the **full deployment stack** for a no-GPU server (mysql / postgres / backend / frontend); see README "Docker + Nginx 部署（无 GPU 服务器）". Docker Compose reads `.env` from the repo root for variable substitution (copy `.env.example` to `.env` and fill in secrets):

```bash
docker compose up -d --build
docker compose ps
docker compose down      # add -v to also delete the data volumes (re-runs the init SQL)
```

Services defined in `docker-compose.yml`:

| Service  | Image / build                       | Host port        | Default DB | Purpose                          |
|----------|-------------------------------------|------------------|------------|----------------------------------|
| mysql    | `mysql:8.0`                         | not published    | `rag_meta` | Relational metadata; init from `docs/db-schema-mysql.sql` |
| postgres | `pgvector/pgvector:pg17`            | not published    | `rag_kb`   | Vector store; init from `docs/db-schema-pg.sql` |
| backend  | `build: ./backend` (Maven → JRE 17) | not published    | —          | Spring Boot API with cloud provider env vars |
| frontend | `build: ./frontend` (Node → nginx)  | `${HTTP_PORT:-80}:80` | —     | Static SPA + `/api` reverse proxy (SSE buffering off) |

Volumes: `mysql_data`, `pg_data`, `backend_data` (uploads + BM25 index). Only the frontend port is exposed; the browser calls same-origin `/api/...` which nginx proxies to `backend:8080`.

**MySQL timezone caveat**: MySQL `DATETIME` columns store wall-clock time in the MySQL session's timezone, and the JDBC URL intentionally has no `serverTimezone` parameter; the driver interprets those values in the JVM's default timezone. On Windows the local MySQL server and the JVM are both UTC+8, so they match. The `mysql:8.0` container defaults to UTC, so `docker-compose.yml` sets `TZ=Asia/Shanghai` + `--default-time-zone=+08:00` on mysql **and** `TZ=Asia/Shanghai` on the backend container (the JVM must also be UTC+8, otherwise timestamps still read back 8 hours off).

Both services expose healthchecks and named volumes (`pgdata`, `mysqldata`). Connection settings are driven by `DB_*` / `MYSQL_*` env vars in `.env.example`; embedding/reranker/LLM settings (`EMBEDDING_PROVIDER`, `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`, `LLM_MODEL`, `LLM_API_KEY`, `LLM_BASE_URL`, `RERANKER_PROVIDER`, `RERANKER_URL`, `RERANKER_API_KEY`, `RERANKER_MODEL`) are also passed through environment variables, not committed.

## Planned architecture (from `docs/`)

The design documents describe a Java-based RAG knowledge-base application; treat this as design intent, not existing code:

- **Stack**: Spring Boot 3 (Java, local toolchain is Java 17 / Maven 3.9), Vue 3 frontend, MySQL for business metadata, PostgreSQL + pgvector for vector storage.
- **Ingestion/retrieval pipeline**: document parsing (PDF/Word) → chunking → embeddings into pgvector (`EMBEDDING_PROVIDER`, `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`; `placeholder` is local-dev only and eval must reject/mark it); BM25 full-text retrieval (Lucene style); hybrid retrieval combining BM25 + dense vectors via RRF (Reciprocal Rank Fusion); optional Cross-encoder reranking (`RERANKER_URL`); answer generation via an LLM (`LLM_MODEL`, `LLM_BASE_URL` / `LLM_API_KEY`).
- **Evaluation** (`eval/`): compare retrieval strategies — BM25, vector, BM25+vector+RRF, and +RRF+Cross-encoder — using Hit Rate@K and MRR (top-20 recall/fusion cutoff, top-5 rerank cutoff).

## Conventions

- `.env` and `*.local` are gitignored; keep credentials out of tracked files.
- Local dev MySQL: connect as `root` with `MYSQL_PASSWORD` from `.env` (matches `docker-compose.yml`, which only sets `MYSQL_ROOT_PASSWORD`). `MYSQL_USER` in `.env.example` is `root` too — do not add new env vars for datasource config; reuse `MYSQL_HOST`, `MYSQL_PORT`, `MYSQL_DB`, `MYSQL_USER`, `MYSQL_PASSWORD`.
- `scripts/run-backend.ps1` loads the 10 datasource variables (`DB_*`, `MYSQL_*`, all required non-empty) plus the 4 optional embedding variables (`EMBEDDING_PROVIDER`, `EMBEDDING_BASE_URL`, `EMBEDDING_API_KEY`, `EMBEDDING_MODEL`, may be empty for placeholder mode) and 4 optional reranker variables (`RERANKER_PROVIDER` local/dashscope/openai, `RERANKER_URL`, `RERANKER_API_KEY` falling back to `EMBEDDING_API_KEY`, `RERANKER_MODEL`; empty `RERANKER_URL` means rerank falls back to `HYBRID_RRF`) plus the optional LLM variables (`LLM_MODEL`, `LLM_BASE_URL`, `LLM_API_KEY`, empty means chat streaming is unavailable) plus the auth variables (`JWT_SECRET`, `JWT_EXPIRATION`, `ADMIN_USERNAME`, `ADMIN_PASSWORD`; the backend fails startup when `JWT_SECRET` is missing/invalid, and skips initial-admin creation with a warning when `ADMIN_PASSWORD` is empty) from `.env`, injects them into the child process, never prints values, and removes them in `finally`.
- Auth conventions: JWT is HS256 with `iss=rag-kb` and claims `sub`/`username`/`role`/`jti`/`iat`/`exp`, default lifetime 30m (`JWT_EXPIRATION`); `JWT_SECRET` is required (base64, >=32 bytes, no dev default); `JwtAuthenticationFilter` performs no per-request DB lookup, so disable/role-change/password-reset take effect on the next login and old tokens stay valid until `exp` (documented in `docs/architecture.md` §7); `token_version` is reserved and not checked. Never log or return passwords, hashes or tokens. Conversation APIs are always scoped to the current user (ADMIN has no bypass; others return 404). Security errors use the `ApiResponse` envelope with 401 + `WWW-Authenticate`. Role matrix lives in `docs/api-contract.md`.
- Data access: MySQL `rag_meta` single-table repositories use MyBatis-Plus (BaseMapper/LambdaQueryWrapper/Page plus annotated `@Select`/`@Update` where exact SQL semantics matter, e.g. conditional status UPDATEs, `FOR UPDATE`, JOIN/aggregate reads); `PgChunkRepository`, `DashboardRepository`, `RetrievalLogRepository` and `FeedbackRepository` stay on JdbcTemplate; no MyBatis XML mappers; keep `DataSourceConfig` unchanged, and any future PostgreSQL `SqlSessionFactory` must carry its own `MybatisPlusInterceptor(DbType.POSTGRE_SQL)` (pagination plugin is per SqlSessionFactory, never shared across data sources).
- Async & concurrency convention: `SecurityContextHolder` does not propagate to executor threads — `@Async`/executor paths must receive identity as method arguments (`ChatService.stream(request, userId)`) and async audit callers must use `AuditLogService.recordAs(operator, ...)`. New asynchronous tasks must use a dedicated thread pool and must not share `chatExecutor` (or `ingestExecutor`); high-concurrency changes (virtual threads/WebFlux) are a separate slice and are not mixed into other work.
- Directories are laid out by role: `backend/` (Spring Boot service), `frontend/` (Vue 3 app), `eval/` (retrieval benchmarks), `scripts/` (dev/ops helpers). Keep new code in the matching directory.

## Working rules for lightweight models (deepseek-flash)

- **Plan before edit**: For any multi-file change, list affected files, API/DB contracts, and risks first; wait for confirmation before editing.
- **Single source of truth**: Treat `docs/api-contract.md` and `docs/db-schema.sql` as authoritative. Never invent endpoints, table columns, or env var names.
- **Small vertical slices**: Implement one feature end-to-end (schema -> backend -> API -> frontend/eval) rather than dumping large cross-layer drafts.
- **Strict retrieval enums & telemetry**: Keep `VECTOR`, `BM25`, `HYBRID_RRF`, `HYBRID_RRF_RERANK` unchanged; log `recall_ms`, `rerank_ms`, `ttft_ms`, `total_ms`, and `parent_id`/`chunk_index` citations.
- **Verification required**: Report exact commands run and pass/fail results. Do not modify `eval/datasets/` ground truth or delete migrations without explicit approval.
- **Thesis integrity**: Keep code comments and docs clear and original; record experiment configs and seeds so tables/charts are reproducible.
