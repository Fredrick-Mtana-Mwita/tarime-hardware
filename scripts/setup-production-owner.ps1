$ErrorActionPreference = 'Stop'
# Creates the first Owner in the hosted Neon database. Asks for everything privately and saves nothing.
# See docs/deployment.md. For the database on this computer, use setup-owner.ps1 instead.
$projectRoot = Split-Path $PSScriptRoot -Parent
$jarPath = Join-Path $projectRoot 'backend/target/finishers-backend-0.1.0-SNAPSHOT.jar'
& (Join-Path $PSScriptRoot 'maven.ps1') -q -pl backend -am package '-DskipTests'
if (-not (Test-Path -LiteralPath $jarPath)) { throw 'The backend package was not created.' }
$javaPath = Join-Path $env:JAVA_HOME 'bin/java.exe'
Push-Location $projectRoot
try {
  & $javaPath -jar $jarPath --setup-production-owner
  if ($LASTEXITCODE -ne 0) { throw 'Owner setup stopped, so no Owner was created. Review the message above.' }
} finally { Pop-Location }
