param(
    [Parameter(Mandatory=$true)][string]$EcosPath,
    [string]$Recipes = (Join-Path $PSScriptRoot 'Era-recipes.json'),
    [string]$DatabaseHost = '127.0.0.1',
    [int]$DatabasePort = 1528,
    [switch]$Apply
)
$ErrorActionPreference = 'Stop'
$root = (Resolve-Path -LiteralPath $EcosPath).Path
$lib = Join-Path $root 'app\app\lib'
$runtimeJava = Join-Path $root 'runtime\bin\java.exe'
$bundledJar = @(Get-ChildItem -LiteralPath $lib -Filter 'orodent-ton-*.jar' -File)
if ($bundledJar.Count -ne 1 -or $bundledJar[0].Name -notmatch '^orodent-ton-(\d+\.\d+\.\d+)\.jar$') {
    throw 'Versione delle librerie EcoS incluse non riconosciuta. Indicare il pacchetto Windows installato.'
}
$bundledVersion = [version]$Matches[1]
$cache = Join-Path $env:LOCALAPPDATA 'Orodent-EcoS\updates\windows-x64'
$marker = Join-Path $cache 'active'
if (Test-Path -LiteralPath $marker) {
    $active = (Get-Content -LiteralPath $marker -Raw).Trim()
    if ($active -notmatch '^version-(\d+\.\d+\.\d+)-[a-f0-9-]{36}$') { throw 'Indicatore aggiornamento non valido.' }
    $activeVersion = [version]$Matches[1]
    $updatedLib = Join-Path (Join-Path $cache $active) 'lib'
    if ($activeVersion -gt $bundledVersion -and (Test-Path -LiteralPath $updatedLib -PathType Container)) { $lib = $updatedLib }
}
if (-not (Test-Path -LiteralPath $runtimeJava -PathType Leaf)) { throw 'Indicare la cartella EcoS contenente EXE e runtime.' }
$toolJar = @(Get-ChildItem -LiteralPath $lib -Filter 'orodent-ton-*.jar' -File)
if ($toolJar.Count -ne 1) { throw 'Librerie EcoS non trovate o ambigue.' }
if (-not (Test-Path -LiteralPath $Recipes -PathType Leaf)) { throw 'File JSON delle ricette non trovato.' }
$toolArgs = @('-cp', (Join-Path $lib '*'), 'com.orodent.ecos.ton.features.compositions.service.CompositionImportTool',
    '--file', (Resolve-Path -LiteralPath $Recipes).Path, '--host', $DatabaseHost, '--port', "$DatabasePort")
if ($Apply) { $toolArgs += '--apply' }
& $runtimeJava @toolArgs
if ($LASTEXITCODE -ne 0) { throw 'Operazione interrotta. Verificare che EcoS e il suo HOST siano aggiornati e leggere il messaggio precedente.' }
