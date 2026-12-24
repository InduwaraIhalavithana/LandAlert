@echo off
title Area Warnings ^| Stop
cls
setlocal EnableExtensions
set "ROOT=%~dp0"
cd /d "%ROOT%"

echo.
echo  ============================================================
echo    Area Warnings ^| Stopping
echo  ============================================================
echo.

where docker >nul 2>&1 || set "PATH=%LOCALAPPDATA%\Programs\DockerDesktop\resources\bin;%ProgramFiles%\Docker\Docker\resources\bin;%PATH%"
docker info >nul 2>&1
if errorlevel 1 (
    echo  Docker Desktop is not running, so Area Warnings is already stopped.
    goto :done
)
if not exist "%ROOT%.env" (
    echo  Area Warnings was never started from this folder.
    goto :done
)
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%scripts\check-project-folder.ps1"
if errorlevel 1 goto :done

echo  Stopping the website, API and database ^(your data is kept^)...
docker compose stop
if errorlevel 1 (
    echo  [!] Docker could not stop everything. Read the message above.
    goto :done
)
echo  Area Warnings is stopped.

:done
echo.
if /i not "%~1"=="/q" pause
exit /b 0
