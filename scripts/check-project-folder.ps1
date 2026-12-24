# Called by start-services.bat and stop-services.bat before any `docker compose` command.
#
# compose.yaml fixes the project name (disaster-warnings), so a second copy of this folder would attach to the
# first copy's containers and database volume, and "stop" would stop the real site. This refuses to go on when a
# project of that name already exists and belongs to another folder.
#
# To run a second copy on purpose, give it its own project name (COMPOSE_PROJECT_NAME=other-name in its .env, or
# `docker compose -p other-name`) in its .env. The ports are the same, so stop the first copy before.
# Exit code 0: go on. 1: stop (the message says why).

$here = [IO.Path]::GetFullPath((Join-Path $PSScriptRoot '..')).TrimEnd('\')

# The project name compose will use: COMPOSE_PROJECT_NAME (shell or .env), else the name in compose.yaml.
$name = $env:COMPOSE_PROJECT_NAME
if (-not $name -and (Test-Path (Join-Path $here '.env'))) {
    $line = Get-Content (Join-Path $here '.env') | Where-Object { $_ -match '^\s*COMPOSE_PROJECT_NAME\s*=' } | Select-Object -First 1
    if ($line) { $name = ($line -split '=', 2)[1].Trim().Trim('"').Trim("'") }
}
if (-not $name) {
    $line = Get-Content (Join-Path $here 'compose.yaml') | Where-Object { $_ -match '^name:\s*\S+' } | Select-Object -First 1
    if ($line) { $name = ($line -replace '^name:\s*', '').Trim() }
}
if (-not $name) { $name = (Split-Path $here -Leaf).ToLower() -replace '[^a-z0-9_-]', '' }

try {
    $projects = docker compose ls --all --format json | ConvertFrom-Json
} catch {
    exit 0  # Docker did not answer; the launcher's own Docker checks report that
}
$existing = @($projects | Where-Object { $_.Name -eq $name })[0]
if (-not $existing) { exit 0 }

$folders = @($existing.ConfigFiles -split ',' | ForEach-Object { [IO.Path]::GetDirectoryName($_.Trim()).TrimEnd('\') })
if ($folders | Where-Object { $_ -ieq $here }) { exit 0 }

Write-Host ''
Write-Host " [!] A Docker project named '$name' already exists and belongs to another folder:"
Write-Host "       $($folders[0])"
Write-Host "     This folder is:"
Write-Host "       $here"
Write-Host '     Going on would use that project''s database and could stop its site. Nothing was changed.'
Write-Host '     To run this folder as a second copy, stop the first copy and set COMPOSE_PROJECT_NAME in this .env.'
exit 1
