# Test-ModResources.ps1 -- regression test for the zipfs crash of 2026-09-28.
#
# The reported client crash was:
#   java.lang.RuntimeException: Could not execute entrypoint stage 'main' ... provided by 'pifu'
#   Caused by: java.nio.file.FileSystemAlreadyExistsException
#     at com.pifu.common.registry.HatItemRegistry.getResourcePath(HatItemRegistry.java:73)
#
# Cause: jdk.zipfs allows ONE FileSystem per jar URI. Fabric's ModContainer.findPath() caches (and
# never closes) the zipfs of a mod jar. The host mod's onInitialize runs first and calls pifu's skin
# registrar, which opened pifu.jar that way; then Hats.onInitialize called FileSystems.newFileSystem()
# on the same URI and blew up, killing the whole main entrypoint stage.
#
# This test reproduces that exact situation with the REAL ModResources class: it pre-opens the jar's
# zipfs, proves a naive newFileSystem would still throw, and asserts the real resolver survives.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
# Run: powershell -NoProfile -ExecutionPolicy Bypass -File tools\Test-ModResources.ps1

param(
    [string]$JavaHome = ''
)

$ErrorActionPreference = 'Stop'
$exe = if ([IO.Path]::DirectorySeparatorChar -eq '\') { '.exe' } else { '' }
Add-Type -AssemblyName System.IO.Compression.FileSystem

$projectRoot = Split-Path -Parent $PSScriptRoot
$realSource = Join-Path $projectRoot 'src\main\java\com\pifu\common\registry\ModResources.java'
if (-not (Test-Path $realSource)) { Write-Host "FAIL | missing $realSource" -ForegroundColor Red; exit 1 }

$jdkHome = $JavaHome
if ([string]::IsNullOrWhiteSpace($jdkHome)) { $jdkHome = $env:JAVA_HOME }
if ([string]::IsNullOrWhiteSpace($jdkHome)) {
    $javacCmd = Get-Command javac -ErrorAction SilentlyContinue
    if ($null -ne $javacCmd) { $jdkHome = Split-Path (Split-Path $javacCmd.Source -Parent) -Parent }
}
if ([string]::IsNullOrWhiteSpace($jdkHome)) { Write-Host 'FAIL | set JAVA_HOME (needs a JDK 21)' -ForegroundColor Red; exit 1 }
$javac = Join-Path $jdkHome "bin\javac$exe"
$java = Join-Path $jdkHome "bin\java$exe"
if (-not (Test-Path $javac)) { Write-Host "FAIL | javac not found: $javac" -ForegroundColor Red; exit 1 }

$work = Join-Path ([IO.Path]::GetTempPath()) ('pifu-modres-test-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
$src = Join-Path $work 'src'
$classes = Join-Path $work 'classes'
$content = Join-Path $work 'content'
New-Item -ItemType Directory -Path $src, $classes, $content -Force | Out-Null

function New-Stub {
    param([string]$Relative, [string]$Body)
    $path = Join-Path $src $Relative
    New-Item -ItemType Directory -Path (Split-Path $path -Parent) -Force | Out-Null
    [System.IO.File]::WriteAllText($path, $Body, (New-Object System.Text.UTF8Encoding($false)))
}

New-Stub 'net\fabricmc\loader\api\ModContainer.java' @'
package net.fabricmc.loader.api;
import java.nio.file.Path;
import java.util.Optional;
public interface ModContainer {
    Optional<Path> findPath(String path);
}
'@

New-Stub 'net\fabricmc\loader\api\FabricLoader.java' @'
package net.fabricmc.loader.api;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Optional;
/** Stub: containerDir == null means "no container view", forcing the classloader fallback. */
public final class FabricLoader {
    public static Path containerDir = null;
    private static final FabricLoader INSTANCE = new FabricLoader();
    private FabricLoader() {}
    public static FabricLoader getInstance() { return INSTANCE; }
    public Optional<ModContainer> getModContainer(String modId) {
        final Path base = containerDir;
        if (base == null) return Optional.empty();
        return Optional.of(path -> {
            Path resolved = base.resolve(path);
            return Files.exists(resolved) ? Optional.of(resolved) : Optional.<Path>empty();
        });
    }
}
'@

# the real class under test
New-Item -ItemType Directory -Path (Join-Path $src 'com\pifu\common\registry') -Force | Out-Null
Copy-Item $realSource (Join-Path $src 'com\pifu\common\registry\ModResources.java') -Force

# a probe class that lives ONLY inside the dummy jar (anchor for the classloader branch).
# It must not be on the harness classpath, otherwise the parent classloader would provide it and
# getResource() would be answered by the wrong loader.
$probeSrc = Join-Path $work 'probe-src\probe\Probe.java'
New-Item -ItemType Directory -Path (Split-Path $probeSrc -Parent) -Force | Out-Null
[System.IO.File]::WriteAllText($probeSrc, @'
package probe;
public final class Probe {
}
'@, (New-Object System.Text.UTF8Encoding($false)))

New-Stub 'Harness.java' @'
import com.pifu.common.registry.ModResources;
import net.fabricmc.loader.api.FabricLoader;

import java.io.IOException;
import java.net.URI;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.file.FileSystem;
import java.nio.file.FileSystemAlreadyExistsException;
import java.nio.file.FileSystems;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.HashMap;
import java.util.List;
import java.util.stream.Stream;

public final class Harness {
    private static int pass = 0;
    private static int fail = 0;

    private static void check(String name, boolean ok, String detail) {
        if (ok) { pass++; System.out.println("PASS | " + name); }
        else { fail++; System.out.println("FAIL | " + name + (detail.isEmpty() ? "" : "  -- " + detail)); }
    }

    private static void check(String name, boolean ok) { check(name, ok, ""); }

    public static void main(String[] args) throws Exception {
        Path jar = Paths.get(args[0]);

        // ---- precondition: reproduce the crash mechanism
        URI uri = URI.create("jar:" + jar.toUri());
        FileSystem preOpened = FileSystems.newFileSystem(uri, new HashMap<String, String>());
        boolean naiveThrows = false;
        try {
            FileSystems.newFileSystem(uri, new HashMap<String, String>());
        } catch (FileSystemAlreadyExistsException expected) {
            naiveThrows = true;
        }
        check("precondition: a second newFileSystem on the same jar URI throws FileSystemAlreadyExistsException", naiveThrows);
        check("precondition: the jar's zipfs is already open (as Fabric leaves it)", preOpened.isOpen());

        // ---- the fix: the real resolver must survive that state
        URLClassLoader loader = new URLClassLoader(new URL[]{ jar.toUri().toURL() }, Harness.class.getClassLoader());
        Class<?> anchor = loader.loadClass("probe.Probe");
        FabricLoader.containerDir = null;   // force the classloader fallback

        Path resolved = null;
        Throwable thrown = null;
        try {
            resolved = ModResources.resolveDir("pifu", "assets/hats/models/item", anchor);
        } catch (Throwable t) {
            thrown = t;
        }
        check("resolveDir does not throw while another zipfs instance is open", thrown == null,
                thrown == null ? "" : thrown.toString());
        check("resolveDir returns the models directory", resolved != null && Files.isDirectory(resolved),
                String.valueOf(resolved));

        int listed = 0;
        if (resolved != null) {
            try (Stream<Path> stream = Files.list(resolved)) {
                List<Path> all = stream.toList();
                listed = all.size();
                for (Path p : all) {
                    if (!p.getFileName().toString().endsWith(".json")) { listed = -1; }
                }
            } catch (IOException e) {
                listed = -2;
            }
        }
        check("listing the resolved directory works (2 json files)", listed == 2, "listed=" + listed);

        // calling it again must be fine too (idempotent, no closing, no double-open)
        Path again = ModResources.resolveDir("pifu", "assets/hats/models/item", anchor);
        check("a second resolve returns the same directory", again != null && again.equals(resolved));

        // ---- container view wins when Fabric provides one
        Path containerDir = Files.createTempDirectory("pifu-container-");
        Files.createDirectories(containerDir.resolve("assets/hats/models/item"));
        Files.writeString(containerDir.resolve("assets/hats/models/item/only.json"), "{}");
        FabricLoader.containerDir = containerDir;
        Path viaContainer = ModResources.resolveDir("pifu", "assets/hats/models/item", anchor);
        check("Fabric container view is preferred when available",
                viaContainer != null && Files.exists(viaContainer.resolve("only.json")),
                String.valueOf(viaContainer));
        check("container view path is not the jar path", viaContainer != null && !viaContainer.equals(resolved));

        // ---- missing resource is a clean null, not an exception
        FabricLoader.containerDir = null;
        Path missing = null;
        Throwable missingThrown = null;
        try {
            missing = ModResources.resolveDir("pifu", "assets/does/not/exist", anchor);
        } catch (Throwable t) {
            missingThrown = t;
        }
        check("missing directory returns null without throwing", missing == null && missingThrown == null,
                String.valueOf(missingThrown));

        System.out.println();
        System.out.println("=== result: " + pass + " passed, " + fail + " failed ===");
        if (fail > 0) System.exit(1);
    }
}
'@

# ---- build the dummy jar (resources + compiled probe)
$modelsDir = Join-Path $content 'assets\hats\models\item'
New-Item -ItemType Directory -Path $modelsDir -Force | Out-Null
[System.IO.File]::WriteAllText((Join-Path $modelsDir 'crown.json'), '{}', (New-Object System.Text.UTF8Encoding($false)))
[System.IO.File]::WriteAllText((Join-Path $modelsDir 'crown_in_hand.json'), '{}', (New-Object System.Text.UTF8Encoding($false)))
& $javac -encoding UTF-8 -d $content $probeSrc
if ($LASTEXITCODE -ne 0) { Write-Host 'FAIL | javac (probe) failed' -ForegroundColor Red; exit 1 }
$jar = Join-Path $work 'dummy-mod.jar'
# Use the JDK jar tool: it writes explicit directory entries, which the classloader needs for
# getResource("<dir>") to resolve. (Gradle's jar task does the same, so this matches real mod jars.)
$jarTool = Join-Path $jdkHome "bin\jar$exe"
Push-Location $content
try { & $jarTool cf $jar . } finally { Pop-Location }
if ($LASTEXITCODE -ne 0) { Write-Host 'FAIL | jar tool failed' -ForegroundColor Red; exit 1 }
$probe = [System.IO.Compression.ZipFile]::OpenRead($jar)
try {
    $hasDir = $null -ne $probe.GetEntry('assets/hats/models/item/')
} finally { $probe.Dispose() }
if (-not $hasDir) { Write-Host 'FAIL | the fixture jar has no directory entry for the models dir' -ForegroundColor Red; exit 1 }
Write-Host ("dummy jar: " + $jar)

# ---- compile stubs + real ModResources + harness
$sources = Get-ChildItem $src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
Write-Host "=== compiling the real ModResources against a FabricLoader stub ==="
& $javac -encoding UTF-8 -d $classes $sources
if ($LASTEXITCODE -ne 0) { Write-Host 'FAIL | javac failed' -ForegroundColor Red; exit 1 }

Write-Host "=== running zipfs regression assertions ==="
& $java '-Dfile.encoding=UTF-8' -cp $classes Harness $jar
$code = $LASTEXITCODE
Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
exit $code
