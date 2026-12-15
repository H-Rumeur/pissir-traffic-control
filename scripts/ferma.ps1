# Termina centrale, stazioni e treni avviati da scripts\avvia.ps1 (i container Docker restano attivi).
$jar = 'occ-core-server.jar', 'station-node.jar', 'train-agent.jar'
$processi = Get-CimInstance Win32_Process -Filter "Name='java.exe'" | Where-Object {
    $cl = $_.CommandLine; $jar | Where-Object { $cl -like "*$_*" }
}
foreach ($p in $processi) {
    # chiude anche la finestra cmd che lo ospita
    Stop-Process -Id $p.ProcessId -Force -ErrorAction SilentlyContinue
    if ($p.ParentProcessId) {
        $padre = Get-CimInstance Win32_Process -Filter "ProcessId=$($p.ParentProcessId)" -ErrorAction SilentlyContinue
        if ($padre -and $padre.Name -eq 'cmd.exe') { Stop-Process -Id $padre.ProcessId -Force -ErrorAction SilentlyContinue }
    }
}
Write-Host "Terminati $(@($processi).Count) processi." -ForegroundColor Green
