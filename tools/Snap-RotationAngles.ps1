# Snap-RotationAngles.ps1 -- snap element rotation angles to the values Minecraft accepts.
#
# Minecraft only accepts -45 / -22.5 / 0 / 22.5 / 45 and REJECTS THE WHOLE MODEL otherwise:
#   com.google.gson.JsonParseException: Invalid rotation 7.5 found, only -45/-22.5/0/22.5/45 allowed
# Angles that are multiples of 90 can be baked into the geometry (Fix-IllegalRotations.ps1) because
# the result is still an axis-aligned box. Everything else (7.5, 20, -30, 32.5 ...) CANNOT be baked:
# Minecraft boxes are axis aligned, so the only options are
#   (a) snap to the nearest allowed angle  <- this tool, max error 12.5 degrees
#   (b) have the author rebuild the element from axis-aligned blocks (lossless, needs Blockbench)
#
# Implementation note: no [regex]::Replace script block and no [Math]::Rint -- this runs under Windows
# PowerShell 5.1, where Math.Rint does not exist and a MatchEvaluator cannot touch script variables.
# A plain forward pass over the matches does the job and keeps the reporting exact.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\Snap-RotationAngles.ps1                       # report only
#   .\tools\Snap-RotationAngles.ps1 -Apply                # rewrite the files
#   .\tools\Snap-RotationAngles.ps1 -Path <dir> -Filter 'pifu_*.json' -Apply
param(
    [switch]$Apply,
    [string[]]$Path = @(),
    [string]$Filter = '*.json'
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$resRoot = Join-Path $projectRoot 'src\main\resources'
if ($Path.Count -eq 0) {
    $Path = @(
        (Join-Path $resRoot 'assets\hats\models\item'),
        (Join-Path $resRoot 'assets\starrailexpress\models\item\skins')
    )
}

$allowed = @(-45.0, -22.5, 0.0, 22.5, 45.0)
$enc = New-Object System.Text.UTF8Encoding($false)
$changed = 0
$totalSnaps = 0

function Format-Number {
    param([double]$Value)
    if ([Math]::Abs($Value - [Math]::Round($Value)) -lt 1.0E-9) { return [string][int][Math]::Round($Value) }
    return [string]$Value
}

foreach ($dir in $Path) {
    if (-not (Test-Path $dir)) { continue }
    foreach ($file in (Get-ChildItem $dir -Recurse -Filter $Filter)) {
        $text = [System.IO.File]::ReadAllText($file.FullName, [System.Text.Encoding]::UTF8)
        # NB: do not name this after PowerShell's -match capture variable.
        $angleHits = [regex]::Matches($text, '"angle"\s*:\s*(-?[0-9.]+)')
        if ($angleHits.Count -eq 0) { continue }

        $out = New-Object System.Text.StringBuilder
        $pos = 0
        $snaps = @()
        foreach ($m in $angleHits) {
            $v = [double]$m.Groups[1].Value
            [void]$out.Append($text.Substring($pos, $m.Index - $pos))
            $legal = $false
            foreach ($a in $allowed) { if ([Math]::Abs($a - $v) -lt 1.0E-6) { $legal = $true; break } }
            if ($legal) {
                [void]$out.Append($m.Value)
            } else {
                $best = $allowed[0]
                foreach ($a in $allowed) { if ([Math]::Abs($a - $v) -lt [Math]::Abs($best - $v)) { $best = $a } }
                $snaps += ((Format-Number $v) + '->' + (Format-Number $best))
                [void]$out.Append('"angle": ' + (Format-Number $best))
            }
            $pos = $m.Index + $m.Length
        }
        [void]$out.Append($text.Substring($pos))
        if ($snaps.Count -eq 0) { continue }

        $newText = $out.ToString()
        try { $null = $newText | ConvertFrom-Json } catch { Write-Host ("  SKIP (invalid json after edit): " + $file.Name) -ForegroundColor Yellow; continue }
        if ($Apply) { [System.IO.File]::WriteAllText($file.FullName, $newText, $enc) }
        $changed++
        $totalSnaps += $snaps.Count
        $summary = ($snaps | Group-Object) | ForEach-Object { $_.Name + " x" + $_.Count }
        Write-Host ("  " + $(if ($Apply) { 'snapped' } else { 'would snap' }) + " " + $file.Name + "  (" + ($summary -join ', ') + ")")
    }
}
Write-Host ("=== " + $changed + " file(s), " + $totalSnaps + " angle(s) " + $(if ($Apply) { 'snapped' } else { 'would be snapped (pass -Apply)' }) + " ===")
exit 0
