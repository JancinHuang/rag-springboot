@echo off
setlocal
rem Make sure Windows system tools (powershell.exe, timeout.exe, ...) are always resolvable,
rem even if PATH was reduced by the launching shell.
set "PATH=%SystemRoot%\System32;%SystemRoot%;%SystemRoot%\System32\WindowsPowerShell\v1.0;%PATH%"
cd /d "%~dp0"

set "PS_EXE=%SystemRoot%\System32\WindowsPowerShell\v1.0\powershell.exe"
if not exist "%PS_EXE%" set "PS_EXE=powershell.exe"

echo ============================================================
echo   Starting RAG Knowledge Base System (Ollama + Reranker +
echo   Backend + Frontend). Please wait until "[OK]" appears...
echo ============================================================
echo.

"%PS_EXE%" -NoProfile -ExecutionPolicy Bypass -File "%~dp0scripts\start-demo.ps1"
if errorlevel 1 (
  echo.
  echo [ERROR] Startup failed.
  echo Please check:
  echo   1. MySQL and PostgreSQL services are running
  echo   2. .env exists in the project root
  echo   3. Logs in %TEMP%\rag-springboot
  echo.
  pause
  exit /b 1
)

echo.
echo [OK] Services are ready. Opening admin console in the default browser...
start "" "http://127.0.0.1:5173/admin/dashboard"
echo.
echo This window will close in 5 seconds. Services keep running in the background.
timeout /t 5 /nobreak >nul
endlocal
