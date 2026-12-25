@echo off
title LandAlert ^| Sample data
cls
setlocal EnableExtensions
set "ROOT=%~dp0"
cd /d "%ROOT%"
set "WHAT="
if /i "%~1"=="/load" set "WHAT=load"
if /i "%~1"=="/remove" set "WHAT=remove"

echo.
echo  ============================================================
echo    LandAlert ^| Sample data
echo  ============================================================
echo.

where docker >nul 2>&1 || set "PATH=%LOCALAPPDATA%\Programs\DockerDesktop\resources\bin;%ProgramFiles%\Docker\Docker\resources\bin;%PATH%"
docker info >nul 2>&1
if errorlevel 1 (
    echo  [!] Docker Desktop is not running. Double-click start-services.bat first.
    goto :fail
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%scripts\env-file.ps1" || goto :fail
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%scripts\check-project-folder.ps1" || goto :fail
set "RUNNING="
for /f %%i in ('docker compose ps -q --status running api 2^>nul') do set "RUNNING=1"
if not defined RUNNING (
    echo  [!] LandAlert is not running. Double-click start-services.bat first.
    goto :fail
)

if defined WHAT goto :run
echo  L = load made-up people and warnings, with fresh times. Older sample data is replaced.
echo  R = remove the sample data.
echo  Q = change nothing.
echo.
echo  Loading is refused when the database has a real account.
echo.
choice /c LRQ /n /m " Press L, R or Q: "
if errorlevel 3 goto :done
if errorlevel 2 (set "WHAT=remove") else (set "WHAT=load")

:run
echo.
echo  Working, this takes about a minute...
docker compose build --quiet sample-data || goto :fail
docker compose run --rm --no-deps -T sample-data %WHAT% || goto :fail

:done
echo.
if "%~1"=="" pause
exit /b 0

:fail
echo.
echo  [!] Not done. Read the message above.
if "%~1"=="" pause
exit /b 1
