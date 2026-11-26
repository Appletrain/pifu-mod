# Test-MixinTargets.ps1
# Offline gate: verify every @Inject target method actually exists in the mapped Minecraft jar
# and is NOT abstract. A wrong target in a "required: true" mixin config makes the client crash
# at startup (InjectionError: ... failed injection check, (0/1) succeeded. Scanned 0 target(s).),
# which no other offline gate can detect. Added after the 2026-10-07 crash caused by
# @Mixin(LivingEntity.class) + method="getItemBySlot" (abstract there; the real body is on Player).
#
# Pure ASCII only (project rule: PowerShell 5.1 decodes BOM-less UTF-8 scripts as ANSI).

[CmdletBinding()]
param(
    [string]$ProjectRoot = (Split-Path -Parent $PSScriptRoot)
)

$ErrorActionPreference = 'Stop'
$passed = 0
$failed = 0

function Check([string]$name, [bool]$ok, [string]$detail = '') {
    if ($ok) {
        $script:passed++
        Write-Host ("  PASS  " + $name)
    } else {
        $script:failed++
        Write-Host ("  FAIL  " + $name + $(if ($detail) { "  -- " + $detail } else { '' }))
    }
}

# ---- 1. locate the named (Mojang-mapped) Minecraft jar produced by Loom -------------------
$roots = @(
    (Join-Path $ProjectRoot '.gradle\loom-cache\minecraftMaven'),
    (Join-Path $env:USERPROFILE '.gradle\caches\fabric-loom\minecraftMaven')
)
$mcJar = $null
foreach ($r in $roots) {
    if (-not (Test-Path $r)) { continue }
    $cand = Get-ChildItem $r -Recurse -File -Filter 'minecraft-merged-*.jar' -ErrorAction SilentlyContinue |
        Where-Object { $_.Name -notmatch 'intermediary' } |
        Sort-Object Length -Descending | Select-Object -First 1
    if ($cand) { $mcJar = $cand.FullName; break }
}
Check 'found mapped Minecraft jar' ($null -ne $mcJar) 'run a Loom build once so the jar exists'
if (-not $mcJar) {
    Write-Host ''
    Write-Host ("passed " + $passed + " / failed " + $failed)
    exit 1
}
Write-Host ("  info  " + $mcJar)

# ---- 2. javap ---------------------------------------------------------------------------
$javap = Join-Path $ProjectRoot '.jdk\bin\javap.exe'
if (-not (Test-Path $javap)) {
    $jdk = $env:JAVA_HOME
    if ($jdk -and (Test-Path (Join-Path $jdk 'bin\javap.exe'))) {
        $javap = Join-Path $jdk 'bin\javap.exe'
    } else {
        $javap = 'javap'
    }
}
Check 'javap available' ((Test-Path $javap) -or ($javap -eq 'javap'))

function Get-MappedMethods([string]$className) {
    $out = & $javap -p -classpath $mcJar $className 2>&1
    if ($LASTEXITCODE -ne 0) { return $null }
    return @($out)
}

# ---- 3. scan mixin sources for @Mixin(<MC class>) + @Inject(method="...") ----------------
$mixinsRoot = Join-Path $ProjectRoot 'src\main\java\com\pifu\mixin'
$sources = Get-ChildItem $mixinsRoot -Recurse -File -Filter '*.java' -ErrorAction SilentlyContinue
Check 'mixin sources found' ($sources.Count -gt 0) $mixinsRoot

# Map short class names used in @Mixin(X.class) to fully-qualified names via the import lines.
$checked = 0
foreach ($file in $sources) {
    $text = Get-Content -Raw -LiteralPath $file.FullName
    $mixinMatch = [regex]::Match($text, '@Mixin\(\s*(?:value\s*=\s*)?([A-Za-z0-9_\.]+)\.class')
    if (-not $mixinMatch.Success) { continue }
    $simple = $mixinMatch.Groups[1].Value
    if ($simple -match '\.') { $fqcn = $simple } else {
        $imp = [regex]::Match($text, 'import\s+([A-Za-z0-9_\.]+\.' + [regex]::Escape($simple) + ');')
        if (-not $imp.Success) { continue }
        $fqcn = $imp.Groups[1].Value
    }
    # only verify Minecraft targets (mod targets cannot be inspected offline)
    if ($fqcn -notmatch '^net\.minecraft\.') { continue }

    $methods = Get-MappedMethods $fqcn
    Check ("target class exists: " + $fqcn) ($null -ne $methods)
    if ($null -eq $methods) { continue }

    foreach ($inj in [regex]::Matches($text, '@Inject\(([^\)]*)\)')) {
        $injectArgs = $inj.Groups[1].Value
        $m = [regex]::Match($injectArgs, 'method\s*=\s*"([^"]+)"')
        if (-not $m.Success) { continue }
        $name = $m.Groups[1].Value
        $requireZero = $injectArgs -match 'require\s*=\s*0'
        if ($name -eq '<init>') {
            # javap prints constructors as "ClassName(" (preceded by the package dot, not a space)
            $short = ($fqcn -split '\.')[-1]
            $decl = @($methods | Where-Object { $_ -match ('[\.\s]' + [regex]::Escape($short) + '\s*\(') })
        } else {
            $decl = @($methods | Where-Object { $_ -match ('\s' + [regex]::Escape($name) + '\s*\(') })
        }
        $nonAbstract = @($decl | Where-Object { $_ -notmatch '\babstract\b' -and $_ -notmatch '\bnative\b' })
        $checked++
        $label = $fqcn + '#' + $name
        Check ("injection target OK: " + $label) ($nonAbstract.Count -gt 0) `
            $(if ($decl.Count -eq 0) { 'method not declared in this class (inherited or renamed?)' }
              elseif ($nonAbstract.Count -eq 0) { 'method is abstract/native - Mixin cannot inject here' }
              else { '' })
        if ($nonAbstract.Count -eq 0 -and $requireZero) {
            Write-Host ("  warn  " + $label + " has require=0, so a miss degrades silently instead of crashing")
        }
    }
}

Check 'at least one Minecraft @Inject target verified' ($checked -gt 0)

Write-Host ''
Write-Host ("passed " + $passed + " / failed " + $failed)
if ($failed -gt 0) { exit 1 }
exit 0
