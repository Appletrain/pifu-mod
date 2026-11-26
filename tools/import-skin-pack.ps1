# import-skin-pack.ps1 -- bulk-import weapon skins from a UTF-8 manifest.
#
# The manifest is a JSON file (written in UTF-8, so Chinese names survive) shaped like:
#   {
#     "maxTextureSize": 256,
#     "skins": [
#       { "type": "knife", "id": "pifu_katana", "zh": "<chinese name>", "en": "Katana",
#         "descZh": "<one line>", "descEn": "One line.", "src": "<file base name inside -Src>" }
#     ]
#   }
#
# Why a bulk tool: third-party packs arrive as one folder of "<name>.json + <name>.png" pairs
# (raw Blockbench exports) and hand-running add-skin.ps1 40+ times invites typos.
#
# It also DOWNSCALES oversized textures. Packs are often exported from AI-upscaled art
# (1024x1024 / 1250x1250), which cannot be stitched into Minecraft's atlas: the block atlas is
# 4096x4096 = 16.7M pixels and a single 1024x1024 sprite is 1M. Downscaling is visually lossless
# here because model UVs live on a 0..16 grid that is scaled by "texture_size" -- scaling the png
# and texture_size together keeps every face at the same relative spot.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\import-skin-pack.ps1 -Manifest <manifest.json> -Src <folder with json+png> [-MaxTex 256] [-Apply]
param(
    [Parameter(Mandatory = $true)][string]$Manifest,
    [Parameter(Mandatory = $true)][string]$Src,
    [int]$MaxTex = 0,
    [string]$Stage = '',
    [switch]$Apply,
    [switch]$NoBuild,
    [string]$JavaHome = ''
)

$ErrorActionPreference = 'Stop'
Add-Type -AssemblyName System.Drawing

$projectRoot = Split-Path -Parent $PSScriptRoot
$addSkin = Join-Path $PSScriptRoot 'add-skin.ps1'
if (-not (Test-Path $addSkin)) { throw "add-skin.ps1 not found next to this script" }
if (-not (Test-Path $Manifest)) { throw "manifest not found: $Manifest" }
if (-not (Test-Path $Src)) { throw "source folder not found: $Src" }

$data = [System.IO.File]::ReadAllText((Resolve-Path $Manifest).Path, [System.Text.Encoding]::UTF8) | ConvertFrom-Json
$maxTex = $MaxTex
if ($maxTex -le 0 -and $null -ne $data.maxTextureSize) { $maxTex = [int]$data.maxTextureSize }
if ($maxTex -le 0) { $maxTex = 256 }
if ([string]::IsNullOrWhiteSpace($Stage)) {
    $Stage = Join-Path $env:TEMP ('pifu-skinpack-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
}
New-Item -ItemType Directory -Path $Stage -Force | Out-Null

function Resize-Png {
    param([string]$InPath, [string]$OutPath, [int]$Max)
    $img = [System.Drawing.Image]::FromFile($InPath)
    try {
        $w = $img.Width
        $h = $img.Height
        if ($w -le $Max -and $h -le $Max) {
            Copy-Item $InPath $OutPath -Force
            return @($w, $h, $w, $h)   # source size, output size
        }
        $scale = [Math]::Min($Max / $w, $Max / $h)
        $nw = [Math]::Max(1, [int][Math]::Round($w * $scale))
        $nh = [Math]::Max(1, [int][Math]::Round($h * $scale))
        $bmp = New-Object System.Drawing.Bitmap($nw, $nh, [System.Drawing.Imaging.PixelFormat]::Format32bppArgb)
        $g = [System.Drawing.Graphics]::FromImage($bmp)
        try {
            $g.InterpolationMode = [System.Drawing.Drawing2D.InterpolationMode]::HighQualityBicubic
            $g.PixelOffsetMode = [System.Drawing.Drawing2D.PixelOffsetMode]::HighQuality
            $g.SmoothingMode = [System.Drawing.Drawing2D.SmoothingMode]::HighQuality
            $g.DrawImage($img, (New-Object System.Drawing.Rectangle(0, 0, $nw, $nh)))
        } finally { $g.Dispose() }
        try { $bmp.Save($OutPath, [System.Drawing.Imaging.ImageFormat]::Png) } finally { $bmp.Dispose() }
        return @($w, $h, $nw, $nh)
    } finally { $img.Dispose() }
}

$total = 0
$done = 0
$failed = @()
$resized = @()
foreach ($skin in $data.skins) {
    $total++
    $srcJson = Join-Path $Src ($skin.src + '.json')
    $srcPng = Join-Path $Src ($skin.src + '.png')
    if (-not (Test-Path $srcJson)) { $failed += ($skin.id + ' (missing json ' + $skin.src + '.json)'); continue }
    if (-not (Test-Path $srcPng)) { $failed += ($skin.id + ' (missing png ' + $skin.src + '.png)'); continue }

    $stagePng = Join-Path $Stage ($skin.id + '.png')
    $sizes = Resize-Png $srcPng $stagePng $maxTex
    if ($sizes[0] -ne $sizes[2] -or $sizes[1] -ne $sizes[3]) {
        $resized += ("{0}: {1}x{2} -> {3}x{4}" -f $skin.id, $sizes[0], $sizes[1], $sizes[2], $sizes[3])
    }

    if (-not $Apply) {
        Write-Host ("WOULD ADD " + $skin.type + "/" + $skin.id + "  zh=" + $skin.zh + "  png=" + $sizes[2] + "x" + $sizes[3])
        $done++
        continue
    }

    # NB: the variable below must NOT be named after PowerShell's read-only automatic argument list.
    $skinArgs = @(
        '-NoProfile', '-ExecutionPolicy', 'Bypass', '-File', $addSkin,
        '-Type', $skin.type, '-Id', $skin.id,
        '-Model', $srcJson, '-Png', $stagePng,
        '-En', $skin.en, '-Zh', $skin.zh,
        '-DescEn', $skin.descEn, '-DescZh', $skin.descZh,
        '-NoBuild'
    )
    if (-not [string]::IsNullOrWhiteSpace($JavaHome)) { $skinArgs += @('-JavaHome', $JavaHome) }
    $out = & powershell @skinArgs 2>&1
    if ($LASTEXITCODE -ne 0) {
        $failed += ($skin.id + ' (add-skin.ps1 failed)')
        Write-Host ("FAILED " + $skin.type + "/" + $skin.id) -ForegroundColor Red
        $out | Select-Object -Last 4 | ForEach-Object { Write-Host ("    " + $_) }
        continue
    }
    $done++
    Write-Host ("added " + $skin.type + "/" + $skin.id + "  zh=" + $skin.zh + "  png=" + $sizes[2] + "x" + $sizes[3])
}

Write-Host ""
Write-Host ("=== " + $done + "/" + $total + " skin(s) " + $(if ($Apply) { 'imported' } else { 'checked (dry run: pass -Apply)' }) + " ===")
if ($resized.Count -gt 0) {
    Write-Host ("downscaled textures (" + $resized.Count + "), max=" + $maxTex + ":") -ForegroundColor Yellow
    $resized | Select-Object -First 10 | ForEach-Object { Write-Host ("    " + $_) }
}
if ($failed.Count -gt 0) {
    Write-Host ("FAILED (" + $failed.Count + "):") -ForegroundColor Red
    $failed | ForEach-Object { Write-Host ("    " + $_) }
    exit 1
}

if ($Apply -and -not $NoBuild) {
    $jdk = $JavaHome
    if ([string]::IsNullOrWhiteSpace($jdk)) { $jdk = $env:JAVA_HOME }
    Write-Host "running the build + all self-checks..."
    Push-Location $projectRoot
    try {
        if (-not [string]::IsNullOrWhiteSpace($jdk)) { $env:JAVA_HOME = $jdk }
        & (Join-Path $projectRoot 'gradlew.bat') --offline --no-daemon clean build 2>&1 |
            Select-String -Pattern 'BUILD |result: \d+ passed|FAIL \|' | ForEach-Object { Write-Host $_.Line }
    } finally { Pop-Location }
}
exit 0
