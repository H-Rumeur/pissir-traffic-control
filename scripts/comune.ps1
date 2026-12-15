# Funzioni condivise dagli script di avvio.

$Radice = Split-Path -Parent $PSScriptRoot

function Trova-Java {
    # Serve Java 21+: JAVA_HOME, poi il PATH, poi i JDK scaricati da IntelliJ (~/.jdks)
    $candidati = @()
    if ($env:JAVA_HOME) { $candidati += (Join-Path $env:JAVA_HOME 'bin\java.exe') }
    $nelPath = Get-Command java -ErrorAction SilentlyContinue
    if ($nelPath) { $candidati += $nelPath.Source }
    $jdks = Join-Path $env:USERPROFILE '.jdks'
    if (Test-Path $jdks) { $candidati += Get-ChildItem $jdks -Directory | Sort-Object Name -Descending | ForEach-Object { Join-Path $_.FullName 'bin\java.exe' } }
    foreach ($c in $candidati) {
        if (-not (Test-Path $c)) { continue }
        $versione = (& cmd /c "`"$c`" -version 2>&1" | Select-Object -First 1)
        if ($versione -match '"(\d+)') { if ([int]$Matches[1] -ge 21) { return $c } }
    }
    throw 'Java 21 o superiore non trovato: installare un JDK 21 o impostare JAVA_HOME.'
}

function Avvia-Finestra([string]$titolo, [string]$comando, [switch]$Minimizzata) {
    $stile = if ($Minimizzata) { 'Minimized' } else { 'Normal' }
    Start-Process cmd.exe -ArgumentList '/k', "title $titolo && cd /d `"$Radice`" && $comando" -WindowStyle $stile | Out-Null
}
