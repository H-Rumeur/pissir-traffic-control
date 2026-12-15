# Avvia l'intero ecosistema, ogni componente nel proprio processo e nella propria finestra:
#   centrale operativa, un nodo per ogni stazione (con i suoi sensori), un agente per ogni treno.
# Nelle finestre di stazioni e treni si possono digitare i comandi di simulazione ("aiuto").
#
# Uso:  powershell -ExecutionPolicy Bypass -File scripts/avvia.ps1 [-Minimizzate] [-SenzaTreni]
param([switch]$Minimizzate, [switch]$SenzaTreni)
$ErrorActionPreference = 'Stop'
. "$PSScriptRoot\comune.ps1"
Set-Location $Radice

$java = Trova-Java
foreach ($jar in 'occ-core-server\target\occ-core-server.jar', 'station-node\target\station-node.jar', 'train-agent\target\train-agent.jar') {
    if (-not (Test-Path $jar)) { throw "Manca ${jar}: eseguire prima scripts\setup.ps1" }
}
$opzioniJvm = '-Xmx96m -Dfile.encoding=UTF-8 -Dstdout.encoding=UTF-8'

$stazioni = 'torino', 'vercelli', 'novara', 'milano', 'asti', 'alessandria', 'pavia', 'piacenza', 'genova'
$treni = 'FR9510', 'IC651', 'RV2217', 'R10432', 'RV2750'

Write-Host '==> Centrale operativa' -ForegroundColor Cyan
Avvia-Finestra 'OCC - Centrale Operativa' "chcp 65001 >nul && `"$java`" -Dfile.encoding=UTF-8 -jar occ-core-server\target\occ-core-server.jar" -Minimizzata:$Minimizzate

# attende che la centrale risponda: HTTPS 8443 se esiste il keystore, altrimenti HTTP 8080
$porta = if (Test-Path 'infra\certs\occ-https.p12') { 8443 } else { 8080 }
$url = if ($porta -eq 8443) { 'https://localhost:8443' } else { 'http://localhost:8080' }
$pronta = $false
for ($i = 0; $i -lt 60 -and -not $pronta; $i++) {
    Start-Sleep -Seconds 2
    $pronta = (Test-NetConnection localhost -Port $porta -WarningAction SilentlyContinue).TcpTestSucceeded
}
if (-not $pronta) { Write-Warning 'La centrale non risponde ancora: controllare la finestra OCC.' }

Write-Host "==> $($stazioni.Count) nodi stazione" -ForegroundColor Cyan
foreach ($s in $stazioni) {
    Avvia-Finestra "STAZIONE $($s.ToUpper())" "chcp 65001 >nul && `"$java`" $opzioniJvm -jar station-node\target\station-node.jar --stazione=$s" -Minimizzata:$Minimizzate
}

if (-not $SenzaTreni) {
    Start-Sleep -Seconds 5
    Write-Host "==> $($treni.Count) treni" -ForegroundColor Cyan
    foreach ($t in $treni) {
        Avvia-Finestra "TRENO $t" "chcp 65001 >nul && `"$java`" $opzioniJvm -jar train-agent\target\train-agent.jar --treno=$t" -Minimizzata:$Minimizzate
        Start-Sleep -Milliseconds 1500
    }
}

Write-Host ''
Write-Host "Console web: $url   (fermare tutto con scripts\ferma.ps1)" -ForegroundColor Green
if ($pronta) { Start-Process $url }
