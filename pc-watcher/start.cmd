@echo off
rem ASCII only: cmd.exe misreads batch files that contain UTF-8 text.
title Threads Watcher
cd /d "%~dp0"
if not exist node_modules (
  echo First run: installing packages...
  call npm install --no-fund --no-audit || goto :err
  call npx playwright install chromium || goto :err
)
echo Starting Threads Watcher. Dashboard: http://127.0.0.1:8787  (close this window to stop)
node src\index.js
echo.
echo Threads Watcher stopped.
pause
goto :eof
:err
echo Install failed. Make sure Node.js 20 or newer is installed.
pause
