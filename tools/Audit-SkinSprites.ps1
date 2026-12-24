# Audit-SkinSprites.ps1 -- find skins the host wardrobe WILL report as "missing resource".
#
# The host decides that with SkinClient.isMissing(BakedModel):
#     particle = model.getParticleIcon();
#     missing  <=>  particle.contents().name() == minecraft:missingno
# So a skin shows up as missing in exactly two situations:
#   (a) the model BAKED to the stand-in, because the model itself is unusable:
#       unparsable json, illegal element rotation (MC only allows -45/-22.5/0/22.5/45),
#       a face "#key" that no parent supplies, a parent that cannot be resolved, a missing png;
#   (b) the model baked, but its "particle" texture resolves to nothing (declared with a wrong
#       path, or never declared and no parent declares one either) -> missingno particle sprite.
#
# This script walks the models inside the built jar (what players actually run), merges each
# model's texture map through its parent chain, and reports every skin that would be missing.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\Audit-SkinSprites.ps1
#   .\tools\Audit-SkinSprites.ps1 -Jar build\libs\pifu-1.21.1-1.0.0.jar
param(
    [string]$Jar = ''
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($Jar)) {
    $Jar = Join-Path $projectRoot 'build\libs\pifu-1.21.1-1.0.0.jar'
}
if (-not (Test-Path $Jar)) { throw "jar not found: $Jar" }

Add-Type -AssemblyName System.IO.Compression.FileSystem
$zip = [System.IO.Compression.ZipFile]::OpenRead($Jar)
try {
    # ---- load every model json + the set of textures that exist in this jar
    $models = @{}
    $skinModels = @{}
    $sprites = New-Object 'System.Collections.Generic.HashSet[string]'
    foreach ($entry in $zip.Entries) {
        if ($entry.FullName -match '^assets/([^/]+)/models/(.+)\.json$') {
            $key = $Matches[1] + ':' + $Matches[2]
            $reader = New-Object System.IO.StreamReader($entry.Open(), [System.Text.Encoding]::UTF8)
            $models[$key] = $reader.ReadToEnd()
            $reader.Dispose()
        } elseif ($entry.FullName -match '^assets/hats/skin_models/([^/]+)\.json$') {
            $key = 'hats:item/' + $Matches[1]
            $reader = New-Object System.IO.StreamReader($entry.Open(), [System.Text.Encoding]::UTF8)
            $skinModels[$key] = $reader.ReadToEnd()
            $reader.Dispose()
        } elseif ($entry.FullName -match '^assets/([^/]+)/textures/(.+)\.png$') {
            [void]$sprites.Add($Matches[1] + ':' + $Matches[2])
        }
    }
    foreach ($sk in $skinModels.Keys) {
        $models[$sk] = $skinModels[$sk]
    }
    Write-Host ("loaded " + $models.Count + " model(s) and " + $sprites.Count + " sprite(s) from " + (Split-Path $Jar -Leaf))

    $allowedAngles = @(-45.0, -22.5, 0.0, 22.5, 45.0)

    # Merged texture map of a model: its own "textures" plus everything its parents declare.
    function Get-MergedTextures {
        param([string]$Key, [System.Collections.ArrayList]$Seen)
        $result = @{}
        if ([string]::IsNullOrWhiteSpace($Key) -or -not $models.ContainsKey($Key)) { return $result }
        if ($Seen -contains $Key) { return $result }
        [void]$Seen.Add($Key)
        $obj = $null
        try { $obj = $models[$Key] | ConvertFrom-Json } catch { return $result }
        if ($obj.parent) {
            $parentKey = $obj.parent
            if ($parentKey -notmatch ':') { $parentKey = 'minecraft:' + $parentKey }
            $parentTextures = Get-MergedTextures $parentKey $Seen
            foreach ($k in $parentTextures.Keys) { $result[$k] = $parentTextures[$k] }
        }
        if ($obj.textures) {
            foreach ($p in $obj.textures.PSObject.Properties) {
                $value = [string]$p.Value
                if ($value.StartsWith('#')) {
                    $target = $value.Substring(1)
                    if ($result.ContainsKey($target)) { $result[$p.Name] = $result[$target] } else { $result[$p.Name] = $value }
                } else {
                    $result[$p.Name] = $value
                }
            }
        }
        return $result
    }

    # Which models can the wardrobe show? Exactly what the registrar registers as a skin.
    $hatBlacklist = @('hatparent', 'hatparent2', 'haticon', 'simplehats_icon', 'skin_stub')
    $targets = New-Object System.Collections.ArrayList
    foreach ($key in $models.Keys) {
        if ($key -match '^hats:item/([^/]+)$') {
            $name = $Matches[1]
            if ($name.EndsWith('_in_hand')) { continue }
            if ($hatBlacklist -contains $name) { continue }
            if ($name -match '__f[0-9]+$') { continue }        # animation frames share the base skin
            [void]$targets.Add(@{ Key = $key; Name = $name; Kind = 'hat' })
        } elseif ($key -match '^starrailexpress:item/skins/([a-z]+)/([^/]+)$') {
            $type = $Matches[1]
            $name = $Matches[2]
            if ($name.EndsWith('_in_hand')) { continue }
            if (-not ($name.StartsWith('efikt_') -or $name.StartsWith('pifu_'))) { continue }
            if ($name -eq 'efikt_lei') { continue }            # documented exclusion (no art shipped)
            [void]$targets.Add(@{ Key = $key; Name = $name; Kind = ('weapon ' + $type) })
        }
    }

    $offenders = New-Object System.Collections.ArrayList
    foreach ($target in $targets) {
        $text = $models[$target.Key]
        $reasons = New-Object System.Collections.ArrayList

        $obj = $null
        try { $obj = $text | ConvertFrom-Json } catch { [void]$reasons.Add('json does not parse') }
        if ($obj) {
            foreach ($m in [regex]::Matches($text, '"angle"\s*:\s*(-?[0-9.]+)')) {
                $v = [double]$m.Groups[1].Value
                if ($allowedAngles -notcontains $v) { [void]$reasons.Add('illegal rotation ' + $v) }
            }
            $seen = New-Object System.Collections.ArrayList
            $textures = Get-MergedTextures $target.Key $seen
            # 1.21.4-era multi-axis element rotation: 1.21.1 only understands {"angle","axis"} and
            # rejects the whole model with "Missing axis, expected to find a string".
            foreach ($m in [regex]::Matches($text, '"rotation"\s*:\s*\{([^}]*)\}')) {
                $body = $m.Groups[1].Value
                if ($body -notmatch '"axis"' -and ($body -match '"(x|y|z)"\s*:')) {
                    [void]$reasons.Add('uses the 1.21.4 multi-axis element rotation form (1.21.1 needs {angle, axis})')
                    break
                }
            }
            # element coordinates must stay inside -16..32 (exponents included: exports write 3.284E+1)
            foreach ($m in [regex]::Matches($text, '"(from|to)"\s*:\s*\[\s*(-?[0-9.eE+]+)\s*,\s*(-?[0-9.eE+]+)\s*,\s*(-?[0-9.eE+]+)\s*\]')) {
                $bad = $false
                foreach ($g in 2..4) {
                    $v = 0.0
                    if ([double]::TryParse($m.Groups[$g].Value, [ref]$v)) {
                        if ($v -lt -16.0 -or $v -gt 32.0) { $bad = $true }
                    }
                }
                if ($bad) {
                    [void]$reasons.Add('element ' + $m.Groups[1].Value + ' outside MC''s -16..32 bounds')
                    break
                }
            }
            # every face "#key" must resolve
            foreach ($m in [regex]::Matches($text, '"#([A-Za-z0-9_.\-]+)"')) {
                if (-not $textures.ContainsKey($m.Groups[1].Value)) { [void]$reasons.Add('face #' + $m.Groups[1].Value + ' has no texture entry') }
            }
            # every referenced sprite must exist in this jar (vanilla refs are assumed present)
            foreach ($entry in $textures.GetEnumerator()) {
                $value = [string]$entry.Value
                if ($value.StartsWith('#')) { continue }
                if ($value -notmatch ':') { continue }
                $ns = $value.Split(':')[0]
                $path = $value.Substring($ns.Length + 1)
                if ($ns -eq 'minecraft') { continue }
                if (-not $sprites.Contains($ns + ':' + $path)) { [void]$reasons.Add('sprite ' + $value + ' does not exist in the jar') }
            }
            # the exact trigger of the host's "missing" badge
            if (-not $textures.ContainsKey('particle')) {
                [void]$reasons.Add('no particle texture (the host reads it to decide missing)')
            } else {
                $particle = [string]$textures['particle']
                if ($particle.StartsWith('#')) {
                    [void]$reasons.Add('particle points at an unresolved key ' + $particle)
                } elseif ($particle -match ':') {
                    $ns = $particle.Split(':')[0]
                    $path = $particle.Substring($ns.Length + 1)
                    if ($ns -ne 'minecraft' -and -not $sprites.Contains($ns + ':' + $path)) {
                        [void]$reasons.Add('particle sprite ' + $particle + ' does not exist in the jar')
                    }
                }
            }
        }
        if ($reasons.Count -gt 0) {
            [void]$offenders.Add(@{ Name = $target.Name; Kind = $target.Kind; Reasons = ($reasons | Select-Object -Unique) })
        }
    }

    Write-Host ""
    Write-Host ("=== " + $targets.Count + " registrable skin(s) audited ===")
    if ($offenders.Count -eq 0) {
        Write-Host "OK: every one of them resolves its textures and its particle sprite." -ForegroundColor Green
    } else {
        Write-Host ("WOULD BE REPORTED AS MISSING (" + $offenders.Count + "):") -ForegroundColor Yellow
        foreach ($o in $offenders) {
            Write-Host ("  [" + $o.Kind + "] " + $o.Name)
            foreach ($r in $o.Reasons) { Write-Host ("        - " + $r) }
        }
    }
    exit $(if ($offenders.Count -eq 0) { 0 } else { 1 })
} finally {
    $zip.Dispose()
}
