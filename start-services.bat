@echo off
title LandAlert ^| Start
cls
setlocal EnableExtensions
set "ROOT=%~dp0"
cd /d "%ROOT%"

echo.
echo  ============================================================
echo    LandAlert ^| Starting
echo  ============================================================
echo.

call :find_docker || goto :fail
call :ensure_docker_running || goto :fail

echo  [1/4] Settings file...
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%scripts\env-file.ps1" || goto :fail
powershell -NoProfile -ExecutionPolicy Bypass -File "%ROOT%scripts\check-project-folder.ps1" || goto :fail

REM -- The ports must be free, unless this project's own containers hold them.
for %%s in (web:8300 api:8301 oracle:8302 mail:8303) do for /f "tokens=1,2 delims=:" %%a in ("%%s") do call :check_port %%a %%b || goto :fail

REM -- One at a time: building both together with the database running can use up Docker's memory.
echo  [2/4] Building the API ^(the first time takes several minutes^)...
docker compose build --quiet api || goto :fail
echo  [3/4] Building the website...
docker compose build --quiet web || goto :fail
echo  [4/4] Starting the database, test inbox, API and website...
docker compose up -d --wait
if errorlevel 1 (
    echo.
    echo  [!] Something did not start. To see why, run in this folder:
    echo        docker compose logs
    goto :fail
)

echo.
echo  ============================================================
echo    LandAlert is running.
echo.
echo    Website  :  http://localhost:8300
echo    API      :  http://localhost:8301/api/v1/divisions
echo    Test mail:  http://localhost:8303
echo.
echo    Double-click stop-services.bat to stop everything.
echo  ============================================================
echo.
if /i "%~1"=="/q" exit /b 0
start "" "http://localhost:8300/"
pause
exit /b 0

:fail
echo.
echo  [!] Not started. Read the message above.
if /i not "%~1"=="/q" pause
exit /b 1

:check_port
for /f %%i in ('docker compose ps -q --status running %1 2^>nul') do exit /b 0
netstat -ano 2>nul | findstr /L ":%2 " | findstr /L "LISTENING" >nul
if errorlevel 1 exit /b 0
echo  [!] Port %2 is used by another program. Close it, then try again.
exit /b 1

:find_docker
where docker >nul 2>&1 && exit /b 0
if exist "%LOCALAPPDATA%\Programs\DockerDesktop\resources\bin\docker.exe" (
    set "PATH=%LOCALAPPDATA%\Programs\DockerDesktop\resources\bin;%PATH%"
    exit /b 0
)
if exist "%ProgramFiles%\Docker\Docker\resources\bin\docker.exe" (
    set "PATH=%ProgramFiles%\Docker\Docker\resources\bin;%PATH%"
    exit /b 0
)
echo  [!] Docker Desktop was not found. Install it from https://www.docker.com/products/docker-desktop/
exit /b 1

:ensure_docker_running
docker info >nul 2>&1 && exit /b 0
echo  Docker Desktop is not running. Starting it...
if exist "%LOCALAPPDATA%\Programs\DockerDesktop\Docker Desktop.exe" (
    start "" "%LOCALAPPDATA%\Programs\DockerDesktop\Docker Desktop.exe"
) else (
    start "" "%ProgramFiles%\Docker\Docker\Docker Desktop.exe"
)
for /l %%i in (1,1,60) do (
    ping -n 3 127.0.0.1 >nul
    docker info >nul 2>&1 && exit /b 0
)
echo  [!] Docker Desktop did not start within two minutes. Start it by hand, then try again.
exit /b 1
