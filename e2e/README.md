# E2E / smoke tests

## Prerequisites

Start everything with one command (Ollama, tiebreak reranker, backend, frontend):

```powershell
powershell -ExecutionPolicy Bypass -File scripts/start-demo.ps1
```

The script waits until `/api/v1/health` reports databases `UP` and no `DOWN` dependencies, then prints the URLs.

The backend requires the auth variables in the repo-root `.env`: `JWT_SECRET` (base64, >=32 bytes) and `ADMIN_USERNAME`/`ADMIN_PASSWORD` (initial ADMIN created on startup; `ADMIN_PASSWORD` empty skips bootstrap with a warning). Existing databases also need `docs/migrations/005_add_user_and_session_owner.sql` applied once.

## UI smoke test

With the backend (`8080`) and frontend (`5173`) running, plus Chrome installed at `C:/Program Files/Google/Chrome/Application/chrome.exe`:

```powershell
node e2e/smoke.mjs
```

It reads `ADMIN_USERNAME` / `ADMIN_PASSWORD` from the repo-root `.env` (or process env), first logs in through the `/login` page (this case is never skipped; if headless UI login is unstable an API login fallback lets the remaining cases continue, but the login-page failure is still reported), then visits each admin page and the chat welcome screen in headless Chrome via the DevTools protocol and checks that the route renders its key content with no runtime exceptions:

- `/login` UI login → `/admin/dashboard`
- `/` → `/admin/dashboard` (KPI cards)
- `/admin/knowledge-bases`, `/admin/users`, `/admin/retrieval-logs`, `/admin/retrieval`
- `/admin/sample-questions`, `/admin/feedback`, `/admin/audit-logs`, `/admin/settings`
- `/admin/conversations` → redirect to `/admin/knowledge-bases`
- `/chat` welcome screen

Set `FRONTEND_URL` to override the default `http://127.0.0.1:5173`.

## Backend unit tests

```powershell
cd backend
mvn test
```

## Retrieval evaluation

The evaluation KB must contain only the dataset corpus (`esp32_qa.jsonl` → `esp32_datasheet_cn.pdf`), the local embedding/reranker services must be up, and `.env` must contain `ADMIN_USERNAME` / `ADMIN_PASSWORD`. The runner logs in as ADMIN first because `/api/v1/retrieval/search` is ADMIN-only:

```powershell
python eval/run_eval.py --kb-id <EVAL_KB_ID> --dataset eval/datasets/esp32_qa.jsonl
```

Expected metrics for the committed run (`eval/results/2026-12-25-003/`):

| Mode | HitRate@5 | HitRate@20 | MRR |
|---|---|---|---|
| VECTOR | 0.85 | 0.90 | 0.6937 |
| BM25 | 0.95 | 1.00 | 0.8014 |
| HYBRID_RRF | 0.90 | 1.00 | 0.8151 |
| HYBRID_RRF_RERANK | 0.95 | 0.95 | 0.9250 |
