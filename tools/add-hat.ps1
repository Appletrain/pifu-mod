# add-hat.ps1 -- add or remove one hat in the pifu mod (mod id pifu).
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI, and
# non-ASCII characters in this script would swallow the following statement.
# Pass Chinese names through the -Zh parameter instead of editing this file.
#
# Add (from your own Blockbench export):
#   .\tools\add-hat.ps1 -Id my_hat -Model .\my_hat.json -Png .\my_hat.png -En "My Hat" -Zh "<chinese name>" -Rarity RARE
# Add a BACK accessory (worn on the torso instead of the head, e.g. a backpack or a chibi figure):
#   .\tools\add-hat.ps1 -Id my_back -Model .\my_back.json -Png .\my_back.png -En "My Back Item" -Zh "<chinese name>" -Rarity EPIC -Anchor body
# Add an ANIMATED hat (several poses exported as separate models, played frame by frame):
#   .\tools\add-hat.ps1 -Id my_anim -Model .\pose0.json -Frames .\pose1.json,.\pose2.json -Png .\my_anim.png -En "My Anim" -Zh "<chinese name>" -Rarity EPIC
#   -> writes my_anim.json (frame 0) plus my_anim__f1.json / my_anim__f2.json; all frames share one texture.
#      Speed/loop live in config/pifu.json (hatFrameTicksPerFrame / hatFramePingPong / enableHatFrameAnimation).
# Clone an existing hat:
#   .\tools\add-hat.ps1 -Id my_hat2 -CopyFrom crown -En "My Hat 2" -Zh "<chinese name 2>"
# Remove (full rollback):
#   .\tools\add-hat.ps1 -Id my_hat -Remove
#
# -Anchor body writes "hats:anchor": "body" into the base model, which is what makes the mod attach the
# model to the player's torso (it no longer follows head rotation). -Anchor head / omitted = the default
# head anchor and, per the authoring spec 3.4, the key is then not written at all.
#
# What it maintains (you never hand-edit these):
#   assets/hats/models/item/<id>.json            base model   (parent normalised to hats:item/hatparent)
#   assets/hats/models/item/<id>_in_hand.json    hand model   (parent -> the base model)
#   assets/hats/textures/item/hats/<id>.png      texture      (+ <id>.png.mcmeta when animated)
#   assets/hats/lang/{zh_cn,en_us}.json          item.hats.<id> + screen.sre.skins.hat.<id>.name
#   data/hats/rarity/hat_rarity.json             <id>: COMMON|UNCOMMON|RARE|EPIC|MYTHIC
#
# -Rarity MYTHIC = RED quality (the host's SkinQuality.RED). Owner rule, 2026-10-05: red-quality
# entries never enter any crate pool (the prismatic crate included) -- the server owner adds them by
# hand in Mod Menu -> crate management. The named list lives in
# src/main/java/com/pifu/compat/CratePoolAutoConfig.java (MANUAL_ONLY).
#
# A model may reference more than one texture. The first reference becomes <id>.png and the
# following ones <id>_2.png, <id>_3.png ...; pass several source images with -Png a.png,b.png
# in the same order as the model's "textures" block.

param(
    [Parameter(Mandatory = $true)][string]$Id,
    [string]$Model = '',
    [string]$Png = '',
    [string]$InHand = '',
    [string]$En = '',
    [string]$Zh = '',
    [string]$Rarity = 'COMMON',
    [string]$TextureSize = '',
    [ValidateSet('', 'head', 'body')][string]$Anchor = '',
    [string]$Frames = '',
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
$modelDir = Join-Path $resRoot 'assets\hats\models\item'
$texDir = Join-Path $resRoot 'assets\hats\textures\item\hats'
$langZh = Join-Path $resRoot 'assets\hats\lang\zh_cn.json'
$langEn = Join-Path $resRoot 'assets\hats\lang\en_us.json'
$rarityFile = Join-Path $resRoot 'data\hats\rarity\hat_rarity.json'

$BLACKLIST = @('hatparent', 'hatparent2', 'simplehats_icon', 'haticon')
$RARITIES = @('COMMON', 'UNCOMMON', 'RARE', 'EPIC', 'MYTHIC')
$TEX_NAMESPACE = 'hats'
$TEX_BASE_PATH = 'item/hats/'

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
#   * namespaced refs, e.g. "hats:item/hats/crown" (the older exports)
#   * bare names, e.g. "block/texture", "Croissant" or "Desktop/.../fu" -- what a raw Blockbench
#     export writes (one 2026-09-28 batch failed to import because of this)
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

function Ensure-Parent {
    param([string]$Text, [string]$Parent)
    if ($Text.Contains('"parent"')) { return $Text }
    # A self-positioning model (own display.head) is left alone: its child display wins anyway.
    if ($Text.Contains('"head"')) { return $Text }
    $i = $Text.IndexOf('{')
    if ($i -lt 0) { throw 'model is not a JSON object' }
    return $Text.Substring(0, $i + 1) + "`n`t" + (JsonText 'parent') + ': ' + (JsonText $Parent) + ',' + $Text.Substring($i + 1)
}

function Ensure-Anchor {
    param([string]$Text, [string]$Value)
    # The mod reads this key itself (HatAnchorHelper) and Minecraft ignores the unknown field.
    # "body" = attach to the torso (back accessory); "head" is the implicit default.
    if ($Text -match '"hats:anchor"\s*:\s*"[^"]*"') {
        return [regex]::Replace($Text, '"hats:anchor"\s*:\s*"[^"]*"', ((JsonText 'hats:anchor') + ': ' + (JsonText $Value)), 1)
    }
    $i = $Text.IndexOf('{')
    if ($i -lt 0) { throw 'model is not a JSON object' }
    return $Text.Substring(0, $i + 1) + "`n`t" + (JsonText 'hats:anchor') + ': ' + (JsonText $Value) + ',' + $Text.Substring($i + 1)
}

function Ensure-TextureSize {
    param([string]$Text, [int]$W, [int]$H)
    if ($Text.Contains('"texture_size"')) { return $Text }
    $i = $Text.IndexOf('{')
    if ($i -lt 0) { throw 'model is not a JSON object' }
    return $Text.Substring(0, $i + 1) + "`n`t" + (JsonText 'texture_size') + ": [$W, $H]," + $Text.Substring($i + 1)
}

function New-InHandModel {
    param([string]$HatId)
    $parent = 'hats:item/' + $HatId
    return @"
{
  "parent": "$parent",
  "display": {
    "thirdperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.7, 0.7, 0.7]},
    "thirdperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 3, 0], "scale": [0.7, 0.7, 0.7]},
    "firstperson_righthand": {"rotation": [0, 0, 0], "translation": [0, 2.5, 0], "scale": [0.6, 0.6, 0.6]},
    "firstperson_lefthand": {"rotation": [0, 0, 0], "translation": [0, 2.5, 0], "scale": [0.6, 0.6, 0.6]},
    "head": {"rotation": [0, 0, 0], "translation": [0, 0, 0], "scale": [1, 1, 1]}
  }
}
"@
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

# Drop whole lines that define the given keys, then repair a dangling comma.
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
if ($BLACKLIST -contains $Id) { throw "id '$Id' is reserved by the mod (utility model)" }
if ($RARITIES -notcontains $Rarity.ToUpper()) { throw "invalid -Rarity '$Rarity': use COMMON, UNCOMMON, RARE, EPIC or MYTHIC" }
# '' = do not touch the key (head is the implicit default).
$AnchorValue = $Anchor.ToLower().Trim()

$baseModel = Join-Path $modelDir ($Id + '.json')
$handModel = Join-Path $modelDir ($Id + '_in_hand.json')
$outPng = Join-Path $texDir ($Id + '.png')
$outMcmeta = Join-Path $texDir ($Id + '.png.mcmeta')
$itemKey = 'item.hats.' + $Id
$hatSkinKey = 'screen.sre.skins.hat.' + $Id + '.name'

# ------------------------------------------------------------------ remove
if ($Remove) {
    $removed = 0
    foreach ($p in @($baseModel, $handModel, $outPng, $outMcmeta)) {
        if (Test-Path $p) { Remove-Item $p -Force; $removed++; Write-Host ("deleted " + $p.Replace($projectRoot, '')) }
    }
    # extra textures of a multi-texture hat (<id>_2.png ...): drop everything that belongs to this id
    foreach ($extra in (Get-ChildItem $texDir -File | Where-Object { $_.Name -like ($Id + '_*.png*') })) {
        Remove-Item $extra.FullName -Force; $removed++
    }
    # animation frames (<id>__f1.json ...) belong to this hat too
    foreach ($frame in (Get-ChildItem $modelDir -File -Filter ($Id + '__f*.json'))) {
        Remove-Item $frame.FullName -Force; $removed++; Write-Host ("deleted " + $frame.FullName.Replace($projectRoot, ''))
    }
    Remove-JsonEntries $langZh @($itemKey, $hatSkinKey)
    Remove-JsonEntries $langEn @($itemKey, $hatSkinKey)
    Remove-JsonEntries $rarityFile @($Id)
    Write-Host ("removed hat '" + $Id + "' (" + $removed + " files) plus its lang/rarity entries")
    Invoke-Build
    exit 0
}

# ------------------------------------------------------------------ add
foreach ($p in @($baseModel, $handModel, $outPng)) {
    if ((Test-Path $p) -and (-not $Force)) { throw "already exists: $p (use -Force to overwrite)" }
}
if ((Read-Utf8 $langZh).Contains((JsonText $itemKey) + ':') -and (-not $Force)) {
    throw "translation key $itemKey already exists (use -Force to overwrite the name)"
}

$srcModel = ''
$srcHand = ''
$srcPngs = @()

if (-not [string]::IsNullOrWhiteSpace($CopyFrom)) {
    $srcModel = Join-Path $modelDir ($CopyFrom + '.json')
    if (-not (Test-Path $srcModel)) { throw "no such hat to copy: $CopyFrom" }
    $candidateHand = Join-Path $modelDir ($CopyFrom + '_in_hand.json')
    if (Test-Path $candidateHand) { $srcHand = $candidateHand }
    $refs = @(Get-TextureRefs (Read-Utf8 $srcModel))
    if ($refs.Count -eq 0) { throw "hat '$CopyFrom' has no textures block to copy" }
    $list = New-Object System.Collections.ArrayList
    foreach ($r in $refs) {
        $base = $r.Substring($r.LastIndexOf('/') + 1)
        $candidate = Join-Path $texDir ($base + '.png')
        if (-not (Test-Path $candidate)) { throw "cannot find texture '$base.png' referenced by hat '$CopyFrom'" }
        [void]$list.Add($candidate)
    }
    $srcPngs = $list.ToArray()
} else {
    if ([string]::IsNullOrWhiteSpace($Model) -or [string]::IsNullOrWhiteSpace($Png)) {
        throw 'need -Model <json> and -Png <png>, or -CopyFrom <existing hat id>'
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
$baseText = Ensure-Parent $baseText 'hats:item/hatparent'
$baseText = Ensure-TextureSize $baseText $tw $th
if ($AnchorValue -ne '') {
    $baseText = Ensure-Anchor $baseText $AnchorValue
}
Write-Utf8 $baseModel $baseText
Write-Host ("wrote " + $baseModel.Replace($projectRoot, '') + $(if ($AnchorValue -ne '') { "  (anchor=" + $AnchorValue + ")" } else { '' }))
# Minecraft rejects the whole model for any angle outside -45/-22.5/0/22.5/45. Warn now so the
# author fixes it in Blockbench instead of discovering a purple-black hat in game.
$badAngles = @()
foreach ($m in [regex]::Matches($baseText, '"angle"\s*:\s*(-?[0-9.]+)')) {
    $v = [double]$m.Groups[1].Value
    if (@(-45.0, -22.5, 0.0, 22.5, 45.0) -notcontains $v) { $badAngles += $v }
}
if ($badAngles.Count -gt 0) {
    Write-Warning ("the model uses rotation angle(s) " + (($badAngles | Sort-Object -Unique) -join ', ') +
            " which Minecraft rejects (only -45/-22.5/0/22.5/45 are allowed) -- the model will fail to load." +
            " Bake it in Blockbench, or run .\tools\Fix-IllegalRotations.ps1 -Apply")
}

# Animation frames: every extra model becomes <id>__f1, <id>__f2 ... next to the base model. They share
# the base model's textures and are NOT independent hats (see HatFrames in the mod): the wardrobe, the
# crate pool and the unlock list still see exactly one hat. Order matters: the first -Frames entry is
# frame 1, and the base model itself is frame 0.
if (-not [string]::IsNullOrWhiteSpace($Frames)) {
    $frameIndex = 0
    foreach ($frameSrc in $Frames.Split(',')) {
        $frameSrc = $frameSrc.Trim()
        if ([string]::IsNullOrWhiteSpace($frameSrc)) { continue }
        if (-not (Test-Path -LiteralPath $frameSrc)) { throw ("frame model not found: " + $frameSrc) }
        $frameIndex++
        $frameName = $Id + '__f' + $frameIndex
        $frameText = Set-TextureRefs (Read-Utf8 $frameSrc) $oldRefs $newRefs
        $frameText = Ensure-Parent $frameText 'hats:item/hatparent'
        $frameText = Ensure-TextureSize $frameText $tw $th
        # The anchor is read from the BASE model only, so frames must not carry it (same rule as in-hand).
        if ($frameText.Contains('hats:anchor')) {
            $frameText = [regex]::Replace($frameText, '"hats:anchor"\s*:\s*"[^"]*"\s*,\s*', '')
            $frameText = [regex]::Replace($frameText, ',?\s*"hats:anchor"\s*:\s*"[^"]*"', '')
        }
        $framePath = Join-Path $modelDir ($frameName + '.json')
        Write-Utf8 $framePath $frameText
        Write-Host ("wrote frame " + $frameIndex + " -> " + $framePath.Replace($projectRoot, ''))
    }
}

if (-not [string]::IsNullOrWhiteSpace($srcHand)) {
    $handText = Set-TextureRefs (Read-Utf8 $srcHand) $oldRefs $newRefs
    $newParent = 'hats:item/' + $Id
    if ($handText -match '"parent"\s*:\s*"[^"]*"') {
        $handText = [regex]::Replace($handText, '"parent"\s*:\s*"[^"]*"', ((JsonText 'parent') + ': ' + (JsonText $newParent)), 1)
    } else {
        $i = $handText.IndexOf('{')
        $handText = $handText.Substring(0, $i + 1) + "`n`t" + (JsonText 'parent') + ': ' + (JsonText $newParent) + ',' + $handText.Substring($i + 1)
    }
    if ($handText.Contains('hats:anchor')) {
        # Authoring spec 3.4: the in-hand model must not declare hats:anchor, and HatAnchorHelper only
        # ever reads the base model, so a stray key here would just mislead the next author. Strip it
        # instead of merely warning.
        $handText = [regex]::Replace($handText, '"hats:anchor"\s*:\s*"[^"]*"\s*,\s*', '')
        $handText = [regex]::Replace($handText, ',?\s*"hats:anchor"\s*:\s*"[^"]*"', '')
        Write-Host 'removed hats:anchor from the in-hand model (the anchor is read from the base model only)'
    }
    Write-Utf8 $handModel $handText
} else {
    Write-Utf8 $handModel (New-InHandModel $Id)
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
        Write-Host ("copied animation meta -> " + ($dest + '.mcmeta').Replace($projectRoot, ''))
    } elseif (Test-Path ($dest + '.mcmeta')) {
        Remove-Item ($dest + '.mcmeta') -Force
    }
}

$zhName = $Zh
if ([string]::IsNullOrWhiteSpace($zhName)) { $zhName = $En }
$enName = $En
if ([string]::IsNullOrWhiteSpace($enName)) { $enName = $Id }
if ([string]::IsNullOrWhiteSpace($zhName)) { $zhName = $Id }

if (-not (Read-Utf8 $langZh).Contains((JsonText $itemKey) + ':')) {
    $zhEntries = [ordered]@{}
    $zhEntries[$itemKey] = $zhName
    $zhEntries[$hatSkinKey] = $zhName
    Add-JsonEntries $langZh $zhEntries
}
if (-not (Read-Utf8 $langEn).Contains((JsonText $itemKey) + ':')) {
    $enEntries = [ordered]@{}
    $enEntries[$itemKey] = $enName
    $enEntries[$hatSkinKey] = $enName
    Add-JsonEntries $langEn $enEntries
}
if (-not (Read-Utf8 $rarityFile).Contains((JsonText $Id) + ':')) {
    $rarityEntries = [ordered]@{}
    $rarityEntries[$Id] = $Rarity.ToUpper()
    Add-JsonEntries $rarityFile $rarityEntries
}

Write-Host ""
Write-Host ("hat '" + $Id + "' added: item=hats:" + $Id + "  rarity=" + $Rarity.ToUpper() + "  texture=" + $tw + "x" + $th + "  refs=" + $oldRefs.Count)
Write-Host ("zh=" + $zhName + "  en=" + $enName)
Invoke-Build
