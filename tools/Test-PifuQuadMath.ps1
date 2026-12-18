# Test-PifuQuadMath.ps1 -- offline unit test for the self-built geometry math.
#
# PifuQuadMath has no Minecraft dependency, so it compiles and runs with a plain JDK: the quads
# PifuMeshModel emits for author-verbatim geometry (arbitrary Euler rotations, out-of-bounds coordinates)
# get real coverage right here instead of only in game.
#
# Checks: unrotated faces are outward, corners are exact, the single-axis sign follows the same
# right-hand rule vanilla/JOML use, the winding follows the ROTATED face direction for 8 rotations x 6
# faces (that is the bug this test exists for), rotations are isometric, UV corners are a permutation,
# UV rotation is reversible, and the packed normal layout is x | y<<8 | z<<16.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
param(
    [string]$JavaHome = ''
)

$ErrorActionPreference = 'Stop'
$exe = if ([IO.Path]::DirectorySeparatorChar -eq '\') { '.exe' } else { '' }
$projectRoot = Split-Path -Parent $PSScriptRoot

$jdkHome = $JavaHome
if ([string]::IsNullOrWhiteSpace($jdkHome)) { $jdkHome = $env:JAVA_HOME }
if ([string]::IsNullOrWhiteSpace($jdkHome)) {
    $javacCmd = Get-Command javac -ErrorAction SilentlyContinue
    if ($null -ne $javacCmd) { $jdkHome = Split-Path (Split-Path $javacCmd.Source -Parent) -Parent }
}
if ([string]::IsNullOrWhiteSpace($jdkHome)) {
    Write-Host 'FAIL | set JAVA_HOME (needs a JDK 21)' -ForegroundColor Red
    exit 1
}
$javac = Join-Path $jdkHome "bin\javac$exe"
$java = Join-Path $jdkHome "bin\java$exe"
if (-not (Test-Path $javac)) { Write-Host ("FAIL | javac not found at " + $javac) -ForegroundColor Red; exit 1 }

$outDir = Join-Path $projectRoot 'build\geometry-test\classes'
if (Test-Path $outDir) { Remove-Item $outDir -Recurse -Force }
New-Item -ItemType Directory -Force -Path $outDir | Out-Null

$sources = @(
    (Join-Path $projectRoot 'src\main\java\com\pifu\client\model\PifuQuadMath.java'),
    (Join-Path $PSScriptRoot 'geometry-test\PifuQuadMathTest.java')
)
foreach ($source in $sources) {
    if (-not (Test-Path $source)) { Write-Host ("FAIL | missing " + $source) -ForegroundColor Red; exit 1 }
}

& $javac -encoding UTF-8 -d $outDir @sources
if ($LASTEXITCODE -ne 0) {
    Write-Host 'FAIL | the geometry math did not compile' -ForegroundColor Red
    exit 1
}

& $java -cp $outDir PifuQuadMathTest
$code = $LASTEXITCODE
if ($code -ne 0) {
    Write-Host 'FAIL | the geometry math unit test reported failures' -ForegroundColor Red
}
exit $code
