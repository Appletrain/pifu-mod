# Split-ModelGeometry.ps1 -- split a submission that Minecraft cannot parse into two files.
#
# Why: vanilla rejects the WHOLE model for a rotation it cannot express. Measured in the 1.21.1 client jar:
#     Invalid rotation <angle> found, only -45/-22.5/0/22.5/45 allowed
#     Invalid rotation axis: <axis>
#     'from'/'to' specifier exceeds the allowed boundaries
# So the elements move into assets/pifu/geometry/<type>/<id>.json (drawn by PifuMeshModel, which builds the
# quads itself -- same approach as habitrain_skins' ClawMeshModel) and the base model keeps only
# display/textures/particle. Text surgery only: the element text is copied verbatim, so no value changes.
#
# Usage:
#   .\Split-ModelGeometry.ps1 -Model <model text path> -ModelId <namespace:item/skins/type/id> `
#                             -Geometry <geometry output path> -Base <base output path>
param(
    [Parameter(Mandatory = $true)][string]$Model,
    [Parameter(Mandatory = $true)][string]$ModelId,
    [Parameter(Mandatory = $true)][string]$Geometry,
    [Parameter(Mandatory = $true)][string]$Base
)

$ErrorActionPreference = 'Stop'
$Utf8NoBom = New-Object System.Text.UTF8Encoding($false)

function Read-Utf8 { param([string]$Path) return [System.IO.File]::ReadAllText($Path, [System.Text.Encoding]::UTF8) }
function Write-Utf8 { param([string]$Path, [string]$Text) [System.IO.File]::WriteAllText($Path, $Text, $script:Utf8NoBom) }

function Get-ArrayText {
    # Returns the text of the JSON array that follows "key" (brackets matched, strings respected).
    param([string]$Text, [string]$Key)
    $match = [regex]::Match($Text, '"' + [regex]::Escape($Key) + '"\s*:\s*\[')
    if (-not $match.Success) { return $null }
    $start = $match.Index + $match.Length - 1
    $depth = 0
    $inString = $false
    $escaped = $false
    for ($i = $start; $i -lt $Text.Length; $i++) {
        $c = $Text[$i]
        if ($inString) {
            if ($escaped) { $escaped = $false }
            elseif ($c -eq '\') { $escaped = $true }
            elseif ($c -eq '"') { $inString = $false }
            continue
        }
        if ($c -eq '"') { $inString = $true; continue }
        if ($c -eq '[') { $depth++ }
        elseif ($c -eq ']') {
            $depth--
            if ($depth -eq 0) { return $Text.Substring($start, $i - $start + 1) }
        }
    }
    throw "unbalanced array after `"$Key`""
}

function Get-ObjectText {
    param([string]$Text, [string]$Key)
    $match = [regex]::Match($Text, '"' + [regex]::Escape($Key) + '"\s*:\s*\{')
    if (-not $match.Success) { return $null }
    $start = $match.Index + $match.Length - 1
    $depth = 0
    $inString = $false
    $escaped = $false
    for ($i = $start; $i -lt $Text.Length; $i++) {
        $c = $Text[$i]
        if ($inString) {
            if ($escaped) { $escaped = $false }
            elseif ($c -eq '\') { $escaped = $true }
            elseif ($c -eq '"') { $inString = $false }
            continue
        }
        if ($c -eq '"') { $inString = $true; continue }
        if ($c -eq '{') { $depth++ }
        elseif ($c -eq '}') {
            $depth--
            if ($depth -eq 0) { return $Text.Substring($start, $i - $start + 1) }
        }
    }
    throw "unbalanced object after `"$Key`""
}

function Remove-KeyArray {
    # Removes the whole `"key": [ ... ]` entry (key included) by text only, plus one separating comma.
    param([string]$Text, [string]$Key, [string]$ArrayText)
    $match = [regex]::Match($Text, '"' + [regex]::Escape($Key) + '"\s*:\s*\[')
    if (-not $match.Success) { throw "entry `"$Key`" not found" }
    $start = $match.Index
    $end = $Text.IndexOf($ArrayText, $start)
    if ($end -lt 0) { throw "array text for `"$Key`" not found" }
    $end += $ArrayText.Length
    $before = $Text.Substring(0, $start).TrimEnd()
    $after = $Text.Substring($end).TrimStart()
    if ($after.StartsWith(',')) {
        $after = $after.Substring(1).TrimStart()
    } elseif ($before.EndsWith(',')) {
        $before = $before.Substring(0, $before.Length - 1)
    }
    return $before + $after
}

function Split-ElementTexts {
    # Splits a JSON array of objects into its top-level object texts (verbatim, no re-serialisation).
    param([string]$ArrayText)
    $list = New-Object System.Collections.ArrayList
    $depth = 0
    $start = -1
    $inString = $false
    $escaped = $false
    for ($i = 0; $i -lt $ArrayText.Length; $i++) {
        $c = $ArrayText[$i]
        if ($inString) {
            if ($escaped) { $escaped = $false }
            elseif ($c -eq '\') { $escaped = $true }
            elseif ($c -eq '"') { $inString = $false }
            continue
        }
        if ($c -eq '"') { $inString = $true; continue }
        if ($c -eq '{') {
            if ($depth -eq 0) { $start = $i }
            $depth++
        } elseif ($c -eq '}') {
            $depth--
            if ($depth -eq 0 -and $start -ge 0) {
                [void]$list.Add($ArrayText.Substring($start, $i - $start + 1))
                $start = -1
            }
        }
    }
    return $list
}

function Test-ElementLegal {
    # True when Minecraft itself can parse this element. Java models spell a rotation as
    # {angle, axis, origin}; a bbmodel-style Euler array is legal only when exactly one component is
    # non-zero and that value is whitelisted. Coordinates must stay inside [-16, 32], which the loader
    # also enforces ("'from'/'to' specifier exceeds the allowed boundaries"). Anything that fails goes
    # to the geometry file, where PifuMeshModel builds the quads and no such rule exists.
    param([string]$ElementText)
    foreach ($m in [regex]::Matches($ElementText, '"(?:from|to)"\s*:\s*\[([^\]]*)\]')) {
        foreach ($n in [regex]::Matches($m.Groups[1].Value, '-?[0-9]+(?:\.[0-9]+)?')) {
            $value = [double]$n.Value
            if ($value -lt -16.0 -or $value -gt 32.0) { return $false }
        }
    }
    $array = [regex]::Match($ElementText, '"rotation"\s*:\s*\[([^\]]*)\]')
    if ($array.Success) {
        $values = @()
        foreach ($m in [regex]::Matches($array.Groups[1].Value, '-?[0-9]+(?:\.[0-9]+)?')) {
            $values += [double]$m.Value
        }
        $active = @($values | Where-Object { [Math]::Abs($_) -gt 1.0E-6 })
        if ($active.Count -ne 1) { return $false }
        return ($script:AllowedAngles -contains $active[0])
    }
    # Blockbench also writes a Euler-object rotation: "rotation": {"x": .., "y": .., "z": .., "origin": [..]}.
    # Vanilla only knows {angle, axis, origin}, so any object carrying x/y/z is illegal as well -- checking
    # only array-style rotations used to leave these in the base model and the whole model failed to load.
    $objectRotation = [regex]::Match($ElementText, '"rotation"\s*:\s*\{[^}]*"(?:x|y|z)"\s*:')
    if ($objectRotation.Success) { return $false }
    $angles = [regex]::Matches($ElementText, '"angle"\s*:\s*(-?[0-9]+(?:\.[0-9]+)?)')
    if ($angles.Count -eq 0) { return $true }
    foreach ($m in $angles) {
        if ($script:AllowedAngles -notcontains [double]$m.Groups[1].Value) { return $false }
    }
    return $true
}

if (-not (Test-Path $Model)) { throw "model not found: $Model" }
$AllowedAngles = @(-45.0, -22.5, 0.0, 22.5, 45.0)
$text = Read-Utf8 $Model
$elements = Get-ArrayText $text 'elements'
if ($null -eq $elements) { throw 'the model has no "elements" array to split out' }
$textures = Get-ObjectText $text 'textures'
if ($null -eq $textures) { throw 'the model has no "textures" object' }

$eol = if ($text.Contains("`r`n")) { "`r`n" } else { "`n" }

# Everything vanilla can parse STAYS in the base model -- including the author's own metadata keys
# (name/shade/color/...), so the baked model the host and any element-reading logic sees is exactly what
# the author's own export would have contained. Only the elements vanilla rejects move to the geometry.
$legal = New-Object System.Collections.ArrayList
$illegal = New-Object System.Collections.ArrayList
foreach ($elementText in (Split-ElementTexts $elements)) {
    if (Test-ElementLegal $elementText) { [void]$legal.Add($elementText) } else { [void]$illegal.Add($elementText) }
}
if ($illegal.Count -eq 0) {
    throw 'no element in this model is illegal for Minecraft; there is nothing to split'
}

$geometryText = '{' + $eol +
        "`t" + '"model": ' + ('"' + $ModelId + '"') + ',' + $eol +
        "`t" + '"textures": ' + $textures + ',' + $eol +
        "`t" + '"elements": [' + $eol + "`t`t" + (($illegal.ToArray()) -join (',' + $eol + "`t`t")) + $eol + "`t]" + $eol +
        '}' + $eol
foreach ($directory in @([System.IO.Path]::GetDirectoryName($Geometry), [System.IO.Path]::GetDirectoryName($Base))) {
    if (-not (Test-Path $directory)) { New-Item -ItemType Directory -Force -Path $directory | Out-Null }
}
Write-Utf8 $Geometry $geometryText

$baseText = $text
if ($legal.Count -gt 0) {
    $legalArray = '[' + $eol + "`t`t" + (($legal.ToArray()) -join (',' + $eol + "`t`t")) + $eol + "`t]"
    $baseText = $baseText.Replace($elements, $legalArray)
} else {
    $baseText = Remove-KeyArray $text 'elements' $elements
}
if ($baseText -notmatch '"particle"\s*:') {
    # The wardrobe decides "has a model" from BakedModel#getParticleIcon(); without a particle key it gets
    # the missingno sprite back and reports the skin as missing. Add it as wiring (never a value change).
    $first = [regex]::Match($textures, '"([^"]+)"\s*:\s*"([^"]+)"')
    if ($first.Success) {
        $inject = '"particle": "' + $first.Groups[2].Value + '",' + $eol + "`t"
        $index = $baseText.IndexOf($textures)
        $baseText = $baseText.Insert($index, $inject)
        Write-Host 'added a "particle" key (the wardrobe existence test needs one)'
    }
}
Write-Utf8 $Base $baseText

Write-Host ('split: geometry (illegal elements only) -> ' + $Geometry + '  [' + $illegal.Count + ' element(s)]')
Write-Host ('       base (legal elements kept)     -> ' + $Base + '  [' + $legal.Count + ' element(s) kept]')
