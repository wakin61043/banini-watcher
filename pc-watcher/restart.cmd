@echo off
rem ASCII only: cmd.exe misreads batch files that contain UTF-8 text.
setlocal EnableDelayedExpansion
title Threads Watcher
cd /d "%~dp0"

set "PORT=8787"
set "KILLED=0"

echo Checking port %PORT%...
for /f "tokens=1,2,3,4,5" %%a in ('netstat -ano ^| findstr ":%PORT% "') do (
  if /i "%%a"=="TCP" if /i "%%d"=="LISTENING" (
    set "LOCAL=%%b"
    if "!LOCAL:~-5!"==":%PORT%" (
      if not "%%e"=="0" (
        echo Stopping existing process on %%b ^(PID %%e^)...
        taskkill /PID %%e /T /F >nul 2>&1
        set "KILLED=1"
      )
    )
  )
)

if "!KILLED!"=="1" (
  timeout /t 1 /nobreak >nul
) else (
  echo No process listening on port %PORT%.
)

endlocal
call "%~dp0start.cmd"
