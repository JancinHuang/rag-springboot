# scripts/start-demo.ps1
# One-command local demo bootstrap for Windows:
#   1. Ollama (11434)              - starts `ollama serve` if not listening (skipped when
#                                    EMBEDDING_PROVIDER=openai, i.e. cloud embeddings)
#   2. tiebreak reranker (11435)   - starts tiebreak with the Ollama GGUF model if not listening
#                                    (skipped when RERANKER_PROVIDER is cloud: dashscope/openai)
#   3. backend (8080)              - runs scripts/run-backend.ps1 (loads .env, mvn spring-boot:run)
#   4. frontend (5173)             - runs `npm run dev` in frontend/
#   5. polls /api/v1/health until databases + local dependencies are ready
# Never prints .env secrets (run-backend.ps1 loads them internally).
[CmdletBinding()]
param(
    [string]$RerankerModel = 'qllama/bge-reranker-v2-m3',
    [string]$TiebreakPath = 'D:\Program Files\Python\Python313\Scripts\tiebreak.exe',
    [int]$StartupTimeoutSeconds = 120,
    [switch]$SkipFrontend,
    [switch]$SkipReranker
)

$ErrorActionPreference = 'Stop'
$repoRoot = Split-Path -Parent $PSScriptRoot
$frontend = Join-Path $repoRoot 'frontend'
$logDir = Join-Path $env:TEMP 'rag-springboot'
New-Item -ItemType Directory -Force -Path $logDir | Out-Null

function Test-Port {
    param([int]$Port)
    try {
        return [bool](Get-NetTCPConnection -LocalPort $Port -State Listen -ErrorAction SilentlyContinue | Select-Object -First 1)
    } catch {
        return $false
    }
}

function Wait-Port {
    param([int]$Port, [int]$TimeoutSeconds, [string]$Name)
    $deadline = (Get-Date).AddSeconds($TimeoutSeconds)
    while ((Get-Date) -lt $deadline) {
        if (Test-Port -Port $Port) { return $true }
        Start-Sleep -Milliseconds 500
    }
    Write-Host ("[WARN] {0} (port {1}) is not listening after {2}s" -f $Name, $Port, $TimeoutSeconds)
    return $false
}

function Get-EnvValue {
    param([string]$Key)
    # Reads one non-secret key from <repo-root>/.env (used only for provider switches).
    $envFile = Join-Path $repoRoot '.env'
    if (-not (Test-Path -LiteralPath $envFile -PathType Leaf)) { return '' }
    foreach ($line in Get-Content -LiteralPath $envFile) {
        $trimmed = $line.Trim()
        if ($trimmed -eq '' -or $trimmed.StartsWith('#')) { continue }
        $eq = $trimmed.IndexOf('=')
        if ($eq -lt 1) { continue }
        if ($trimmed.Substring(0, $eq).Trim() -eq $Key) {
            $value = $trimmed.Substring($eq + 1).Trim().Trim('"').Trim("'")
            return $value
        }
    }
    return ''
}

$embeddingProvider = (Get-EnvValue 'EMBEDDING_PROVIDER').ToLowerInvariant()
$rerankerProvider = (Get-EnvValue 'RERANKER_PROVIDER').ToLowerInvariant()
if ($rerankerProvider -eq '') { $rerankerProvider = 'local' }

function Get-BackendHealth {
    $raw = & curl.exe --noproxy '*' -s --max-time 3 'http://127.0.0.1:8080/api/v1/health' 2>$null
    if (-not $raw) { return $null }
    try { return ($raw | ConvertFrom-Json).data } catch { return $null }
}

# 1. Ollama (embedding bge-m3) - not needed when embeddings come from a cloud API
if ($embeddingProvider -eq 'openai') {
    Write-Host ("[skip] Ollama (EMBEDDING_PROVIDER={0}, cloud embedding API)" -f $embeddingProvider)
} elseif (-not (Test-Port -Port 11434)) {
    Write-Host '[start] Ollama (11434) ...'
    try {
        Start-Process -FilePath 'ollama' -ArgumentList 'serve' -WindowStyle Hidden -ErrorAction Stop | Out-Null
        Wait-Port -Port 11434 -TimeoutSeconds 20 -Name 'Ollama' | Out-Null
    } catch {
        Write-Host '[WARN] Could not start Ollama automatically; start the Ollama app (or `ollama serve`) first.'
    }
} else {
    Write-Host '[ok] Ollama (11434) already running'
}

# 2. tiebreak reranker (Ollama GGUF model via --ollama) - not needed for cloud rerankers
if ($SkipReranker) {
    Write-Host '[skip] Reranker'
} elseif ($rerankerProvider -ne 'local') {
    Write-Host ("[skip] tiebreak Reranker (RERANKER_PROVIDER={0}, cloud reranker API)" -f $rerankerProvider)
} elseif (Test-Port -Port 11435) {
    Write-Host '[ok] Reranker (11435) already running'
} elseif (-not (Test-Path -LiteralPath $TiebreakPath)) {
    Write-Host ("[WARN] tiebreak not found at {0}; rerank mode will degrade to HYBRID_RRF" -f $TiebreakPath)
} else {
    Write-Host ("[start] Reranker (11435), model={0} ..." -f $RerankerModel)
    $tieOut = Join-Path $logDir 'tiebreak.out.log'
    $tieErr = Join-Path $logDir 'tiebreak.err.log'
    Start-Process -FilePath $TiebreakPath `
        -ArgumentList @('serve', '--model', $RerankerModel, '--host', '127.0.0.1', '--port', '11435', '--ollama') `
        -WindowStyle Hidden -RedirectStandardOutput $tieOut -RedirectStandardError $tieErr | Out-Null
    Wait-Port -Port 11435 -TimeoutSeconds 30 -Name 'Reranker' | Out-Null
}

# 3. Backend (Spring Boot)
if (-not (Test-Port -Port 8080)) {
    Write-Host '[start] Backend (8080) via scripts/run-backend.ps1 ...'
    $beOut = Join-Path $logDir 'backend.out.log'
    $beErr = Join-Path $logDir 'backend.err.log'
    Start-Process -FilePath 'powershell.exe' `
        -ArgumentList @('-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', (Join-Path $PSScriptRoot 'run-backend.ps1')) `
        -WorkingDirectory $repoRoot -WindowStyle Hidden -RedirectStandardOutput $beOut -RedirectStandardError $beErr | Out-Null
    if (-not (Wait-Port -Port 8080 -TimeoutSeconds $StartupTimeoutSeconds -Name 'Backend')) {
        Write-Host ("[WARN] Backend logs: {0} / {1}" -f $beOut, $beErr)
        exit 1
    }
} else {
    Write-Host '[ok] Backend (8080) already running'
}

# 4. Frontend (Vite dev server)
if ($SkipFrontend) {
    Write-Host '[skip] Frontend'
} elseif (Test-Port -Port 5173) {
    Write-Host '[ok] Frontend (5173) already running'
} else {
    $npm = Get-Command 'npm.cmd' -ErrorAction SilentlyContinue
    if ($npm) {
        Write-Host '[start] Frontend (5173) via npm run dev ...'
        $feOut = Join-Path $logDir 'frontend.out.log'
        $feErr = Join-Path $logDir 'frontend.err.log'
        Start-Process -FilePath $npm.Source -ArgumentList @('run', 'dev') -WorkingDirectory $frontend `
            -WindowStyle Hidden -RedirectStandardOutput $feOut -RedirectStandardError $feErr | Out-Null
        Wait-Port -Port 5173 -TimeoutSeconds 60 -Name 'Frontend' | Out-Null
    } else {
        Write-Host '[WARN] npm.cmd not found on PATH; start the frontend manually (cd frontend; npm run dev)'
    }
}

# 5. Poll health until DBs and local dependencies are ready (no DOWN statuses)
Write-Host '[check] waiting for /api/v1/health ...'
$deadline = (Get-Date).AddSeconds($StartupTimeoutSeconds)
$health = $null
$ready = $false
while ((Get-Date) -lt $deadline) {
    $health = Get-BackendHealth
    if ($health) {
        $statuses = @(
            [string]$health.mysql.status,
            [string]$health.postgres.status,
            [string]$health.embedding.status,
            [string]$health.reranker.status
        )
        if (($health.status -eq 'UP') -and ($statuses -notcontains 'DOWN')) {
            $ready = $true
            break
        }
    }
    Start-Sleep -Seconds 1
}

if (-not $health) {
    Write-Host '[WARN] Could not read /api/v1/health; see backend logs in ' $logDir
    exit 1
}

Write-Host ("[health] status={0} mysql={1} postgres={2} llm={3}({4}) embedding={5}({6}) reranker={7}({8})" -f `
    $health.status, $health.mysql.status, $health.postgres.status, `
    $health.llm.status, $health.llm.configured, `
    $health.embedding.status, $health.embedding.provider, `
    $health.reranker.status, $health.reranker.configured)
$warnings = @($health.warnings) | Where-Object { $_ }
foreach ($warning in $warnings) {
    Write-Host ("[WARN] {0}" -f $warning)
}

if ($ready) {
    Write-Host ''
    Write-Host '[OK] 环境就绪:'
    Write-Host '     管理端: http://127.0.0.1:5173/admin/dashboard'
    Write-Host '     对话端: http://127.0.0.1:5173/chat'
    Write-Host ("     日志目录: {0}" -f $logDir)
    exit 0
}

Write-Host '[WARN] Health is not fully ready (a configured dependency is DOWN). See warnings above.'
exit 1
