# Preparazione completa (da eseguire una volta):
#   1. certificati TLS (CA privata, broker, HTTPS della centrale)
#   2. file password degli utenti MQTT
#   3. avvio di PostgreSQL e Mosquitto con Docker
#   4. compilazione di tutti i moduli e test
# Uso:  powershell -ExecutionPolicy Bypass -File scripts/setup.ps1
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\comune.ps1"
Set-Location $Radice

$bash = @("$env:ProgramFiles\Git\bin\bash.exe", "${env:ProgramFiles(x86)}\Git\bin\bash.exe") | Where-Object { Test-Path $_ } | Select-Object -First 1
if (-not $bash) { throw 'Git Bash non trovato (necessario per openssl). Installare Git for Windows.' }

if (-not (Test-Path 'infra\certs\ca.crt')) {
    Write-Host '==> Generazione certificati TLS' -ForegroundColor Cyan
    & $bash infra/genera-certificati.sh
} else { Write-Host '==> Certificati TLS già presenti (infra\certs)' -ForegroundColor DarkGray }

if (-not (Test-Path 'infra\mosquitto\passwd')) {
    Write-Host '==> Generazione utenti MQTT' -ForegroundColor Cyan
    & $bash infra/mosquitto/genera-passwd.sh
} else { Write-Host '==> Utenti MQTT già presenti (infra\mosquitto\passwd)' -ForegroundColor DarkGray }

Write-Host '==> Avvio PostgreSQL e Mosquitto (Docker)' -ForegroundColor Cyan
docker compose up -d
if ($LASTEXITCODE -ne 0) { throw 'docker compose non riuscito: Docker Desktop è avviato?' }

Write-Host '==> Compilazione e test' -ForegroundColor Cyan
$java = Trova-Java
$env:JAVA_HOME = Split-Path -Parent (Split-Path -Parent $java)
& "$Radice\mvnw.cmd" -q clean install
if ($LASTEXITCODE -ne 0) { throw 'Compilazione non riuscita' }

Write-Host ''
Write-Host 'Pronto. Avviare la simulazione con:  powershell -ExecutionPolicy Bypass -File scripts/avvia.ps1' -ForegroundColor Green
