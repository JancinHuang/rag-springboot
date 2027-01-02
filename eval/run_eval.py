#!/usr/bin/env python
"""Retrieval evaluation runner for the RAG knowledge base.

Reads eval/datasets/*.jsonl, calls POST /api/v1/retrieval/search for every question in
every retrieval mode, computes Hit Rate@5 / Hit Rate@20 / MRR and mean latency, and writes
a reproducible run directory eval/results/<run-id>/ (config.json + results.jsonl).

Standard library only (json, urllib, hashlib, argparse). See docs/eval-spec.md.

Usage:
  python eval/run_eval.py --kb-id <kbId> [--dataset eval/datasets/esp32_qa.jsonl]
                         [--base-url http://127.0.0.1:8080] [--run-id 2026-12-25-001]
"""

import argparse
import hashlib
import json
import os
import statistics
import sys
import time
import urllib.error
import urllib.request
from datetime import datetime

MODES = ["VECTOR", "BM25", "HYBRID_RRF", "HYBRID_RRF_RERANK"]

TOP_K = 20
RERANK_TOP_N = 5
RRF_K = 60
SEED = 42
HIT_K_VALUES = (5, 20)

CHUNK = {"parentSize": 1000, "childSize": 300, "childOverlap": 50}
EMBEDDING_DIM = 1024


def read_env(path):
    """Read simple KEY=VALUE lines from .env (ignores comments and blanks)."""
    env = {}
    if not os.path.isfile(path):
        return env
    with open(path, encoding="utf-8") as fh:
        for line in fh:
            line = line.strip()
            if not line or line.startswith("#") or "=" not in line:
                continue
            key, value = line.split("=", 1)
            env[key.strip()] = value.strip().strip('"').strip("'")
    return env


def read_reranker_model(application_yml, env=None, provider="local"):
    """Resolve the reranker model the backend actually sends.

    Priority: RERANKER_MODEL from .env; then a literal app.reranker.model in
    application.yml; finally the provider default (local / dashscope). The yml value
    may be a ${RERANKER_MODEL:} placeholder, which is ignored in favour of the default.
    """
    env = env or {}
    env_model = (env.get("RERANKER_MODEL", "") or "").strip()
    if env_model:
        return env_model
    parsed = ""
    if os.path.isfile(application_yml):
        reranker_indent = None
        with open(application_yml, encoding="utf-8") as fh:
            for line in fh:
                stripped = line.strip()
                if not stripped or stripped.startswith("#"):
                    continue
                indent = len(line) - len(line.lstrip(" "))
                if stripped == "reranker:":
                    reranker_indent = indent
                    continue
                if reranker_indent is not None:
                    if indent <= reranker_indent:
                        reranker_indent = None
                        continue
                    if stripped.startswith("model:"):
                        parsed = stripped.split(":", 1)[1].strip().strip('"').strip("'")
                        break
    if parsed and "${" not in parsed:
        return parsed
    if provider == "dashscope":
        return "qwen3-rerank"
    if provider == "local":
        return "qllama/bge-reranker-v2-m3"
    return ""


def sha256_of(path):
    digest = hashlib.sha256()
    with open(path, "rb") as fh:
        for block in iter(lambda: fh.read(1 << 20), b""):
            digest.update(block)
    return digest.hexdigest()


def load_dataset(path):
    rows = []
    with open(path, encoding="utf-8") as fh:
        for line_no, line in enumerate(fh, 1):
            line = line.strip()
            if not line:
                continue
            record = json.loads(line)
            for required in ("id", "question", "groundTruth"):
                if required not in record:
                    raise ValueError("%s:%d missing field %r" % (path, line_no, required))
            if not record["groundTruth"]:
                raise ValueError("%s:%d has empty groundTruth" % (path, line_no))
            rows.append(record)
    return rows


def post_json(url, payload, timeout, token=None):
    data = json.dumps(payload, ensure_ascii=False).encode("utf-8")
    headers = {"Content-Type": "application/json; charset=utf-8"}
    if token:
        headers["Authorization"] = "Bearer " + token
    request = urllib.request.Request(url, data=data, headers=headers)
    with urllib.request.urlopen(request, timeout=timeout) as response:
        return json.loads(response.read().decode("utf-8"))


def login(base_url, username, password, timeout):
    """Logs in as the admin user and returns (token, user_info). Never prints the token."""
    response = post_json(base_url.rstrip("/") + "/api/v1/auth/login",
                         {"username": username, "password": password}, timeout)
    data = response.get("data") or {}
    token = data.get("token")
    if not token:
        raise RuntimeError("login response has no token")
    return token, data.get("user") or {}


def search(base_url, kb_id, question, mode, timeout, token):
    payload = {
        "kbId": kb_id,
        "query": question,
        "mode": mode,
        "topK": TOP_K,
        "rerankTopN": RERANK_TOP_N,
    }
    return post_json(base_url.rstrip("/") + "/api/v1/retrieval/search", payload, timeout, token)


def hit_keys(ground_truth):
    return {(str(item["parentId"]), int(item["chunkIndex"])) for item in ground_truth}


def evaluate_query(result_rows, ground_truth):
    """Return (first_hit_rank or 0, hit_at_5, hit_at_20) for one query/mode pair."""
    expected = hit_keys(ground_truth)
    first_hit_rank = 0
    for position, row in enumerate(result_rows, 1):
        key = (str(row.get("parentId")), int(row.get("chunkIndex", -1)))
        if key in expected:
            first_hit_rank = position
            break
    hit_at = {}
    for k in HIT_K_VALUES:
        hit_at[k] = any(
            (str(row.get("parentId")), int(row.get("chunkIndex", -1))) in expected
            for row in result_rows[:k]
        )
    return first_hit_rank, hit_at


def rerank_effective(result_rows):
    """True when at least one result came from the Cross-encoder (source=RERANK).

    HYBRID_RRF_RERANK silently falls back to HYBRID_RRF (source=HYBRID) on reranker
    timeout/auth/HTTP errors; a run where every query degraded must not be reported
    as a reranking result.
    """
    return any(str(row.get("source", "")).upper() == "RERANK" for row in result_rows)


def mean_or_none(values):
    return round(statistics.fmean(values), 2) if values else None


def main():
    parser = argparse.ArgumentParser(description="Retrieval evaluation runner")
    parser.add_argument("--kb-id", required=True, help="knowledge base id containing the corpus")
    parser.add_argument("--dataset", default=os.path.join("eval", "datasets", "esp32_qa.jsonl"))
    parser.add_argument("--base-url", default="http://127.0.0.1:8080")
    parser.add_argument("--run-id", default=None)
    parser.add_argument("--timeout", type=int, default=120)
    parser.add_argument("--repo-root", default=None)
    args = parser.parse_args()

    repo_root = args.repo_root or os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
    dataset_path = args.dataset if os.path.isabs(args.dataset) else os.path.join(repo_root, args.dataset)
    env = read_env(os.path.join(repo_root, ".env"))
    provider = env.get("EMBEDDING_PROVIDER", "") or "placeholder"
    model = env.get("EMBEDDING_MODEL", "")
    reranker_url = env.get("RERANKER_URL", "")
    reranker_provider = (env.get("RERANKER_PROVIDER", "") or "local").strip().lower() or "local"
    reranker_model = read_reranker_model(
        os.path.join(repo_root, "backend", "src", "main", "resources", "application.yml"),
        env=env, provider=reranker_provider)

    if provider == "placeholder":
        print("REFUSING TO RUN: EMBEDDING_PROVIDER=placeholder (vectors are synthetic).", file=sys.stderr)
        print("Set a real provider (openai/ollama) in .env first, per docs/eval-spec.md.", file=sys.stderr)
        return 2

    try:
        with urllib.request.urlopen(args.base_url.rstrip("/") + "/api/v1/health", timeout=args.timeout) as resp:
            health = json.loads(resp.read().decode("utf-8"))
    except Exception as exc:  # noqa: BLE001
        print("Backend is not reachable at %s: %s" % (args.base_url, exc), file=sys.stderr)
        return 2
    if health.get("data", {}).get("status") != "UP":
        print("Backend health is not UP: %s" % json.dumps(health, ensure_ascii=False), file=sys.stderr)
        return 2

    admin_username = (env.get("ADMIN_USERNAME", "") or "admin").strip()
    admin_password = env.get("ADMIN_PASSWORD", "")
    if not admin_password:
        print("REFUSING TO RUN: ADMIN_PASSWORD is empty in .env.", file=sys.stderr)
        print("Set ADMIN_USERNAME / ADMIN_PASSWORD so the runner can log in (search requires ADMIN).",
              file=sys.stderr)
        return 2
    try:
        token, user = login(args.base_url, admin_username, admin_password, args.timeout)
    except urllib.error.HTTPError as exc:
        body = exc.read().decode("utf-8", "replace")[:300]
        print("Admin login failed: HTTP %d: %s" % (exc.code, body), file=sys.stderr)
        return 2
    except Exception as exc:  # noqa: BLE001
        print("Admin login failed: %s" % exc, file=sys.stderr)
        return 2
    if str(user.get("role", "")).upper() != "ADMIN":
        print("Logged-in user is not an ADMIN: role=%s" % user.get("role"), file=sys.stderr)
        return 2

    dataset = load_dataset(dataset_path)
    dataset_hash = sha256_of(dataset_path)

    run_id = args.run_id or datetime.now().strftime("%Y-%m-%d-%H%M%S")
    out_dir = os.path.join(repo_root, "eval", "results", run_id)
    if os.path.isdir(out_dir):
        print("Run directory already exists, refusing to overwrite: %s" % out_dir, file=sys.stderr)
        return 2
    os.makedirs(out_dir)

    print("run-id: %s" % run_id)
    print("kb: %s" % args.kb_id)
    print("dataset: %s (%d questions, sha256=%s)" % (dataset_path, len(dataset), dataset_hash[:16]))
    print("embedding: provider=%s model=%s dim=%d" % (provider, model, EMBEDDING_DIM))
    print("auth: logged in as ADMIN user=%s" % user.get("username", admin_username))
    print("topK=%d rerankTopN=%d rrfK=%d seed=%d" % (TOP_K, RERANK_TOP_N, RRF_K, SEED))
    print()

    per_mode = {}
    detail_rows = []
    started = time.time()

    for mode in MODES:
        hit5 = 0
        hit20 = 0
        reciprocal_ranks = []
        recall_ms = []
        rerank_ms = []
        total_ms = []
        errors = 0
        rerank_effective_count = 0

        for record in dataset:
            try:
                response = search(args.base_url, args.kb_id, record["question"], mode, args.timeout, token)
            except urllib.error.HTTPError as exc:
                errors += 1
                body = exc.read().decode("utf-8", "replace")[:300]
                print("  [%s] %s HTTP %d: %s" % (mode, record["id"], exc.code, body))
                detail_rows.append({"id": record["id"], "mode": mode, "error": "HTTP %d" % exc.code})
                continue
            except Exception as exc:  # noqa: BLE001
                errors += 1
                print("  [%s] %s failed: %s" % (mode, record["id"], exc))
                detail_rows.append({"id": record["id"], "mode": mode, "error": str(exc)})
                continue

            data = response.get("data", {})
            rows = data.get("results", [])
            telemetry = data.get("telemetry", {})
            first_hit_rank, hit_at = evaluate_query(rows, record["groundTruth"])

            if hit_at[5]:
                hit5 += 1
            if hit_at[20]:
                hit20 += 1
            if rerank_effective(rows):
                rerank_effective_count += 1
            reciprocal_ranks.append(1.0 / first_hit_rank if first_hit_rank else 0.0)
            if telemetry.get("recall_ms") is not None:
                recall_ms.append(float(telemetry["recall_ms"]))
            if telemetry.get("rerank_ms") is not None:
                rerank_ms.append(float(telemetry["rerank_ms"]))
            if telemetry.get("total_ms") is not None:
                total_ms.append(float(telemetry["total_ms"]))

            detail_rows.append({
                "id": record["id"],
                "mode": mode,
                "returned": len(rows),
                "rerankApplied": rerank_effective(rows) if mode == "HYBRID_RRF_RERANK" else None,
                "firstHitRank": first_hit_rank,
                "hitAt5": hit_at[5],
                "hitAt20": hit_at[20],
                "returnedKeys": ["%s#%s" % (r.get("parentId"), r.get("chunkIndex")) for r in rows],
                "telemetry": telemetry,
            })

        evaluated = len(dataset) - errors
        degraded = (mode == "HYBRID_RRF_RERANK" and evaluated > 0
                    and rerank_effective_count < evaluated)
        per_mode[mode] = {
            "queries": len(dataset),
            "evaluated": evaluated,
            "errors": errors,
            "rerankAppliedQueries": rerank_effective_count if mode == "HYBRID_RRF_RERANK" else None,
            "rerankDegraded": degraded,
            "verified": not degraded,
            "hitRateAt5": round(hit5 / evaluated, 4) if evaluated else None,
            "hitRateAt20": round(hit20 / evaluated, 4) if evaluated else None,
            "mrr": round(statistics.fmean(reciprocal_ranks), 4) if reciprocal_ranks else None,
            "latency": {
                "meanRecallMs": mean_or_none(recall_ms),
                "meanRerankMs": mean_or_none(rerank_ms),
                "meanTotalMs": mean_or_none(total_ms),
            },
            "returnedCounts": sorted({row["returned"] for row in detail_rows
                                      if row["mode"] == mode and "returned" in row}),
        }
        print("[%s] done: Hit@5=%.4f Hit@20=%.4f MRR=%.4f errors=%d%s" % (
            mode,
            per_mode[mode]["hitRateAt5"] or 0.0,
            per_mode[mode]["hitRateAt20"] or 0.0,
            per_mode[mode]["mrr"] or 0.0,
            errors,
            _rerank_note(mode, rerank_effective_count, evaluated),
        ))

    elapsed = round(time.time() - started, 2)

    config = {
        "runId": run_id,
        "createdAt": datetime.now().isoformat(timespec="seconds"),
        "backendUrl": args.base_url,
        "kbId": args.kb_id,
        "auth": {
            "mode": "bearer",
            "user": user.get("username", admin_username),
        },
        "embeddingProvider": provider,
        "embeddingModel": model,
        "embeddingDim": EMBEDDING_DIM,
        "reranker": {
            "provider": reranker_provider,
            "url": reranker_url,
            "model": reranker_model,
            "configured": bool(reranker_url),
        },
        "rrfK": RRF_K,
        "topK": TOP_K,
        "rerankTopN": RERANK_TOP_N,
        "seed": SEED,
        "chunk": CHUNK,
        "dataset": {
            "path": os.path.relpath(dataset_path, repo_root).replace("\\", "/"),
            "questions": len(dataset),
            "sha256": dataset_hash,
        },
        "metrics": per_mode,
        "verified": all(m["verified"] for m in per_mode.values()),
        "notes": [
            "Hit requires an exact (parentId, chunkIndex) match against a ground-truth entry.",
            "MRR uses the first relevant result within the returned list (top-20 request).",
            "HYBRID_RRF_RERANK normally returns at most rerankTopN=5 rows.",
            "verified=false means a mode silently degraded (e.g. reranker auth/timeout): not valid for the thesis.",
            "Placeholder embeddings would invalidate this run; the runner refuses to start in that mode.",
            "Search calls require an ADMIN bearer token: the runner logs in with ADMIN_USERNAME/ADMIN_PASSWORD from .env.",
        ],
        "wallClockSeconds": elapsed,
    }

    with open(os.path.join(out_dir, "config.json"), "w", encoding="utf-8") as fh:
        json.dump(config, fh, ensure_ascii=False, indent=2)
        fh.write("\n")
    with open(os.path.join(out_dir, "results.jsonl"), "w", encoding="utf-8") as fh:
        for row in detail_rows:
            fh.write(json.dumps(row, ensure_ascii=False) + "\n")

    print()
    print("| mode | HitRate@5 | HitRate@20 | MRR | mean recall_ms | mean rerank_ms | mean total_ms |")
    print("|---|---|---|---|---|---|---|")
    for mode in MODES:
        m = per_mode[mode]
        print("| %s | %s | %s | %s | %s | %s | %s |" % (
            mode,
            fmt(m["hitRateAt5"]),
            fmt(m["hitRateAt20"]),
            fmt(m["mrr"]),
            fmt(m["latency"]["meanRecallMs"]),
            fmt(m["latency"]["meanRerankMs"]),
            fmt(m["latency"]["meanTotalMs"]),
        ))
    print()
    print("written: %s" % os.path.relpath(out_dir, repo_root).replace("\\", "/"))
    return 0 if all(per_mode[m]["errors"] == 0 for m in MODES) else 1


def _rerank_note(mode, applied, evaluated):
    """Annotate the HYBRID_RRF_RERANK summary line; only flag it when it actually degraded."""
    if mode != "HYBRID_RRF_RERANK":
        return ""
    if evaluated and applied == evaluated:
        return " RERANK-OK(%d/%d applied)" % (applied, evaluated)
    return " RERANK-DEGRADED(%d/%d applied)" % (applied, evaluated)


def fmt(value):
    if value is None:
        return "-"
    if isinstance(value, float):
        return "%.4f" % value if abs(value) < 10 else "%.2f" % value
    return str(value)


if __name__ == "__main__":
    try:
        sys.stdout.reconfigure(encoding="utf-8")
    except Exception:  # noqa: BLE001
        pass
    sys.exit(main())
