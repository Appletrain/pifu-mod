# add-skin.ps1 -- add or remove one weapon skin in the pifu mod (mod id pifu).
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI, and
# non-ASCII characters in this script would swallow the following statement.
# Pass Chinese names through -Zh / -DescZh instead of editing this file.
#
# Add:
#   .\tools\add-skin.ps1 -Type knife -Id efikt_my_blade -Model .\blade.json -Png .\blade.png `
#       -En "My Blade" -Zh "<chinese name>" -DescZh "<one-line intro + author>" -DescEn "One line. (by Efikt)"
# Clone an existing skin of the same type:
#   .\tools\add-skin.ps1 -Type revolver -Id efikt_neon3 -CopyFrom efikt_neon -En "Neon 3" -Zh "<chinese name 3>"
# Remove (full rollback):
#   .\tools\add-skin.ps1 -Type knife -Id efikt_my_blade -Remove
#
# Hard rules (enforced here):
#   * -Id must start with one of the accepted prefixes -- the source mod ships 320 official skins in
#     the very same directory/namespace, so the registrar only accepts ids we own:
#       efikt_  Efikt's submissions (the original 32)
#       pifu_   everything else this pack adopted (skins whose author is not recorded)
#   * -Type is one of knife / revolver / bat / grenade. The GUN model directory is 'revolver'.
#   * Weapon models take no parent (they are rendered by the host skin system, not by hatparent).
#
# A model may reference more than one texture (several shipped skins do). The first reference
# becomes <id>.png and the following ones <id>_2.png, <id>_3.png ...; pass several source images
# with -Png a.png,b.png in the same order as the model's "textures" block.
#
# Texture-only submissions (a model with NO "elements") are rewritten into the pack's flat-sprite
# form: the host weapon template supplies the hand pose and "layer0" supplies the picture. See
# Convert-TextureOnlyModel below -- raw Blockbench exports of such skins say
# "parent": "minecraft:item/generated" with the editor's texture key ("0"), and item/generated only
# draws "layer0", so the skin is invisible in game (that is what happened to knife/pifu_shen_lan).

param(
    [Parameter(Mandatory = $true)][ValidateSet('knife', 'revolver', 'bat', 'grenade')][string]$Type,
    [Parameter(Mandatory = $true)][string]$Id,
    [string]$Model = '',
    [string]$Png = '',
    [string]$InHand = '',
    [string]$En = '',
    [string]$Zh = '',
    [string]$DescEn = '',
    [string]$DescZh = '',
    [string]$TextureSize = '',
    [string]$CopyFrom = '',
    [switch]$Remove,
    [switch]$Force,
    [switch]$NoBuild,
    [string]$JavaHome = ''
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$script:Utf8NoBom = New-Object System.Text.UTF8Encoding($false)
$projectRoot = Split-Path -Parent $PSScriptRoot
$resRoot = Join-Path $projectRoot 'src\main\resources'
$modelDir = Join-Path $resRoot ('assets\starrailexpress\models\item\skins\' + $Type)
$texDir = Join-Path $resRoot ('assets\starrailexpress\textures\item\skins\' + $Type)
$langZh = Join-Path $resRoot 'assets\pifu\lang\zh_cn.json'
$langEn = Join-Path $resRoot 'assets\pifu\lang\en_us.json'

$TEX_NAMESPACE = 'starrailexpress'
$TEX_BASE_PATH = 'item/skins/' + $Type + '/'
# Prefixes the registrar accepts (keep in sync with PifuSkinRegistrar.WEAPON_ID_PREFIXES).
$SKIN_ID_PREFIXES = @('efikt_', 'pifu_')
# Where a texture-only model gets its geometry from: the host weapon templates are
# "parent: item/generated + a hand pose" (checked inside wathe-1.3.2-1.21.1.jar), so a "layer0"
# sprite alone renders the skin correctly in every display context.
$TEXTURE_ONLY_PARENTS = @{
    knife    = 'wathe:item/template_knife'
    revolver = 'wathe:item/revolver'
    bat      = 'wathe:item/bat'
    grenade  = 'wathe:item/small_item'
}

function Test-SkinIdPrefix {
    param([string]$Value)
    foreach ($p in $SKIN_ID_PREFIXES) { if ($Value.StartsWith($p)) { return $true } }
    return $false
}

function Read-Utf8 { param([string]$Path) return [System.IO.File]::ReadAllText($Path, [System.Text.Encoding]::UTF8) }
function Write-Utf8 { param([string]$Path, [string]$Text) [System.IO.File]::WriteAllText($Path, $Text, $script:Utf8NoBom) }
function JsonText { param([string]$Value) return ('"' + ($Value -replace '\\', '\\' -replace '"', '\"') + '"') }
# Keep whatever line ending the file already uses, so add+remove round-trips byte for byte.
function Get-Newline { param([string]$Text) if ($Text.Contains("`r`n")) { return "`r`n" } return "`n" }

function Get-PngSize {
    param([string]$Path)
    $img = [System.Drawing.Image]::FromFile($Path)
    try { return @([int]$img.Width, [int]$img.Height) } finally { $img.Dispose() }
}

# Ordered, unique texture references inside the model's "textures" block.
# Accepts BOTH shapes seen in the wild:
#   * namespaced refs, e.g. "starrailexpress:item/skins/knife/efikt_katana" (what the older exports use)
#   * bare names, e.g. "Ice_Wand" -- raw Blockbench exports write the texture's name in the project
# Values starting with '#' point at another key inside the same block and are skipped.
function Get-TextureRefs {
    param([string]$Text)
    $refs = New-Object System.Collections.ArrayList
    $m = [regex]::Match($Text, '"textures"\s*:\s*\{[^}]*\}')
    if (-not $m.Success) { return $refs }
    foreach ($hit in [regex]::Matches($m.Value, '"[A-Za-z0-9_.\-]+"\s*:\s*"([^"#][^"]*)"')) {
        $v = $hit.Groups[1].Value
        if (-not $refs.Contains($v)) { [void]$refs.Add($v) }
    }
    return $refs
}

# Rewrite the model's texture references through an explicit old -> new mapping.
function Set-TextureRefs {
    param([string]$Text, [string[]]$OldRefs, [string[]]$NewRefs)
    $m = [regex]::Match($Text, '"textures"\s*:\s*\{[^}]*\}')
    if (-not $m.Success) { return $Text }
    $block = $m.Value
    for ($i = 0; $i -lt $OldRefs.Count; $i++) {
        $block = $block.Replace('"' + $OldRefs[$i] + '"', (JsonText $NewRefs[$i]))
    }
    return $Text.Substring(0, $m.Index) + $block + $Text.Substring($m.Index + $m.Length)
}

function Ensure-TextureSize {
    param([string]$Text, [int]$W, [int]$H)
    if ($Text.Contains('"texture_size"')) { return $Text }
    $i = $Text.IndexOf('{')
    if ($i -lt 0) { throw 'model is not a JSON object' }
    return $Text.Substring(0, $i + 1) + "`n`t" + (JsonText 'texture_size') + ": [$W, $H]," + $Text.Substring($i + 1)
}

# The generated in-hand variant must NOT carry its own display block: the host mod renders
# "<id>_in_hand" when the weapon is held, and the base model already holds the hand pose. An empty
# override here would replace that pose with whatever we put in this file -- which is how the
# 2026-09-28 batch ended up with the hat pack's generic offsets ([0,3,0] / scale 0.7) and looked
# wrong in hand. Inherit instead; pass -InHand with a real authored model when you have one.
function New-InHandModel {
    param([string]$Base)
    return @"
{
  "parent": "$Base"
}
"@
}

# Rewrite a texture-only submission (no "elements") into the pack's flat-sprite form.
#
# Why: Blockbench exports of a skin that is just a picture come out as
#   { "parent": "minecraft:item/generated", "textures": { "0": "<the picture>", ... }, "display": ... }
# -- no cubes at all. "minecraft:item/generated" draws only the "layer0" key, so the model ends up
# EMPTY and the skin is invisible in game (this is exactly why knife/pifu_shen_lan showed nothing).
# The other texture-only skins in this pack (efikt_rulebreaker and friends) instead inherit a host
# weapon template -- which is "item/generated + a hand pose" -- and name their picture "layer0".
# Do the same, and drop the author's display block so the pose matches every other skin of the type.
function Convert-TextureOnlyModel {
    param([string]$Text, [string]$SkinType, [string[]]$Refs)
    if ($Text -match '"elements"') { return $Text }
    $parent = $TEXTURE_ONLY_PARENTS[$SkinType]
    if ([string]::IsNullOrWhiteSpace($parent)) { throw ("no texture-only template known for type " + $SkinType) }
    if ($Refs.Count -gt 1) {
        Write-Warning ("a texture-only model can only use one picture; keeping '" + $Refs[0] + "' and ignoring " + ($Refs.Count - 1) + " more")
    }
    $nl = Get-Newline $Text
    $lines = @(
        '{',
        ('  ' + (JsonText 'parent') + ': ' + (JsonText $parent) + ','),
        ('  ' + (JsonText 'textures') + ': {'),
        ('    ' + (JsonText 'particle') + ': ' + (JsonText $Refs[0]) + ','),
        ('    ' + (JsonText 'layer0') + ': ' + (JsonText $Refs[0])),
        '  }',
        '}'
    )
    return (($lines -join $nl) + $nl)
}

# Append key/value pairs to a flat JSON object without reformatting the rest of the file.
# An ordered dictionary is used on purpose: passing nested arrays here silently produced
# mangled keys, because in PowerShell 'a.' + $x, $y parses as 'a.' + ($x, $y), and
# string + array concatenates the array's elements with spaces into one string.
function Add-JsonEntries {
    param([string]$Path, [System.Collections.Specialized.OrderedDictionary]$Entries)
    $text = (Read-Utf8 $Path).TrimEnd()
    if (-not $text.EndsWith('}')) { throw "not a JSON object: $Path" }
    $body = $text.Substring(0, $text.Length - 1).TrimEnd()
    $sep = ','
    if ($body.EndsWith('{')) { $sep = '' }
    elseif ($body.EndsWith(',')) { $sep = '' }
    $lines = @()
    foreach ($key in $Entries.Keys) {
        $lines += ('  ' + (JsonText ([string]$key)) + ': ' + (JsonText ([string]$Entries[$key])))
    }
    $nl = Get-Newline $text
    Write-Utf8 $Path ($body + $sep + $nl + ($lines -join (',' + $nl)) + $nl + '}' + $nl)
}

function Remove-JsonEntries {
    param([string]$Path, [string[]]$Keys)
    $raw = Read-Utf8 $Path
    $nl = Get-Newline $raw
    $lines = $raw -split "`r?`n"
    $out = New-Object System.Collections.ArrayList
    foreach ($line in $lines) {
        $drop = $false
        foreach ($k in $Keys) {
            if ($line -match ('^\s*' + [regex]::Escape((JsonText $k)) + '\s*:')) { $drop = $true }
        }
        if (-not $drop) { [void]$out.Add($line) }
    }
    $joined = ($out -join $nl)
    $commaRx = ',\s*' + [regex]::Escape($nl) + '(\s*)\}'
    $joined = [regex]::Replace($joined, $commaRx, ($nl + '$1}'))
    Write-Utf8 $Path ($joined.TrimEnd() + $nl)
}

function Invoke-Build {
    if ($NoBuild) { return }
    $jdkHome = $JavaHome
    if ([string]::IsNullOrWhiteSpace($jdkHome)) { $jdkHome = $env:JAVA_HOME }
    if ([string]::IsNullOrWhiteSpace($jdkHome)) {
    $javacCmd = Get-Command javac -ErrorAction SilentlyContinue
    if ($null -ne $javacCmd) { $jdkHome = Split-Path (Split-Path $javacCmd.Source -Parent) -Parent }
}
    if (-not [string]::IsNullOrWhiteSpace($jdkHome)) { $env:JAVA_HOME = $jdkHome }
    Write-Host ("building (JAVA_HOME=" + $env:JAVA_HOME + ") ...")
    Push-Location $projectRoot
    try { & .\gradlew.bat --offline --no-daemon build } finally { Pop-Location }
    if ($LASTEXITCODE -ne 0) { throw 'gradle build failed -- see the output above' }
    $jar = Get-ChildItem (Join-Path $projectRoot 'build\libs') -Filter 'pifu-*.jar' |
        Where-Object { $_.Name -notlike '*-sources.jar' } |
        Sort-Object LastWriteTime -Descending | Select-Object -First 1
    if ($null -ne $jar) {
        Write-Host ("jar: " + $jar.FullName + "  sha256=" + (Get-FileHash $jar.FullName -Algorithm SHA256).Hash)
    }
}

# ------------------------------------------------------------------ validate id
if ($Id -cnotmatch '^[a-z0-9_.-]+$') {
    throw "invalid id '$Id': lower-case [a-z0-9_.-] only (no namespace, no slash, case sensitive)"
}
if (-not (Test-SkinIdPrefix $Id)) {
    throw ("invalid id '" + $Id + "': must start with one of " + ($SKIN_ID_PREFIXES -join ', ') + " (the source mod ships official skins in the same directory)")
}

$baseModel = Join-Path $modelDir ($Id + '.json')
$handModel = Join-Path $modelDir ($Id + '_in_hand.json')
$outPng = Join-Path $texDir ($Id + '.png')
$nameKey = 'screen.sre.skins.' + $Type + '.' + $Id + '.name'
$descKey = 'screen.sre.skins.' + $Type + '.' + $Id + '.desc'

# ------------------------------------------------------------------ remove
# Author-verbatim geometry (written only when vanilla cannot parse the submission; see the split below).
$geometryModel = Join-Path $resRoot ('assets\pifu\geometry\' + $Type + '\' + $Id + '.json')
if ($Remove) {
    $removed = 0
    foreach ($p in @($baseModel, $handModel, $outPng, ($outPng + '.mcmeta'), $geometryModel)) {
        if (Test-Path $p) { Remove-Item $p -Force; $removed++; Write-Host ("deleted " + $p.Replace($projectRoot, '')) }
    }
    foreach ($extra in (Get-ChildItem $texDir -File | Where-Object { $_.Name -like ($Id + '_*.png*') })) {
        Remove-Item $extra.FullName -Force; $removed++
    }
    Remove-JsonEntries $langZh @($nameKey, $descKey)
    Remove-JsonEntries $langEn @($nameKey, $descKey)
    Write-Host ("removed weapon skin '" + $Type + "/" + $Id + "' (" + $removed + " files) plus its lang entries")
    Invoke-Build
    exit 0
}

# ------------------------------------------------------------------ add
foreach ($p in @($baseModel, $handModel, $outPng)) {
    if ((Test-Path $p) -and (-not $Force)) { throw "already exists: $p (use -Force to overwrite)" }
}

$srcModel = ''
$srcHand = ''
$srcPngs = @()

if (-not [string]::IsNullOrWhiteSpace($CopyFrom)) {
    if (-not (Test-SkinIdPrefix $CopyFrom)) { throw "-CopyFrom must be one of our own skins (prefix $($SKIN_ID_PREFIXES -join ' / ')) of type $Type" }
    $srcModel = Join-Path $modelDir ($CopyFrom + '.json')
    if (-not (Test-Path $srcModel)) { throw "no such $Type skin to copy: $CopyFrom" }
    $candidateHand = Join-Path $modelDir ($CopyFrom + '_in_hand.json')
    if (Test-Path $candidateHand) { $srcHand = $candidateHand }
    $refs = @(Get-TextureRefs (Read-Utf8 $srcModel))
    if ($refs.Count -eq 0) { throw "'$CopyFrom' has no textures block to copy" }
    $list = New-Object System.Collections.ArrayList
    foreach ($r in $refs) {
        $base = $r.Substring($r.LastIndexOf('/') + 1)
        $candidate = Join-Path $texDir ($base + '.png')
        if (-not (Test-Path $candidate)) { throw "cannot find texture '$base.png' referenced by '$CopyFrom'" }
        [void]$list.Add($candidate)
    }
    $srcPngs = $list.ToArray()
} else {
    if ([string]::IsNullOrWhiteSpace($Model) -or [string]::IsNullOrWhiteSpace($Png)) {
        throw 'need -Model <json> and -Png <png>, or -CopyFrom <existing efikt_ id of the same type>'
    }
    if (-not (Test-Path $Model)) { throw "model not found: $Model" }
    $srcModel = (Resolve-Path $Model).Path
    $pngList = New-Object System.Collections.ArrayList
    foreach ($one in ($Png -split ',')) {
        $trimmed = $one.Trim()
        if ([string]::IsNullOrWhiteSpace($trimmed)) { continue }
        if (-not (Test-Path $trimmed)) { throw "png not found: $trimmed" }
        [void]$pngList.Add((Resolve-Path $trimmed).Path)
    }
    $srcPngs = $pngList.ToArray()
    if (-not [string]::IsNullOrWhiteSpace($InHand)) {
        if (-not (Test-Path $InHand)) { throw "in-hand model not found: $InHand" }
        $srcHand = (Resolve-Path $InHand).Path
    }
}

$oldRefs = @(Get-TextureRefs (Read-Utf8 $srcModel))
if ($oldRefs.Count -eq 0) { throw 'the base model has no "textures" block' }
if ($srcPngs.Count -ne $oldRefs.Count) {
    throw ("the base model references " + $oldRefs.Count + " texture(s) but " + $srcPngs.Count + " png(s) were given; pass them in the same order, comma separated (e.g. -Png a.png,b.png)")
}

$newRefs = @()
for ($i = 0; $i -lt $oldRefs.Count; $i++) {
    $suffix = ''
    if ($i -gt 0) { $suffix = '_' + ($i + 1) }
    $newRefs += ($TEX_NAMESPACE + ':' + $TEX_BASE_PATH + $Id + $suffix)
}

$size = Get-PngSize $srcPngs[0]
$tw = $size[0]
$th = $size[1]
if (-not [string]::IsNullOrWhiteSpace($TextureSize)) {
    $parts = $TextureSize.Split('x')
    if ($parts.Count -ne 2) { throw "-TextureSize must look like 64x64" }
    $tw = [int]$parts[0]
    $th = [int]$parts[1]
}

$baseText = Set-TextureRefs (Read-Utf8 $srcModel) $oldRefs $newRefs
if ($baseText.Contains('hats:item/hatparent')) {
    throw 'the source model is parented to a hat model; weapon skins must not inherit hatparent'
}
if ($baseText -match '"elements"') {
    $baseText = Ensure-TextureSize $baseText $tw $th
} else {
    $baseText = Convert-TextureOnlyModel $baseText $Type $newRefs
    Write-Host ("texture-only model (no elements): parented to " + $TEXTURE_ONLY_PARENTS[$Type] + " and drawn through layer0")
}

# Minecraft rejects the WHOLE model for any angle outside -45/-22.5/0/22.5/45 (that is exactly what broke
# efikt_katana: "Invalid rotation 90.0 found, only -45/-22.5/0/22.5/45 allowed"). 2026-10-03: instead of
# shipping a model that cannot load -- or editing the author's numbers -- the elements move into an
# author-verbatim geometry file and are baked into quads by PifuMeshModel, which has no angle limit at all
# (the same approach habitrain_skins uses in ClawMeshModel). The base then keeps display/textures/particle.
$allowedAngles = @(-45.0, -22.5, 0.0, 22.5, 45.0)
$badAngles = @()
foreach ($m in [regex]::Matches($baseText, '"angle"\s*:\s*(-?[0-9.]+)')) {
    $v = [double]$m.Groups[1].Value
    if ($allowedAngles -notcontains $v) { $badAngles += $v }
}
# Coordinates outside [-16, 32] are rejected by the loader the same way ("'from'/'to' specifier exceeds
# the allowed boundaries"), so they must trigger the split too.
$badCoords = @()
foreach ($m in [regex]::Matches($baseText, '"(?:from|to)"\s*:\s*\[([^\]]*)\]')) {
    foreach ($n in [regex]::Matches($m.Groups[1].Value, '-?[0-9]+(?:\.[0-9]+)?')) {
        $value = [double]$n.Value
        if ($value -lt -16.0 -or $value -gt 32.0) { $badCoords += $value }
    }
}
if ((($badAngles.Count -gt 0) -or ($badCoords.Count -gt 0)) -and ($baseText -match '"elements"')) {
    $staged = Join-Path ([System.IO.Path]::GetTempPath()) ('pifu-split-' + $Id + '.json')
    Write-Utf8 $staged $baseText
    & (Join-Path $PSScriptRoot 'Split-ModelGeometry.ps1') -Model $staged `
            -ModelId ($TEX_NAMESPACE + ':' + $TEX_BASE_PATH + $Id) `
            -Geometry $geometryModel -Base $baseModel
    if (Test-Path $staged) { Remove-Item $staged -Force }
    $baseText = Read-Utf8 $baseModel
    $reasons = @()
    if ($badAngles.Count -gt 0) { $reasons += ('angle(s) ' + (($badAngles | Sort-Object -Unique) -join ', ')) }
    if ($badCoords.Count -gt 0) { $reasons += ('coordinate(s) ' + (($badCoords | Sort-Object -Unique) -join ', ')) }
    Write-Host ("vanilla rejects " + ($reasons -join ' and ') +
            " -> those elements moved to " + $geometryModel.Replace($projectRoot, '') +
            " (drawn by PifuMeshModel, no angle/bounds limit); the base keeps every element vanilla can parse, plus display/textures/particle")
} elseif (Test-Path $geometryModel) {
    # Re-importing a submission that no longer needs the split (the author baked the rotations, or the
    # coordinates were fixed) must not leave the old geometry behind: PifuMeshModel would keep adding it
    # on top of the new base and the model would draw twice.
    Remove-Item $geometryModel -Force
    Write-Host ("removed stale geometry file " + $geometryModel.Replace($projectRoot, '') + " (this model no longer needs a split)")
}
Write-Utf8 $baseModel $baseText
Write-Host ("wrote " + $baseModel.Replace($projectRoot, ''))

# The in-hand model must point at the base model in BOTH cases. This used to be declared inside the
# -InHand branch only, so a skin imported without -InHand got "parent": "" (a broken, unloadable
# in-hand model). Hoisted here on purpose -- keep it above the branch.
$newParent = $TEX_NAMESPACE + ':' + $TEX_BASE_PATH + $Id
if (-not [string]::IsNullOrWhiteSpace($srcHand)) {
    $handText = Set-TextureRefs (Read-Utf8 $srcHand) $oldRefs $newRefs
    if ($handText -match '"parent"\s*:\s*"[^"]*"') {
        $handText = [regex]::Replace($handText, '"parent"\s*:\s*"[^"]*"', ((JsonText 'parent') + ': ' + (JsonText $newParent)), 1)
    } else {
        $i = $handText.IndexOf('{')
        $handText = $handText.Substring(0, $i + 1) + "`n`t" + (JsonText 'parent') + ': ' + (JsonText $newParent) + ',' + $handText.Substring($i + 1)
    }
    Write-Utf8 $handModel $handText
} else {
    Write-Utf8 $handModel (New-InHandModel $newParent)
}
Write-Host ("wrote " + $handModel.Replace($projectRoot, ''))

for ($i = 0; $i -lt $srcPngs.Count; $i++) {
    $suffix = ''
    if ($i -gt 0) { $suffix = '_' + ($i + 1) }
    $dest = Join-Path $texDir ($Id + $suffix + '.png')
    Copy-Item $srcPngs[$i] $dest -Force
    Write-Host ("copied texture -> " + $dest.Replace($projectRoot, ''))
    $mcSrc = $srcPngs[$i] + '.mcmeta'
    if (Test-Path $mcSrc) {
        Copy-Item $mcSrc ($dest + '.mcmeta') -Force
    } elseif (Test-Path ($dest + '.mcmeta')) {
        Remove-Item ($dest + '.mcmeta') -Force
    }
}

$enName = $En
if ([string]::IsNullOrWhiteSpace($enName)) { $enName = $Id }
$zhName = $Zh
if ([string]::IsNullOrWhiteSpace($zhName)) { $zhName = $enName }

if (-not (Read-Utf8 $langZh).Contains((JsonText $nameKey) + ':')) {
    $zhEntries = [ordered]@{}
    $zhEntries[$nameKey] = $zhName
    $zhEntries[$descKey] = $DescZh
    Add-JsonEntries $langZh $zhEntries
}
if (-not (Read-Utf8 $langEn).Contains((JsonText $nameKey) + ':')) {
    $enEntries = [ordered]@{}
    $enEntries[$nameKey] = $enName
    $enEntries[$descKey] = $DescEn
    Add-JsonEntries $langEn $enEntries
}

Write-Host ""
Write-Host ("weapon skin '" + $Type + "/" + $Id + "' added: model=" + ($TEX_NAMESPACE + ':' + $TEX_BASE_PATH + $Id) + "  texture=" + $tw + "x" + $th + "  refs=" + $oldRefs.Count)
Write-Host ("zh=" + $zhName + "  en=" + $enName)
Write-Host "unlock it with: /hlt skins unlock <player> $Type $Id"
Invoke-Build
