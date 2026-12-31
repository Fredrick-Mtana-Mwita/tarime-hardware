param([switch]$Live)
# Removes the Owner's authenticator and recovery codes (lost phone AND lost codes). Without -Live it changes the database on this computer;
# with -Live it changes the hosted Neon database and asks for the connection string privately.
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$jarPath = Join-Path $projectRoot 'backend/target/finishers-backend-0.1.0-SNAPSHOT.jar'
& (Join-Path $PSScriptRoot 'maven.ps1') -q -pl backend -am package '-DskipTests'
if (-not (Test-Path -LiteralPath $jarPath)) { throw 'The backend package was not created.' }
$mode = '--reset-production-owner-authenticator'
if (-not $Live) {
  $mode = '--reset-owner-authenticator'
  & python (Join-Path $PSScriptRoot 'setup-local-db.py')
  if ($LASTEXITCODE -ne 0) { throw 'The project database could not be started.' }
}
$javaPath = Join-Path $env:JAVA_HOME 'bin/java.exe'
Push-Location $projectRoot
try {
  & $javaPath -jar $jarPath $mode
  if ($LASTEXITCODE -ne 0) { throw 'The Owner authenticator was not reset. Review the message above.' }
} finally { Pop-Location }
