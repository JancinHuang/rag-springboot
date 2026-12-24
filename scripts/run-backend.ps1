# scripts/run-backend.ps1
# Loads ONLY the 10 datasource variables from <repo-root>/.env into this process
# as environment variables, then starts the backend with `mvn spring-boot:run`.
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
    if ($required -contains $key) { $loaded[$key] = $value }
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

    Push-Location $backend
    try {
        & $mvn.CommandPath spring-boot:run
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
