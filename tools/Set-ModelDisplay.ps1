# Set-ModelDisplay.ps1 -- install / replace / remove the "display" block of model json files.
#
# Why this exists: the item renderer picks a transform per ItemDisplayContext (first person, third
# person, gui, ground ...). A context that is missing falls back to NO transform, so the model sits at
# the raw item origin -- the classic "the position is wrong" symptom. Third-party packs are often
# authored for another engine (Bedrock addons and the like) and ship ONLY "thirdperson_righthand".
#
# Profiles:
#   thirdperson  take the pack's own "thirdperson_righthand" out of the ORIGINAL source model and use
#                those very coordinates for all four hand contexts (the left hand gets the mirrored
#                rotation: Y and Z negated, translation unchanged, exactly how vanilla pairs them).
#                Driven by the manifest: it walks the manifest entries and touches ONLY those models,
#                so a batch can never rewrite skins that belong to an older batch.
#   handheld     vanilla minecraft:item/handheld + item/generated's ground/head/fixed. The canonical
#                transform set for a FLAT sprite weapon.
#   none         removes the block so the model inherits its parent (what a thin "<id>_in_hand.json"
#                override should do -- the base model already carries the pose).
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\Set-ModelDisplay.ps1 -Profile thirdperson -Manifest <manifest.json> -SourceDir <folder> -Apply
#   .\tools\Set-ModelDisplay.ps1 -Profile handheld -Filter 'pifu_*.json' -Exclude '*_in_hand.json' -Apply
#   .\tools\Set-ModelDisplay.ps1 -Profile none -Filter 'pifu_*_in_hand.json' -Apply
param(
    [ValidateSet('thirdperson', 'handheld', 'none')][string]$Profile = 'handheld',
    [string[]]$Path = @(),
    [string]$Filter = '*.json',
    [string]$Exclude = '',
    [string]$Manifest = '',
    [string]$SourceDir = '',
    [switch]$Apply
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$resRoot = Join-Path $projectRoot 'src\main\resources'
$skinsRoot = Join-Path $resRoot 'assets\starrailexpress\models\item\skins'
if ($Path.Count -eq 0) {
    $Path = @('knife', 'revolver', 'bat', 'grenade') | ForEach-Object { Join-Path $skinsRoot $_ }
}

# Verbatim from the vanilla resource pack: assets/minecraft/models/item/handheld.json plus the
# ground/head/fixed entries of item/generated.json (handheld inherits them, but we are writing a
# standalone block so they have to be spelled out).
$genericBlock = @'
    "ground": { "rotation": [0, 0, 0], "translation": [0, 2, 0], "scale": [0.5, 0.5, 0.5] },
    "head": { "rotation": [0, 180, 0], "translation": [0, 13, 7], "scale": [1, 1, 1] },
    "fixed": { "rotation": [0, 180, 0], "translation": [0, 0, 0], "scale": [1, 1, 1] }
'@

$handheldBlock = (@'
{
    "thirdperson_righthand": { "rotation": [0, -90, 55], "translation": [0, 4.0, 0.5], "scale": [0.85, 0.85, 0.85] },
    "thirdperson_lefthand": { "rotation": [0, 90, -55], "translation": [0, 4.0, 0.5], "scale": [0.85, 0.85, 0.85] },
    "firstperson_righthand": { "rotation": [0, -90, 25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68] },
    "firstperson_lefthand": { "rotation": [0, 90, -25], "translation": [1.13, 3.2, 1.13], "scale": [0.68, 0.68, 0.68] },
'@ + $genericBlock + @'
}
'@)

# Index of the matching '}' for the '{' at $open (skips over string literals).
function Find-BlockEnd {
    param([string]$Text, [int]$Open)
    $depth = 0
    $inString = $false
    for ($i = $Open; $i -lt $Text.Length; $i++) {
        $c = $Text[$i]
        if ($inString) {
            if ($c -eq '\') { $i++; continue }
            if ($c -eq '"') { $inString = $false }
            continue
        }
        if ($c -eq '"') { $inString = $true; continue }
        if ($c -eq '{') { $depth++ }
        elseif ($c -eq '}') { $depth--; if ($depth -eq 0) { return $i } }
    }
    throw 'unbalanced braces'
}

# Mirrored copy of a transform: negate the Y and Z rotation components, keep translation and scale.
# That is exactly how vanilla pairs thirdperson_righthand [0,-90,55] with thirdperson_lefthand [0,90,-55].
function Get-MirroredTransform {
    param([string]$Value)
    $m = [regex]::Match($Value, '"rotation"\s*:\s*\[\s*(-?[0-9.]+)\s*,\s*(-?[0-9.]+)\s*,\s*(-?[0-9.]+)\s*\]')
    if (-not $m.Success) { return $Value }
    $y = -[double]$m.Groups[2].Value
    $z = -[double]$m.Groups[3].Value
    $replacement = '"rotation": [' + $m.Groups[1].Value + ', ' + $y + ', ' + $z + ']'
    return $Value.Substring(0, $m.Index) + $replacement + $Value.Substring($m.Index + $m.Length)
}

# Pull the verbatim "thirdperson_righthand": { ... } value out of a source model.
function Get-ThirdPersonTransform {
    param([string]$Text)
    $m = [regex]::Match($Text, '"thirdperson_righthand"\s*:\s*\{')
    if (-not $m.Success) { return $null }
    $open = $Text.IndexOf('{', $m.Index)
    $end = Find-BlockEnd $Text $open
    return $Text.Substring($open, $end - $open + 1)
}

function Set-DisplayBlock {
    param([string]$Text, [string]$Block)
    $key = [regex]::Match($Text, '"display"\s*:\s*\{')
    if ($key.Success) {
        $end = Find-BlockEnd $Text ($Text.IndexOf('{', $key.Index))
        return $Text.Substring(0, $key.Index) + '"display": ' + $Block.TrimEnd() + $Text.Substring($end + 1)
    }
    $brace = $Text.IndexOf('{')
    if ($brace -lt 0) { throw 'model is not a JSON object' }
    $tail = $Text.Substring($brace + 1)
    $indent = [regex]::Match($tail, '^\s*').Value
    return $Text.Substring(0, $brace + 1) + "`n" + $indent + '"display": ' + $Block.TrimEnd() + ',' + $tail
}

function Remove-DisplayBlock {
    param([string]$Text)
    $key = [regex]::Match($Text, '"display"\s*:\s*\{')
    if (-not $key.Success) { return $null }
    $end = Find-BlockEnd $Text ($Text.IndexOf('{', $key.Index))
    $after = $end + 1
    if ($after -lt $Text.Length -and $Text[$after] -eq ',') { $after++ }
    $out = $Text.Substring(0, $key.Index) + $Text.Substring($after)
    return ($out -replace ',\s*}', "`n}")
}

# Build the work list. The thirdperson profile is manifest-driven on purpose: it must never rewrite
# models from an earlier batch that are not part of this manifest.
$work = New-Object System.Collections.ArrayList
if ($Profile -eq 'thirdperson') {
    if ([string]::IsNullOrWhiteSpace($Manifest) -or [string]::IsNullOrWhiteSpace($SourceDir)) {
        throw '-Profile thirdperson needs -Manifest <manifest.json> and -SourceDir <folder with the original json files>'
    }
    $srcRoot = (Resolve-Path $SourceDir).Path
    $data = [System.IO.File]::ReadAllText((Resolve-Path $Manifest).Path, [System.Text.Encoding]::UTF8) | ConvertFrom-Json
    foreach ($skin in $data.skins) {
        [void]$work.Add([pscustomobject]@{
            File = (Join-Path (Join-Path $skinsRoot $skin.type) ($skin.id + '.json'))
            Src  = (Join-Path $srcRoot ($skin.src + '.json'))
            Key  = ($skin.type + '/' + $skin.id)
        })
    }
} else {
    foreach ($dir in $Path) {
        if (-not (Test-Path $dir)) { continue }
        foreach ($file in (Get-ChildItem $dir -Recurse -Filter $Filter)) {
            if (-not [string]::IsNullOrWhiteSpace($Exclude) -and $file.Name -like $Exclude) { continue }
            [void]$work.Add([pscustomobject]@{ File = $file.FullName; Src = $null; Key = $file.Name })
        }
    }
}

$enc = New-Object System.Text.UTF8Encoding($false)
$changed = 0
$skipped = @()
foreach ($item in $work) {
    $path = $item.File
    if (-not (Test-Path $path)) { $skipped += ($item.Key + ' (model not found: ' + $path + ')'); continue }
    $text = [System.IO.File]::ReadAllText($path, [System.Text.Encoding]::UTF8)
    $newText = $null
    if ($Profile -eq 'none') {
        $newText = Remove-DisplayBlock $text
        if ($null -eq $newText) { continue }
    } elseif ($Profile -eq 'thirdperson') {
        if (-not $item.Src -or -not (Test-Path $item.Src)) { $skipped += ($item.Key + ' (no source model: ' + $item.Src + ')'); continue }
        $srcText = [System.IO.File]::ReadAllText($item.Src, [System.Text.Encoding]::UTF8)
        $tp = Get-ThirdPersonTransform $srcText
        if ($null -eq $tp) { $skipped += ($item.Key + ' (source has no thirdperson_righthand)'); continue }
        $tpLeft = Get-MirroredTransform $tp
        $block = @"
{
    "thirdperson_righthand": $tp,
    "thirdperson_lefthand": $tpLeft,
    "firstperson_righthand": $tp,
    "firstperson_lefthand": $tpLeft,
$genericBlock
}
"@
        $newText = Set-DisplayBlock $text $block
    } else {
        $newText = Set-DisplayBlock $text $handheldBlock
    }
    if ($null -eq $newText) { continue }
    try { $null = $newText | ConvertFrom-Json } catch { $skipped += ($item.Key + ' (invalid json after edit)'); continue }
    if ($Apply) { [System.IO.File]::WriteAllText($path, $newText, $enc) }
    $changed++
    Write-Host ("  " + $(if ($Apply) { 'updated' } else { 'would update' }) + " " + (Split-Path $path -Leaf))
}
Write-Host ("=== " + $Profile + ": " + $changed + " file(s) " + $(if ($Apply) { 'written' } else { 'checked (pass -Apply)' }) + " ===")
if ($skipped.Count -gt 0) {
    Write-Host ("SKIPPED (" + $skipped.Count + "):") -ForegroundColor Yellow
    $skipped | Select-Object -First 10 | ForEach-Object { Write-Host ("    " + $_) }
    exit 1
}
exit 0
