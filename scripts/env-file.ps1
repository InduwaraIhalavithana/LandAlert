# Makes .env, or adds what is missing to it. Values that are already there stay, and none is ever printed.
$ErrorActionPreference = 'Stop'
$root = Split-Path $PSScriptRoot -Parent
$file = Join-Path $root '.env'
$lines = @(if (Test-Path $file) { Get-Content $file })
$random = [Security.Cryptography.RandomNumberGenerator]::Create()

function New-Secret {
    # 32 hexadecimal digits after a letter: Oracle passwords must not start with a digit.
    $bytes = New-Object byte[] 16
    $random.GetBytes($bytes)
    'p' + ([BitConverter]::ToString($bytes) -replace '-', '').ToLower()
}

$added = @()
foreach ($key in Get-Content (Join-Path $root '.env.example') | ForEach-Object { if ($_ -match '^(\w+)=$') { $Matches[1] } }) {
    if ($lines -match "^$key=.+") { continue }
    $lines = @($lines | Where-Object { $_ -notmatch "^$key=" }) + "$key=$(New-Secret)"
    $added += $key
}
if ($added) {
    [IO.File]::WriteAllLines($file, [string[]]$lines)
    Write-Host "        Random passwords added to .env: $($added -join ', ')"
} else {
    Write-Host '        .env is ready.'
}
