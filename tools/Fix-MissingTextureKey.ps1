# Fix-MissingTextureKey.ps1 -- make models that reference "#missing" actually bake.
#
# Blockbench writes a face as {"uv": [...], "texture": "#missing"} when the face has no texture
# assigned in the project. Minecraft then fails to bake the WHOLE model (the face points at a texture
# key nobody declares), falls back to its missing stand-in, and the host wardrobe shows the skin as
# "missing resource" -- the particle sprite of that stand-in is minecraft:missingno, which is exactly
# what SkinClient.isMissing() tests. The frame models of an animated hat break the same way, so the
# animation silently renders the stand-in instead.
#
# The fix: declare the key. It points at the model's own first concrete texture value, and since the
# author's UVs live in the same 0..16 sheet space as the rest of the model, those faces then show the
# region the author had marked up in Blockbench. Nothing is invented and nothing is deleted; if the
# author later assigns real textures in Blockbench, re-importing simply overwrites this.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\Fix-MissingTextureKey.ps1                 # report only
#   .\tools\Fix-MissingTextureKey.ps1 -Apply
param(
    [switch]$Apply,
    [string[]]$Path = @()
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$resRoot = Join-Path $projectRoot 'src\main\resources'
if ($Path.Count -eq 0) {
    $Path = @(
        (Join-Path $resRoot 'assets\hats\models'),
        (Join-Path $resRoot 'assets\starrailexpress\models\item\skins')
    )
}

$enc = New-Object System.Text.UTF8Encoding($false)
$fixed = 0
$skipped = @()

foreach ($dir in $Path) {
    if (-not (Test-Path $dir)) { continue }
    foreach ($file in (Get-ChildItem $dir -Recurse -Filter *.json)) {
        $text = [System.IO.File]::ReadAllText($file.FullName, [System.Text.Encoding]::UTF8)
        if (-not $text.Contains('"#missing"')) { continue }
        $blockMatch = [regex]::Match($text, '"textures"\s*:\s*\{[^}]*\}')
        if ($blockMatch.Success -and $blockMatch.Value -match '"missing"\s*:') { continue }

        # first concrete (non "#key") texture value declared by this model
        $value = $null
        if ($blockMatch.Success) {
            foreach ($m in [regex]::Matches($blockMatch.Value, '"[^"]+"\s*:\s*"([^"#][^"]*)"')) {
                $value = $m.Groups[1].Value
                break
            }
        }
        if ($null -eq $value) {
            if ($file.Name -eq 'efikt_lei.json') { continue }   # documented exclusion: ships no art at all
            $skipped += ($file.Name + ' (no concrete texture value to point "missing" at)')
            continue
        }
        $entry = '"missing": "' + $value + '"'

        if ($blockMatch.Success) {
            $block = $blockMatch.Value
            $inner = $block.Substring($block.IndexOf('{') + 1)
            $newBlock = $block.Substring(0, $block.IndexOf('{') + 1) + ' ' + $entry + ',' + $inner
            $newText = $text.Substring(0, $blockMatch.Index) + $newBlock + $text.Substring($blockMatch.Index + $blockMatch.Length)
        } else {
            $brace = $text.IndexOf('{')
            if ($brace -lt 0) { $skipped += ($file.Name + ' (not a json object)'); continue }
            $newText = $text.Substring(0, $brace + 1) + "`n`t" + '"textures": { ' + $entry + ' },' + $text.Substring($brace + 1)
        }

        try { $null = $newText | ConvertFrom-Json } catch { $skipped += ($file.Name + ' (invalid json after edit)'); continue }
        if ($Apply) { [System.IO.File]::WriteAllText($file.FullName, $newText, $enc) }
        $fixed++
        Write-Host ("  " + $(if ($Apply) { 'fixed' } else { 'would fix' }) + " " + $file.Name + "  ->  " + $entry)
    }
}

Write-Host ("=== " + $fixed + " model(s) " + $(if ($Apply) { 'given a "missing" texture key' } else { 'need a "missing" texture key (pass -Apply)' }) + " ===")
if ($skipped.Count -gt 0) {
    Write-Host "NEEDS ATTENTION:"
    $skipped | ForEach-Object { Write-Host ("    " + $_) }
    exit 1
}
exit 0
