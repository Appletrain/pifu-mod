# Add-MissingParticle.ps1 -- declare a "particle" texture on every model that lacks one.
#
# WHY: the host mod decides whether a skin's model "exists" with
#   SkinClient.isMissing(BakedModel):
#       TextureAtlasSprite particle = model.getParticleIcon();
#       if (particle == null) return false;                 // never happens
#       return MissingTextureAtlasSprite.getLocation().equals(particle.contents().name());
# Minecraft's BakedModel#getParticleIcon() NEVER returns null: when a model declares no "particle"
# texture it returns the missingno sprite, so every such model is reported as missing. The wardrobe
# then shows "missing resource" and refuses to equip it, even though the model is baked and renders
# perfectly. Measured in game (2026-09-28 17:00:45 diagnostic): pifu 111/380 - exactly the 111 models
# that declared a particle texture (plus 5 that inherit one from their wathe: parent).
#
# The fix is the host's own documented template rule: every model declares
#   "particle": "<its own texture>"
# This tool inserts that key into the "textures" block of every model that has a textures block but
# no particle, reusing the first texture value found in that block. Models without a textures block
# inherit it from their parent and are left alone (reported as INHERIT).
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\Add-MissingParticle.ps1            # report only
#   .\tools\Add-MissingParticle.ps1 -Apply     # rewrite the files

param(
    [switch]$Apply,
    [string[]]$Path = @()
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

$enc = New-Object System.Text.UTF8Encoding($false)
$added = 0
$inherit = 0
$skipped = @()
$changed = @()

foreach ($dir in $Path) {
    if (-not (Test-Path $dir)) { continue }
    foreach ($file in (Get-ChildItem $dir -Recurse -Filter *.json)) {
        $text = [System.IO.File]::ReadAllText($file.FullName, [System.Text.Encoding]::UTF8)

        if ($text -notmatch '"textures"\s*:\s*\{') {
            # No textures block of its own: the parent chain supplies one (all shipped parents do).
            $inherit++
            continue
        }
        if ($text -match '"particle"\s*:') {
            continue   # already declared
        }

        # "textures" blocks contain only "key": "value" string pairs, so the first closing brace ends it.
        $block = [regex]::Match($text, '"textures"\s*:\s*\{([^}]*)\}')
        if (-not $block.Success) { $skipped += $file.FullName; continue }
        $inner = $block.Groups[1].Value
        $head = [regex]::Match($text, '"textures"\s*:\s*\{(\s*)')
        $indent = $head.Groups[1].Value

        # Reuse the first texture reference in the block (usually the "0"/"layer0" slot).
        $value = $null
        foreach ($pair in [regex]::Matches($inner, '"([A-Za-z0-9_.\-]+)"\s*:\s*"([^"]+)"')) {
            $value = $pair.Groups[2].Value
            break
        }
        if ($null -eq $value) { $skipped += $file.FullName; continue }

        # Insert right after the opening brace: JSON key order is irrelevant, and this keeps the rest
        # of the file byte-identical.
        $insertAt = $block.Index + $head.Length
        $insertion = '"particle": "' + $value + '",' + $indent
        $newText = $text.Substring(0, $insertAt) + $insertion + $text.Substring($insertAt)

        if ($Apply) {
            [System.IO.File]::WriteAllText($file.FullName, $newText, $enc)
        }
        $added++
        # Display path: drop the resources root when the file lives under it (the normal case), but keep
        # the full path otherwise -- a staging directory outside the project used to make this Substring
        # throw ArgumentOutOfRangeException (2026-09-30, re-importing two hats from a temp staging dir).
        $label = $file.FullName
        if ($label.StartsWith($resRoot, [System.StringComparison]::OrdinalIgnoreCase)) {
            $label = $label.Substring($resRoot.Length).TrimStart('\')
        }
        $changed += [pscustomobject]@{ File = $label; Value = $value }
    }
}

Write-Host ("models given a particle texture: " + $added)
Write-Host ("models that inherit their textures: " + $inherit)
if ($skipped.Count -gt 0) {
    Write-Host ("SKIPPED (no usable texture value): " + $skipped.Count) -ForegroundColor Yellow
    $skipped | Select-Object -First 10 | ForEach-Object { Write-Host ("  " + $_) }
}
foreach ($c in ($changed | Group-Object { Split-Path $_.File -Parent })) {
    Write-Host ("  " + $c.Name + " : " + $c.Count + " file(s)")
}
if ($added -gt 0 -and -not $Apply) {
    Write-Host "re-run with -Apply to rewrite the files" -ForegroundColor Yellow
}
exit $(if ($skipped.Count -gt 0) { 1 } else { 0 })
