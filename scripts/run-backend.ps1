# scripts/run-backend.ps1
# Loads the 10 datasource variables (required) plus the 4 embedding variables, the reranker
# variables (RERANKER_URL, RERANKER_PROVIDER, RERANKER_API_KEY, RERANKER_MODEL), the LLM
# variables (LLM_MODEL, LLM_BASE_URL, LLM_API_KEY) and the auth variables (JWT_SECRET,
# JWT_EXPIRATION, ADMIN_USERNAME, ADMIN_PASSWORD; optional here, but the backend fails
# startup when JWT_SECRET is missing/invalid) from <repo-root>/.env into this process as
# environment variables, then starts the backend with `mvn spring-boot:run`.
# Never prints secret values and never stores them in the script.
[CmdletBinding()]
param()

$ErrorActionPreference = 'Stop'

# Repo root is the parent of scripts/
$repoRoot = Split-Path -Parent $PSScriptRoot
$envFile  = Join-Path $repoRoot '.env'
$backend  = Join-Path $repoRoot 'backend'

$required = @(
    'DB_HOST', 'DB_PORT', 'DB_NAME', 'DB_USER', 'DB_PASSWORD',
    'MYSQL_HOST', 'MYSQL_PORT', 'MYSQL_DB', 'MYSQL_USER', 'MYSQL_PASSWORD'
)

$embedding = @(
    'EMBEDDING_PROVIDER', 'EMBEDDING_BASE_URL', 'EMBEDDING_API_KEY', 'EMBEDDING_MODEL'
)

# Optional reranker settings (provider local/openai/dashscope, endpoint, key, model);
# empty/unset RERANKER_URL means rerank requests fall back to HYBRID_RRF.
$reranker = @('RERANKER_URL', 'RERANKER_PROVIDER', 'RERANKER_API_KEY', 'RERANKER_MODEL')

# Optional chat LLM settings; empty/unset means chat streaming is unavailable.
$llm = @('LLM_MODEL', 'LLM_BASE_URL', 'LLM_API_KEY')

# Auth settings: JWT_SECRET is required by the backend (it fails fast when missing/invalid);
# ADMIN_PASSWORD empty skips initial-admin bootstrap; JWT_EXPIRATION defaults to 30m.
$auth = @('JWT_SECRET', 'JWT_EXPIRATION', 'ADMIN_USERNAME', 'ADMIN_PASSWORD')

$optional = $embedding + $reranker + $llm + $auth
$allowed = $required + $optional

if (-not (Test-Path -LiteralPath $envFile -PathType Leaf)) {
    Write-Error "Missing $envFile. Copy .env.example to .env and fill in the datasource values first."
    exit 1
}

$loaded = @{}
foreach ($line in Get-Content -LiteralPath $envFile) {
    $trimmed = $line.Trim()
    if ($trimmed -eq '' -or $trimmed.StartsWith('#')) { continue }
    $eq = $trimmed.IndexOf('=')
    if ($eq -lt 1) { continue }
    $key   = $trimmed.Substring(0, $eq).Trim()
    $value = $trimmed.Substring($eq + 1).Trim()
    if ($value.Length -ge 2 -and
        (($value.StartsWith('"') -and $value.EndsWith('"')) -or
         ($value.StartsWith("'") -and $value.EndsWith("'")))) {
        $value = $value.Substring(1, $value.Length - 2)
    }
    if ($allowed -contains $key) { $loaded[$key] = $value }
}

# Refuse to start when any datasource variable is missing or empty.
$missing = @($required | Where-Object {
    (-not $loaded.ContainsKey($_)) -or [string]::IsNullOrWhiteSpace($loaded[$_])
})
if ($missing.Count -gt 0) {
    Write-Error ("Missing or empty required datasource variable(s) in .env: " + ($missing -join ', '))
    exit 1
}

$mvn = Get-Command mvn -ErrorAction SilentlyContinue
if (-not $mvn) {
    Write-Error "mvn not found on PATH (Maven 3.9 is required)."
    exit 1
}

$injected = @()
$exitCode = 0
try {
    foreach ($key in $required) {
        Set-Item -Path "Env:$key" -Value $loaded[$key]
        $injected += $key
    }
    Write-Host ("Loaded {0} datasource variable(s) from .env: {1}" -f $required.Count, ($required -join ', '))

    # Embedding and reranker variables are optional and may be empty: inject only non-empty values.
    $optionalLoaded = @()
    foreach ($key in $optional) {
        if ($loaded.ContainsKey($key) -and -not [string]::IsNullOrWhiteSpace($loaded[$key])) {
            Set-Item -Path "Env:$key" -Value $loaded[$key]
            $injected += $key
            $optionalLoaded += $key
        }
    }
    if ($optionalLoaded.Count -gt 0) {
        Write-Host ("Loaded {0} optional variable(s) from .env: {1}" -f $optionalLoaded.Count, ($optionalLoaded -join ', '))
    } else {
        Write-Host "No embedding/reranker variables set in .env (placeholder and HYBRID_RRF fallback apply)"
    }

    Push-Location $backend
    try {
        & mvn spring-boot:run
        $exitCode = $LASTEXITCODE
    } finally {
        Pop-Location
    }
} finally {
    # Remove injected variables from this process; the already-started mvn child inherited them.
    foreach ($key in $injected) {
        Remove-Item -Path "Env:$key" -ErrorAction SilentlyContinue
    }
}
exit $exitCode
