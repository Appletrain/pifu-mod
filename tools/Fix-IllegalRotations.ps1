# Fix-IllegalRotations.ps1 -- bake Minecraft-illegal element rotations into geometry.
#
# PREFER THE AUTOMATIC SPLIT INSTEAD (2026-10-03): add-skin.ps1 now notices a rotation Minecraft rejects and
# moves the elements -- verbatim, with no value changed -- into assets/pifu/geometry/<type>/<id>.json, which
# PifuMeshModel renders with self-built quads and NO angle limit (README section 2.17). This tool is the
# older, lossy workaround: it REWRITES the author's numbers (the rotation becomes 0, faces get relabelled),
# so under the owner's rule ("never edit a submission's values") run it only when the owner explicitly asks
# for that one mechanical conversion.
#
# Minecraft's model loader only accepts element rotation angles -45 / -22.5 / 0 / 22.5 / 45.
# Anything else makes the WHOLE model fail to load:
#   com.google.gson.JsonParseException: Invalid rotation 90.0 found, only -45/-22.5/0/22.5/45 allowed
#   Failed to load model starrailexpress:models/item/skins/bat/efikt_katana.json
#
# This tool rewrites such a model without touching the artwork:
#   * the rotation matrix R (axis + angle, multiples of 90 only) is applied to the element's box,
#     so the geometry ends up exactly where the rotation used to put it;
#   * each face keeps its own UV, but moves to the face key whose normal is R * normal;
#   * the element's rotation becomes angle 0.
# Angles that are NOT multiples of 90 (e.g. 30) cannot be represented this way and are reported, not touched.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\Fix-IllegalRotations.ps1                 # report only (dry run)
#   .\tools\Fix-IllegalRotations.ps1 -Apply          # rewrite the files in place (owner approval required)
#   .\tools\Fix-IllegalRotations.ps1 -Apply -Path <dir>

param(
    [switch]$Apply,
    [string[]]$Path = @(),
    [string]$JavaHome = ''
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

$jdkHome = $JavaHome
if ([string]::IsNullOrWhiteSpace($jdkHome)) { $jdkHome = $env:JAVA_HOME }
if ([string]::IsNullOrWhiteSpace($jdkHome)) {
    $javacCmd = Get-Command javac -ErrorAction SilentlyContinue
    if ($null -ne $javacCmd) { $jdkHome = Split-Path (Split-Path $javacCmd.Source -Parent) -Parent }
}
if ([string]::IsNullOrWhiteSpace($jdkHome)) { Write-Host 'FAIL | set JAVA_HOME (needs a JDK 21)' -ForegroundColor Red; exit 1 }
$javac = Join-Path $jdkHome 'bin\javac.exe'
$java = Join-Path $jdkHome 'bin\java.exe'

$gson = Get-ChildItem (Join-Path $env:USERPROFILE '.gradle\caches\modules-2\files-2.1\com.google.code.gson\gson') -Recurse -Filter 'gson-*.jar' -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notlike '*-sources.jar' -and $_.Name -notlike '*-javadoc.jar' } |
    ForEach-Object {
        $raw = $_.Name -replace '^gson-', '' -replace '\.jar$', ''
        $parsed = $null
        try { $parsed = [version]$raw } catch { $parsed = $null }
        if ($null -ne $parsed) { [pscustomobject]@{ File = $_; Version = $parsed } }
    } |
    Sort-Object Version -Descending | Select-Object -First 1
if ($null -eq $gson) { Write-Host 'FAIL | gson jar not found in the Gradle cache' -ForegroundColor Red; exit 1 }
$gsonJar = $gson.File.FullName

$work = Join-Path $env:TEMP ('pifu-rotfix-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
$src = Join-Path $work 'src'
$classes = Join-Path $work 'classes'
New-Item -ItemType Directory -Path $src, $classes -Force | Out-Null
$enc = New-Object System.Text.UTF8Encoding($false)

$fixer = @'
import com.google.gson.*;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Bakes multiples-of-90 element rotations into geometry so Minecraft accepts the model. */
public final class RotFixer {
    private static final double[] ALLOWED = {-45.0, -22.5, 0.0, 22.5, 45.0};
    private static final Map<String, int[]> NORMALS = new LinkedHashMap<>();
    static {
        NORMALS.put("down", new int[]{0, -1, 0});
        NORMALS.put("up", new int[]{0, 1, 0});
        NORMALS.put("north", new int[]{0, 0, -1});
        NORMALS.put("south", new int[]{0, 0, 1});
        NORMALS.put("west", new int[]{-1, 0, 0});
        NORMALS.put("east", new int[]{1, 0, 0});
    }

    private static boolean allowed(double angle) {
        for (double a : ALLOWED) if (Math.abs(a - angle) < 1.0E-6) return true;
        return false;
    }

    /** Right-handed rotation matrix for an axis + a multiple of 90 degrees. */
    private static double[][] matrix(String axis, double angle) {
        double rad = Math.toRadians(angle);
        double c = Math.round(Math.cos(rad) * 1.0E9) / 1.0E9;
        double s = Math.round(Math.sin(rad) * 1.0E9) / 1.0E9;
        switch (axis) {
            case "x": return new double[][]{{1, 0, 0}, {0, c, -s}, {0, s, c}};
            case "y": return new double[][]{{c, 0, s}, {0, 1, 0}, {-s, 0, c}};
            case "z": return new double[][]{{c, -s, 0}, {s, c, 0}, {0, 0, 1}};
            default: return null;
        }
    }

    private static double[] mul(double[][] m, double[] v) {
        return new double[]{
                m[0][0] * v[0] + m[0][1] * v[1] + m[0][2] * v[2],
                m[1][0] * v[0] + m[1][1] * v[1] + m[1][2] * v[2],
                m[2][0] * v[0] + m[2][1] * v[1] + m[2][2] * v[2]};
    }

    private static double[] absMul(double[][] m, double[] v) {
        double[] r = mul(m, v);
        return new double[]{Math.abs(r[0]), Math.abs(r[1]), Math.abs(r[2])};
    }

    private static double[] vec(JsonArray a) {
        return new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
    }

    private static JsonArray arr(double[] v) {
        JsonArray a = new JsonArray();
        for (double d : v) a.add(round(d));
        return a;
    }

    /** Keeps Blockbench-friendly numbers: integral values stay integral, others keep 4 decimals. */
    private static JsonElement round(double value) {
        double r = Math.round(value * 10000.0) / 10000.0;
        if (Math.abs(r - Math.rint(r)) < 1.0E-9) return new JsonPrimitive((long) Math.rint(r));
        return new JsonPrimitive(r);
    }

    private static String faceKey(int[] n) {
        for (Map.Entry<String, int[]> e : NORMALS.entrySet()) {
            int[] v = e.getValue();
            if (v[0] == n[0] && v[1] == n[1] && v[2] == n[2]) return e.getKey();
        }
        return null;
    }

    public static void main(String[] args) throws IOException {
        boolean apply = args.length > 0 && "apply".equals(args[0]);
        Path listFile = Paths.get(args[1]);
        int bakedTotal = 0;
        int unsupportedTotal = 0;
        int filesBaked = 0;
        for (String raw : Files.readAllLines(listFile, StandardCharsets.UTF_8)) {
            if (raw.isBlank()) continue;
            Path file = Paths.get(raw.trim());
            int baked = fix(file, apply);
            if (baked > 0) { bakedTotal += baked; filesBaked++; System.out.println("BAKED|" + file.getFileName() + "|" + baked); }
        }
        System.out.println("TOTAL|" + bakedTotal + "|" + filesBaked);
    }

    private static int fix(Path file, boolean apply) throws IOException {
        String text = new String(Files.readAllBytes(file), StandardCharsets.UTF_8);
        JsonObject root = JsonParser.parseString(text).getAsJsonObject();
        JsonElement elementsEl = root.get("elements");
        if (elementsEl == null || !elementsEl.isJsonArray()) { return 0; }

        int baked = 0;
        List<String> skipped = new ArrayList<>();
        for (JsonElement el : elementsEl.getAsJsonArray()) {
            JsonObject element = el.getAsJsonObject();
            JsonElement rotEl = element.get("rotation");
            if (rotEl == null || !rotEl.isJsonObject()) continue;
            JsonObject rot = rotEl.getAsJsonObject();
            double angle = rot.has("angle") ? rot.get("angle").getAsDouble() : 0;
            if (allowed(angle)) continue;

            String axis = rot.has("axis") ? rot.get("axis").getAsString() : "y";
            double[][] m = matrix(axis, angle);
            if (m == null || Math.abs(angle % 90.0) > 1.0E-9) {
                skipped.add(axis + ":" + angle);
                continue;
            }

            double[] from = vec(element.getAsJsonArray("from"));
            double[] to = vec(element.getAsJsonArray("to"));
            double[] origin = rot.has("origin") ? vec(rot.getAsJsonArray("origin")) : new double[]{0, 0, 0};

            double[] center = {(from[0] + to[0]) / 2, (from[1] + to[1]) / 2, (from[2] + to[2]) / 2};
            double[] extents = {to[0] - from[0], to[1] - from[1], to[2] - from[2]};
            double[] rel = {center[0] - origin[0], center[1] - origin[1], center[2] - origin[2]};
            double[] rotated = mul(m, rel);
            double[] newCenter = {origin[0] + rotated[0], origin[1] + rotated[1], origin[2] + rotated[2]};
            double[] newExtents = absMul(m, extents);

            double[] newFrom = new double[3];
            double[] newTo = new double[3];
            for (int i = 0; i < 3; i++) {
                newFrom[i] = newCenter[i] - newExtents[i] / 2;
                newTo[i] = newCenter[i] + newExtents[i] / 2;
            }
            element.add("from", arr(newFrom));
            element.add("to", arr(newTo));

            // Faces keep their UV; the key moves to the face whose normal is R * normal.
            JsonObject oldFaces = element.has("faces") ? element.getAsJsonObject("faces") : new JsonObject();
            JsonObject newFaces = new JsonObject();
            for (Map.Entry<String, JsonElement> face : oldFaces.entrySet()) {
                int[] n = NORMALS.get(face.getKey());
                if (n == null) { newFaces.add(face.getKey(), face.getValue()); continue; }
                double[] rn = mul(m, new double[]{n[0], n[1], n[2]});
                String key = faceKey(new int[]{(int) Math.round(rn[0]), (int) Math.round(rn[1]), (int) Math.round(rn[2])});
                if (key == null) { newFaces.add(face.getKey(), face.getValue()); continue; }
                newFaces.add(key, face.getValue());
            }
            element.add("faces", newFaces);

            JsonObject zeroed = new JsonObject();
            zeroed.addProperty("angle", 0);
            zeroed.addProperty("axis", axis);
            zeroed.add("origin", rot.has("origin") ? rot.get("origin") : arr(new double[]{0, 0, 0}));
            element.add("rotation", zeroed);
            baked++;
        }

        if (!skipped.isEmpty()) {
            System.out.println("UNSUPPORTED|" + file.getFileName() + "|" + String.join(",", skipped));
        }
        if (baked > 0 && apply) {
            Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
            Files.write(file, gson.toJson(root).getBytes(StandardCharsets.UTF_8));
        }
        return baked;
    }
}
'@
[System.IO.File]::WriteAllText((Join-Path $src 'RotFixer.java'), $fixer, $enc)

Write-Host "=== compiling the rotation baker ==="
& $javac -encoding UTF-8 -cp $gsonJar -d $classes (Join-Path $src 'RotFixer.java')
if ($LASTEXITCODE -ne 0) { Write-Host 'FAIL | javac failed' -ForegroundColor Red; exit 1 }

$mode = if ($Apply) { 'apply' } else { 'report' }
Write-Host ("=== mode: " + $mode + " ===")
# One JVM run for every model: starting a JVM per file takes minutes across ~760 models.
$listFile = Join-Path $work 'models.txt'
$all = New-Object System.Collections.ArrayList
foreach ($dir in $Path) {
    if (-not (Test-Path $dir)) { continue }
    foreach ($file in (Get-ChildItem $dir -Recurse -Filter *.json)) { [void]$all.Add($file.FullName) }
}
[System.IO.File]::WriteAllLines($listFile, [string[]]$all, $enc)
Write-Host ("scanning " + $all.Count + " model file(s)")
$out = & $java '-Dfile.encoding=UTF-8' -cp ($classes + ';' + $gsonJar) RotFixer $mode $listFile
$bakedTotal = 0
$unsupported = @()
foreach ($line in @($out)) {
    if ($line -like 'BAKED|*') {
        $parts = $line.Split('|')
        $bakedTotal += [int]$parts[2]
        Write-Host ("  " + $parts[1] + " : baked " + $parts[2] + " rotation(s)")
    } elseif ($line -like 'UNSUPPORTED|*') {
        $unsupported += $line
        Write-Host ("  UNSUPPORTED " + $line.Substring(12)) -ForegroundColor Yellow
    } elseif ($line -like 'TOTAL|*') {
        $bakedTotal = [int]($line.Split('|')[1])
    }
}
Write-Host ("=== baked " + $bakedTotal + " rotation(s); unsupported: " + $unsupported.Count + " ===")
Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
if (-not $Apply -and $bakedTotal -gt 0) {
    Write-Host "re-run with -Apply to rewrite the files" -ForegroundColor Yellow
}
if ($unsupported.Count -gt 0) { exit 1 }
exit 0
