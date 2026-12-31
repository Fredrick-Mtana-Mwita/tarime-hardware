# Creates the FIRST Owner account on the hosted production database.
# Nothing is written to disk and no secret is placed on a command line: values live in
# environment variables of this PowerShell process only, and are cleared at the end.
$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path $PSScriptRoot -Parent
$jarPath = Join-Path $projectRoot 'backend/target/finishers-backend-0.1.0-SNAPSHOT.jar'

function ConvertTo-PlainText([System.Security.SecureString]$secure) {
  $pointer = [System.Runtime.InteropServices.Marshal]::SecureStringToBSTR($secure)
  try { return [System.Runtime.InteropServices.Marshal]::PtrToStringBSTR($pointer) }
  finally { [System.Runtime.InteropServices.Marshal]::ZeroFreeBSTR($pointer) }
}

if (-not (Test-Path -LiteralPath $jarPath)) {
  Push-Location $projectRoot
  try { & .\mvnw.cmd -pl backend -am package '-DskipTests' } finally { Pop-Location }
  if (-not (Test-Path -LiteralPath $jarPath)) { throw 'The backend package was not created.' }
}
$javaPath = 'java'
if ($env:JAVA_HOME) { $javaPath = Join-Path $env:JAVA_HOME 'bin/java.exe' }

Write-Host 'PRODUCTION Owner setup. Use the same database and MFA key as the live site.'
Write-Host 'Database URL looks like: jdbc:postgresql://HOST/DATABASE?sslmode=require'
$names = 'FPA_DB_URL', 'FPA_DB_USER', 'FPA_DB_PASSWORD', 'FPA_STAFF_MFA_KEY'
$database = Read-Host 'Database URL (FPA_DB_URL)'
$user = Read-Host 'Database user (FPA_DB_USER)'
$password = Read-Host 'Database password (FPA_DB_PASSWORD)' -AsSecureString
$mfaKey = Read-Host 'MFA key, the same FPA_STAFF_MFA_KEY the hosting service uses' -AsSecureString
try {
  $env:FPA_DB_URL = $database
  $env:FPA_DB_USER = $user
  $env:FPA_DB_PASSWORD = ConvertTo-PlainText $password
  $env:FPA_STAFF_MFA_KEY = ConvertTo-PlainText $mfaKey
  Push-Location $projectRoot
  try {
    & $javaPath -jar $jarPath --setup-owner --production
    if ($LASTEXITCODE -ne 0) { throw 'Owner setup stopped. Review the message above; nothing was saved.' }
  } finally { Pop-Location }
} finally {
  foreach ($name in $names) { Remove-Item -Path ('Env:' + $name) -ErrorAction SilentlyContinue }
  $database = $null; $user = $null; $password = $null; $mfaKey = $null
}
Write-Host 'Reminder: on the hosting service set FPA_STAFF_RECOVERY_ENABLED=true and the SAME FPA_STAFF_MFA_KEY, restart, then sign in at /#/staff/login.'
