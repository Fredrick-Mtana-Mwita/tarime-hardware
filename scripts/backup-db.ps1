param([string]$OutputDirectory = (Join-Path $env:USERPROFILE 'TarimeBackups'))
# Backs up the hosted database with pg_dump. The connection string is read from the
# FPA_BACKUP_DB_URL environment variable for this session only; it is never printed or saved.
$ErrorActionPreference = 'Stop'
if (-not $env:FPA_BACKUP_DB_URL) { throw 'Set FPA_BACKUP_DB_URL for this session first (see docs/backup-and-restore.md).' }
$pgDump = (Get-Command pg_dump -ErrorAction SilentlyContinue).Source
if (-not $pgDump) { throw 'pg_dump was not found. Add the PostgreSQL bin folder to PATH.' }
$repoRoot = (Resolve-Path (Join-Path $PSScriptRoot '..')).Path
$target = [IO.Path]::GetFullPath($OutputDirectory)
if ($target.StartsWith($repoRoot, [StringComparison]::OrdinalIgnoreCase)) { throw 'Choose a backup folder outside the repository.' }
New-Item -ItemType Directory -Force -Path $target | Out-Null
$file = Join-Path $target ('tarime-' + (Get-Date -Format 'yyyyMMdd-HHmmss') + '.dump')
& $pgDump --format=custom --no-owner --no-privileges --schema=app --file=$file $env:FPA_BACKUP_DB_URL
if ($LASTEXITCODE -ne 0) { if (Test-Path -LiteralPath $file) { Remove-Item -LiteralPath $file }; throw "pg_dump failed with exit code $LASTEXITCODE." }
$size = [math]::Round((Get-Item -LiteralPath $file).Length / 1KB)
Write-Host "Backup written: $file ($size KB). Copy it to a second private location."
