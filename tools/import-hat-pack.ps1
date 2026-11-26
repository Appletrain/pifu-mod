# import-hat-pack.ps1 -- bulk-import hats from a UTF-8 manifest (the hat sibling of import-skin-pack.ps1).
#
# The manifest is JSON, written in UTF-8 so Chinese names survive:
#   {
#     "hats": [
#       { "id": "pifu_crown", "zh": "<chinese name>", "en": "Crown", "rarity": "EPIC",
#         "model": "E:/path/crown.json", "png": ["E:/path/crown.png"],
#         "textureSize": "", "anchor": "", "force": false }
#     ]
#   }
#
# Per entry it calls add-hat.ps1 -NoBuild (that script owns model/texture/lang/rarity/in-hand
# maintenance), so this tool only exists to avoid hand-running it 15+ times with long Chinese paths.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\import-hat-pack.ps1 -Manifest <manifest.json>            # dry run
#   .\tools\import-hat-pack.ps1 -Manifest <manifest.json> -Apply
param(
    [Parameter(Mandatory = $true)][string]$Manifest,
    [switch]$Apply,
    [switch]$NoBuild,
    [string]$JavaHome = ''
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$addHat = Join-Path $PSScriptRoot 'add-hat.ps1'
if (-not (Test-Path $addHat)) { throw 'add-hat.ps1 not found next to this script' }
if (-not (Test-Path $Manifest)) { throw "manifest not found: $Manifest" }

$data = [System.IO.File]::ReadAllText((Resolve-Path $Manifest).Path, [System.Text.Encoding]::UTF8) | ConvertFrom-Json
$total = 0
$done = 0
$failed = @()

foreach ($hat in $data.hats) {
    $total++
    $model = $hat.model
    if (-not (Test-Path -LiteralPath $model)) { $failed += ($hat.id + ' (model not found: ' + $model + ')'); continue }
    $pngs = @()
    foreach ($p in @($hat.png)) { if (-not [string]::IsNullOrWhiteSpace($p)) { $pngs += $p } }
    if ($pngs.Count -eq 0) { $failed += ($hat.id + ' (no png listed)'); continue }
    foreach ($p in $pngs) { if (-not (Test-Path -LiteralPath $p)) { $failed += ($hat.id + ' (png not found: ' + $p + ')'); continue 2 } }

    if (-not $Apply) {
        Write-Host ("WOULD ADD " + $hat.id + "  zh=" + $hat.zh + "  rarity=" + $hat.rarity + $(if ($hat.anchor) { "  anchor=" + $hat.anchor } else { '' }) + $(if ($hat.force) { '  (overwrite)' } else { '' }) + "  png=" + $pngs.Count)
        $done++
        continue
    }

    $skinArgs = @(
        '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $addHat,
        '-Id', $hat.id, '-Model', $model, '-Png', ($pngs -join ','),
        '-Rarity', $hat.rarity, '-NoBuild'
    )
    if (-not [string]::IsNullOrWhiteSpace($hat.en)) { $skinArgs += @('-En', $hat.en) }
    if (-not [string]::IsNullOrWhiteSpace($hat.zh)) { $skinArgs += @('-Zh', $hat.zh) }
    if (-not [string]::IsNullOrWhiteSpace($hat.anchor)) { $skinArgs += @('-Anchor', $hat.anchor) }
    if (-not [string]::IsNullOrWhiteSpace($hat.textureSize)) { $skinArgs += @('-TextureSize', $hat.textureSize) }
    if ($hat.force) { $skinArgs += '-Force' }
    if (-not [string]::IsNullOrWhiteSpace($JavaHome)) { $skinArgs += @('-JavaHome', $JavaHome) }

    $out = & powershell @skinArgs 2>&1
    if ($LASTEXITCODE -ne 0) {
        $failed += ($hat.id + ' (add-hat.ps1 failed)')
        Write-Host ("FAILED " + $hat.id) -ForegroundColor Red
        $out | Select-Object -Last 4 | ForEach-Object { Write-Host ("    " + $_) }
        continue
    }
    $done++
    Write-Host ("added " + $hat.id + "  zh=" + $hat.zh + "  rarity=" + $hat.rarity + $(if ($hat.anchor) { "  anchor=" + $hat.anchor } else { '' }))
}

Write-Host ""
Write-Host ("=== " + $done + "/" + $total + " hat(s) " + $(if ($Apply) { 'imported' } else { 'checked (dry run: pass -Apply)' }) + " ===")
if ($failed.Count -gt 0) {
    Write-Host ("FAILED (" + $failed.Count + "):") -ForegroundColor Red
    $failed | ForEach-Object { Write-Host ("    " + $_) }
    exit 1
}

if ($Apply -and -not $NoBuild) {
    $jdk = $JavaHome
    if ([string]::IsNullOrWhiteSpace($jdk)) { $jdk = $env:JAVA_HOME }
    Write-Host 'running the build + all self-checks...'
    Push-Location $projectRoot
    try {
        if (-not [string]::IsNullOrWhiteSpace($jdk)) { $env:JAVA_HOME = $jdk }
        & (Join-Path $projectRoot 'gradlew.bat') --offline --no-daemon clean build 2>&1 |
            Select-String -Pattern 'BUILD |result: \d+ passed|FAIL \|' | ForEach-Object { Write-Host $_.Line }
    } finally { Pop-Location }
}
exit 0
