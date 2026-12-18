# Reject any return of direct injections after the switch to Lottery rendering.
param(
    [string]$ProjectRoot = (Split-Path -Parent $PSScriptRoot)
)

$ErrorActionPreference = 'Stop'
$exe = if ([IO.Path]::DirectorySeparatorChar -eq '\') { '.exe' } else { '' }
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

# A zero-injection pack has no valid target list. Any future declaration must fail this guard.
$production = Join-Path $ProjectRoot 'src/main'
$javaFiles = @(Get-ChildItem (Join-Path $production 'java') -Recurse -File -Filter '*.java')
$found = @($javaFiles | Select-String -Pattern '@(?:org\.spongepowered\.asm\.mixin\.)?Mixin\s*\(')
Check 'production sources found' ($javaFiles.Count -gt 0)
Check 'production has zero Mixin targets' ($found.Count -eq 0) ($found -join ',')
$configs = @(Get-ChildItem (Join-Path $production 'resources') -Recurse -File -Filter '*mixins*.json')
Check 'no production mixin configs' ($configs.Count -eq 0) ($configs -join ',')
$bindings = Get-Content -Raw (Join-Path $production 'java/com/pifu/client/PifuRenderBindings.java')
Check 'registered model and item renderers' ($bindings.Contains('CustomSkinRenderPipeline.MODEL.register') -and
        $bindings.Contains('CustomSkinRenderPipeline.ITEM.register') -and $bindings.Contains('CustomSkinRenderPipeline.HAND.register'))
Write-Host ("passed " + $passed + " / failed " + $failed)
if ($failed -gt 0) { exit 1 }
exit 0
