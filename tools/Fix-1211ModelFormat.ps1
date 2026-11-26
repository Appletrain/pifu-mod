# Fix-1211ModelFormat.ps1 -- make 1.21.4-era model exports load on Minecraft 1.21.1.
#
# Two independent problems are fixed here, both first seen in the 2026-09-29 hat batch:
#
#  1. MULTI-AXIS ELEMENT ROTATION. Newer Blockbench/exports write
#         "rotation": { "x": 0, "y": 90, "z": 0, "origin": [...] }
#     Minecraft 1.21.1 does not know that form; it only reads "axis" and dies with
#         com.google.gson.JsonSyntaxException: Missing axis, expected to find a string
#     which rejects the WHOLE model (the wardrobe shows the skin as "missing resource").
#     This tool converts each such rotation to the single-axis form:
#         * every component is split into  n*90  +  remainder
#         * the n*90 part is baked into the box geometry (rotating the corners and taking the
#           axis-aligned bounding box -- exact, because a 90 degree rotation keeps the box axis aligned)
#         * the remainder stays as { "angle": <snapped>, "axis": ... , "origin": ... }
#           snapped to MC's legal set -45/-22.5/0/22.5/45 (at most 11.25 degrees off)
#         * if several axes keep a remainder, the largest one becomes the element rotation and the
#           smaller ones are bounding-box baked (reported as approximate)
#
#  2. ELEMENT BOUNDS. Minecraft only accepts element coordinates within -16 .. 32
#     ("'to' specifier exceeds the allowed boundaries"). Out-of-range geometry is moved back inside,
#     and every "display" entry is compensated so the rendered result is IDENTICAL:
#         new = (old - anchor) * s + anchor + shift      (affine)
#         scale' = scale / s ,  translation' = translation + R * scale * (anchor - (anchor + shift) / s)
#     R comes from the display entry's axis-angle rotation, so the compensation is exact even for a
#     rotated display transform. No geometry is squashed: a model that only hangs over one edge is
#     translated, never scaled.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\Fix-1211ModelFormat.ps1                     # report only
#   .\tools\Fix-1211ModelFormat.ps1 -Apply
#   .\tools\Fix-1211ModelFormat.ps1 -Path <dir> -Apply
param(
    [switch]$Apply,
    [string[]]$Path = @()
)

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
$resRoot = Join-Path $projectRoot 'src\main\resources'
if ($Path.Count -eq 0) {
    $Path = @(
        (Join-Path $resRoot 'assets\hats\models'),
        (Join-Path $resRoot 'assets\starrailexpress\models\item\skins')
    )
}

# ---- toolchain: JDK + gson from the Gradle cache (same harness as Fix-IllegalRotations.ps1)
$jdkHome = $env:JAVA_HOME
if ([string]::IsNullOrWhiteSpace($jdkHome) -or -not (Test-Path (Join-Path $jdkHome 'bin\javac.exe'))) {
    $javacCmd = Get-Command javac -ErrorAction SilentlyContinue
    if ($null -ne $javacCmd) { $jdkHome = Split-Path (Split-Path $javacCmd.Source -Parent) -Parent }
}
if ([string]::IsNullOrWhiteSpace($jdkHome)) { Write-Host 'FAIL | set JAVA_HOME (needs a JDK 21)' -ForegroundColor Red; exit 1 }
$javac = Join-Path $jdkHome 'bin\javac.exe'
$java = Join-Path $jdkHome 'bin\java.exe'

$gson = Get-ChildItem (Join-Path $env:USERPROFILE '.gradle\caches\modules-2\files-2.1\com.google.code.gson\gson') -Recurse -Filter 'gson-*.jar' -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notlike '*-sources.jar' -and $_.Name -notlike '*-javadoc.jar' } |
    ForEach-Object { [pscustomobject]@{ File = $_; Version = [version](($_.Name -replace '^gson-', '') -replace '\.jar$', '') } } |
    Sort-Object Version -Descending | Select-Object -First 1
if ($null -eq $gson) { Write-Host 'FAIL | gson jar not found in the Gradle cache' -ForegroundColor Red; exit 1 }
$gsonJar = $gson.File.FullName
if (-not (Test-Path $gsonJar)) { Write-Host ('FAIL | gson jar path is not usable: ' + $gsonJar) -ForegroundColor Red; exit 1 }

$work = Join-Path ([System.IO.Path]::GetTempPath()) ('pifu-1211-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
$src = Join-Path $work 'src'
$classes = Join-Path $work 'classes'
New-Item -ItemType Directory -Path $src -Force | Out-Null
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$enc = New-Object System.Text.UTF8Encoding($false)

$fixer = @'
import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Converts 1.21.4-era element rotations to the 1.21.1 single-axis form and pulls geometry back into -16..32. */
public final class Model1211Fixer {
    private static final double[] ALLOWED = {-45.0, -22.5, 0.0, 22.5, 45.0};
    private static final double MIN = -16.0;
    private static final double MAX = 32.0;
    private static final String[] AXES = {"x", "y", "z"};

    public static void main(String[] args) throws Exception {
        boolean apply = args[0].equals("apply");
        List<String> files = Files.readAllLines(Paths.get(args[1]), StandardCharsets.UTF_8);
        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        int converted = 0;
        int snapped = 0;
        int approxBaked = 0;
        int boundsFixed = 0;
        int approxBounds = 0;
        List<String> unsupported = new ArrayList<>();

        for (String name : files) {
            Path path = Paths.get(name);
            JsonObject root;
            try {
                root = JsonParser.parseString(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).getAsJsonObject();
            } catch (Exception ex) {
                continue;
            }
            if (!root.has("elements") || !root.get("elements").isJsonArray()) continue;
            boolean changed = false;

            for (JsonElement element : root.getAsJsonArray("elements")) {
                if (!element.isJsonObject()) continue;
                JsonObject e = element.getAsJsonObject();
                if (!e.has("from") || !e.has("to")) continue;
                double[] from = vec(e.getAsJsonArray("from"));
                double[] to = vec(e.getAsJsonArray("to"));

                if (e.has("rotation") && e.get("rotation").isJsonObject()) {
                    JsonObject rot = e.getAsJsonObject("rotation");
                    if (rot.has("axis")) {
                        if (rot.has("angle")) {
                            double a = rot.get("angle").getAsDouble();
                            if (!allowed(a)) {
                                rot.add("angle", num(snap(a)));
                                snapped++;
                                changed = true;
                            }
                        }
                    } else if (rot.has("x") || rot.has("y") || rot.has("z")) {
                        double[] origin = rot.has("origin") && rot.get("origin").isJsonArray()
                                ? vec(rot.getAsJsonArray("origin"))
                                : new double[]{(from[0] + to[0]) / 2.0, (from[1] + to[1]) / 2.0, (from[2] + to[2]) / 2.0};
                        double[] value = {opt(rot, "x"), opt(rot, "y"), opt(rot, "z")};
                        // FULL-COMPOSITE bake: rotate the box's eight corners by the complete rotation
                        // (Rz*Ry*Rx, the Blockbench/MC order) about the origin and keep the axis-aligned
                        // bounding box. The bounding box of a rotated box has the SAME CENTRE as the
                        // rotated box, so a piece can never drift away from its neighbours -- which is
                        // exactly what earlier strategies got wrong (2026-09-29: a 149-cube sword whose
                        // tip ended up 7.7 units away). Multiples of 90 stay pixel-exact; other angles
                        // make the piece a slightly fuller box (it is a superset), never a moved one.
                        double rx = opt(rot, "x");
                        double ry = opt(rot, "y");
                        double rz = opt(rot, "z");
                        double[][] baked = rotateBoxFull(from, to, origin, rx, ry, rz);
                        from = baked[0];
                        to = baked[1];
                        e.remove("rotation");
                        boolean exact = onlyMultiplesOf90(rx) && onlyMultiplesOf90(ry) && onlyMultiplesOf90(rz);
                        if (!exact) approxBaked++;
                        converted++;
                        changed = true;
                    }
                }
                e.add("from", arr(from));
                e.add("to", arr(to));
            }

            // ---- element bounds: move the whole model back inside -16..32 and compensate every display
            double[] lo = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
            double[] hi = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
            for (JsonElement element : root.getAsJsonArray("elements")) {
                JsonObject e = element.getAsJsonObject();
                if (!e.has("from") || !e.has("to")) continue;
                double[] f = vec(e.getAsJsonArray("from"));
                double[] t = vec(e.getAsJsonArray("to"));
                for (int i = 0; i < 3; i++) {
                    lo[i] = Math.min(lo[i], Math.min(f[i], t[i]));
                    hi[i] = Math.max(hi[i], Math.max(f[i], t[i]));
                }
            }
            boolean violates = false;
            double s = 1.0;
            for (int i = 0; i < 3; i++) {
                if (lo[i] < MIN - 1.0E-6 || hi[i] > MAX + 1.0E-6) violates = true;
                double extent = hi[i] - lo[i];
                if (extent > (MAX - MIN)) s = Math.min(s, (MAX - MIN) / extent);
            }
            if (violates) {
                double[] anchor = {(lo[0] + hi[0]) / 2.0, (lo[1] + hi[1]) / 2.0, (lo[2] + hi[2]) / 2.0};
                double[] shift = new double[3];
                for (int i = 0; i < 3; i++) {
                    double newLo = (lo[i] - anchor[i]) * s + anchor[i];
                    double newHi = (hi[i] - anchor[i]) * s + anchor[i];
                    if (newLo < MIN) shift[i] = MIN - newLo;
                    else if (newHi > MAX) shift[i] = MAX - newHi;
                }
                if (s < 1.0) approxBounds++;
                for (JsonElement element : root.getAsJsonArray("elements")) {
                    JsonObject e = element.getAsJsonObject();
                    if (!e.has("from") || !e.has("to")) continue;
                    double[] f = vec(e.getAsJsonArray("from"));
                    double[] t = vec(e.getAsJsonArray("to"));
                    double[] nf = new double[3];
                    double[] nt = new double[3];
                    for (int i = 0; i < 3; i++) {
                        nf[i] = (f[i] - anchor[i]) * s + anchor[i] + shift[i];
                        nt[i] = (t[i] - anchor[i]) * s + anchor[i] + shift[i];
                    }
                    e.add("from", arr(nf));
                    e.add("to", arr(nt));
                    if (e.has("rotation") && e.get("rotation").isJsonObject()) {
                        JsonObject rot = e.getAsJsonObject("rotation");
                        if (rot.has("origin") && rot.get("origin").isJsonArray()) {
                            double[] o = vec(rot.getAsJsonArray("origin"));
                            double[] no = new double[3];
                            for (int i = 0; i < 3; i++) no[i] = (o[i] - anchor[i]) * s + anchor[i] + shift[i];
                            rot.add("origin", arr(no));
                        }
                    }
                }
                for (int i = 0; i < 3; i++) {
                    if (Math.abs(shift[i]) < 1.0E-9 && Math.abs(s - 1.0) < 1.0E-9) continue;
                }
                if (root.has("display") && root.get("display").isJsonObject()) {
                    double[] k = new double[3];
                    for (int i = 0; i < 3; i++) k[i] = anchor[i] - (anchor[i] + shift[i]) / s;
                    for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("display").entrySet()) {
                        if (!entry.getValue().isJsonObject()) continue;
                        JsonObject d = entry.getValue().getAsJsonObject();
                        double[] scale = d.has("scale") && d.get("scale").isJsonArray() ? vec(d.getAsJsonArray("scale")) : new double[]{1, 1, 1};
                        double[] translation = d.has("translation") && d.get("translation").isJsonArray() ? vec(d.getAsJsonArray("translation")) : new double[]{0, 0, 0};
                        double[] moved = rotateVector(translation, d);
                        double[] delta = new double[3];
                        for (int i = 0; i < 3; i++) delta[i] = scale[i] * k[i];
                        double[] rotatedDelta = rotateVector(delta, d);
                        double[] newTranslation = new double[3];
                        for (int i = 0; i < 3; i++) newTranslation[i] = translation[i] + rotatedDelta[i];
                        double[] newScale = new double[3];
                        for (int i = 0; i < 3; i++) newScale[i] = scale[i] / s;
                        if (d.has("translation") || Math.abs(newTranslation[0]) + Math.abs(newTranslation[1]) + Math.abs(newTranslation[2]) > 1.0E-9) {
                            d.add("translation", arr(newTranslation));
                        }
                        if (d.has("scale") || Math.abs(s - 1.0) > 1.0E-9) d.add("scale", arr(newScale));
                    }
                }
                boundsFixed++;
                changed = true;
            }

            if (!changed) continue;
            if (apply) {
                Files.write(path, gson.toJson(root).getBytes(StandardCharsets.UTF_8));
            }
            System.out.println("FIXED|" + path.getFileName() + "|converted=" + converted + "|bounds=" + (violates ? 1 : 0));
        }

        System.out.println("TOTAL|" + converted + "|" + snapped + "|" + boundsFixed + "|" + approxBaked + "|" + approxBounds);
        for (String u : unsupported) System.out.println("UNSUPPORTED|" + u);
        System.out.flush();
    }

    /** Rotates both corners of a box about an origin and returns the axis-aligned bounding box. */
    private static double[][] rotateBox(double[] from, double[] to, double[] origin, String axis, double degrees) {
        double[] lo = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] hi = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < 8; i++) {
            double[] corner = {
                    ((i & 1) == 0 ? from[0] : to[0]),
                    ((i & 2) == 0 ? from[1] : to[1]),
                    ((i & 4) == 0 ? from[2] : to[2])};
            double[] r = rotate(corner, origin, axis, degrees);
            for (int a = 0; a < 3; a++) {
                lo[a] = Math.min(lo[a], r[a]);
                hi[a] = Math.max(hi[a], r[a]);
            }
        }
        return new double[][]{lo, hi};
    }

    /** True when the angle is a whole multiple of 90 (such a rotation keeps boxes pixel-exact). */
    private static boolean onlyMultiplesOf90(double angle) {
        double k = Math.rint(angle / 90.0);
        return Math.abs(angle - 90.0 * k) < 1.0E-6;
    }

    /**
     * Rotates a box by the complete rotation Rz * Ry * Rx about the origin and returns the
     * axis-aligned bounding box of the result. Exact for multiples of 90 (the box stays a box);
     * otherwise it is the smallest axis-aligned box containing the tilted one -- same centre,
     * so nothing drifts.
     */
    private static double[][] rotateBoxFull(double[] from, double[] to, double[] origin, double rx, double ry, double rz) {
        double[] lo = {Double.MAX_VALUE, Double.MAX_VALUE, Double.MAX_VALUE};
        double[] hi = {-Double.MAX_VALUE, -Double.MAX_VALUE, -Double.MAX_VALUE};
        for (int i = 0; i < 8; i++) {
            double[] corner = {
                    ((i & 1) == 0 ? from[0] : to[0]),
                    ((i & 2) == 0 ? from[1] : to[1]),
                    ((i & 4) == 0 ? from[2] : to[2])};
            double[] r = rotateFull(corner, origin, rx, ry, rz);
            for (int a = 0; a < 3; a++) {
                lo[a] = Math.min(lo[a], r[a]);
                hi[a] = Math.max(hi[a], r[a]);
            }
        }
        return new double[][]{lo, hi};
    }

    /** Point rotated by Rz * Ry * Rx about an origin. */
    private static double[] rotateFull(double[] point, double[] origin, double rx, double ry, double rz) {
        double x = point[0] - origin[0];
        double y = point[1] - origin[1];
        double z = point[2] - origin[2];
        double dx = Math.toRadians(rx);
        double dy = Math.toRadians(ry);
        double dz = Math.toRadians(rz);
        double cx = Math.cos(dx);
        double sx = Math.sin(dx);
        double cy = Math.cos(dy);
        double sy = Math.sin(dy);
        double cz = Math.cos(dz);
        double sz = Math.sin(dz);
        double y1 = y * cx - z * sx;
        double z1 = y * sx + z * cx;
        double x1 = x;
        double x2 = x1 * cy + z1 * sy;
        double z2 = -x1 * sy + z1 * cy;
        double y2 = y1;
        double x3 = x2 * cz - y2 * sz;
        double y3 = x2 * sz + y2 * cz;
        double z3 = z2;
        return new double[]{x3 + origin[0], y3 + origin[1], z3 + origin[2]};
    }

    private static double[] rotate(double[] point, double[] origin, String axis, double degrees) {
        double x = point[0] - origin[0];
        double y = point[1] - origin[1];
        double z = point[2] - origin[2];
        double rad = Math.toRadians(degrees);
        double c = Math.cos(rad);
        double s = Math.sin(rad);
        double nx = x;
        double ny = y;
        double nz = z;
        if (axis.equals("x")) {
            ny = y * c - z * s;
            nz = y * s + z * c;
        } else if (axis.equals("y")) {
            nx = x * c + z * s;
            nz = -x * s + z * c;
        } else {
            nx = x * c - y * s;
            ny = x * s + y * c;
        }
        return new double[]{nx + origin[0], ny + origin[1], nz + origin[2]};
    }

    /** Applies the axis-angle rotation of a display entry to a vector (Rodrigues). */
    private static double[] rotateVector(double[] v, JsonObject display) {
        if (!display.has("rotation") || !display.get("rotation").isJsonArray()) return v;
        double[] axisAngle = vec(display.getAsJsonArray("rotation"));
        double angle = Math.sqrt(axisAngle[0] * axisAngle[0] + axisAngle[1] * axisAngle[1] + axisAngle[2] * axisAngle[2]);
        if (angle < 1.0E-9) return v;
        double ux = axisAngle[0] / angle;
        double uy = axisAngle[1] / angle;
        double uz = axisAngle[2] / angle;
        double rad = Math.toRadians(angle);
        double c = Math.cos(rad);
        double s = Math.sin(rad);
        double dot = ux * v[0] + uy * v[1] + uz * v[2];
        double[] cross = {uy * v[2] - uz * v[1], uz * v[0] - ux * v[2], ux * v[1] - uy * v[0]};
        return new double[]{
                v[0] * c + cross[0] * s + ux * dot * (1 - c),
                v[1] * c + cross[1] * s + uy * dot * (1 - c),
                v[2] * c + cross[2] * s + uz * dot * (1 - c)};
    }

    private static boolean allowed(double angle) {
        for (double a : ALLOWED) if (Math.abs(a - angle) < 1.0E-6) return true;
        return false;
    }

    private static double snap(double angle) {
        double best = ALLOWED[0];
        for (double a : ALLOWED) if (Math.abs(a - angle) < Math.abs(best - angle)) best = a;
        return best;
    }

    private static double opt(JsonObject o, String key) {
        return o.has(key) ? o.get(key).getAsDouble() : 0.0;
    }

    private static double[] vec(JsonArray a) {
        return new double[]{a.get(0).getAsDouble(), a.get(1).getAsDouble(), a.get(2).getAsDouble()};
    }

    private static JsonArray arr(double[] v) {
        JsonArray a = new JsonArray();
        for (double d : v) a.add(num(d));
        return a;
    }

    private static JsonElement num(double value) {
        double r = Math.round(value * 10000.0) / 10000.0;
        if (Math.abs(r - Math.rint(r)) < 1.0E-9) return new JsonPrimitive((long) Math.rint(r));
        return new JsonPrimitive(r);
    }
}
'@
[System.IO.File]::WriteAllText((Join-Path $src 'Model1211Fixer.java'), $fixer, $enc)

Write-Host '=== compiling the 1.21.1 model-format fixer ==='
& $javac -encoding UTF-8 -cp $gsonJar -d $classes (Join-Path $src 'Model1211Fixer.java')
if ($LASTEXITCODE -ne 0) { Write-Host 'FAIL | javac failed' -ForegroundColor Red; exit 1 }

$mode = if ($Apply) { 'apply' } else { 'report' }
$listFile = Join-Path $work 'models.txt'
$all = New-Object System.Collections.ArrayList
foreach ($dir in $Path) {
    if (-not (Test-Path $dir)) { continue }
    foreach ($file in (Get-ChildItem $dir -Recurse -Filter *.json)) { [void]$all.Add($file.FullName) }
}
[System.IO.File]::WriteAllLines($listFile, [string[]]$all, $enc)
Write-Host ("mode: " + $mode + "   scanning " + $all.Count + " model file(s)")
$out = & $java '-Dfile.encoding=UTF-8' -cp ($classes + ';' + $gsonJar) Model1211Fixer $mode $listFile

$fixedFiles = 0
$total = $null
foreach ($line in @($out)) {
    if ($line -like 'FIXED|*') {
        $parts = $line.Split('|')
        $fixedFiles++
        Write-Host ("  " + $(if ($Apply) { 'fixed' } else { 'would fix' }) + " " + $parts[1] + "  (multi-axis rotations, bounds fixed=" + ($parts[3] -replace 'bounds=','') + ")")
    } elseif ($line -like 'TOTAL|*') {
        $total = $line.Split('|')
    } elseif ($line -like 'UNSUPPORTED|*') {
        Write-Host ("  UNSUPPORTED " + $line.Substring(12)) -ForegroundColor Yellow
    }
}
Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue

if ($null -ne $total) {
    Write-Host ("=== " + $fixedFiles + " file(s); multi-axis rotations converted: " + $total[1] +
            "; angles snapped: " + $total[2] + "; files pulled inside the bounds: " + $total[3] +
            "; approximate sub-rotations: " + $total[4] + " " + $(if ($Apply) { '(written)' } else { '(pass -Apply)' }) + " ===")
}
if (-not $Apply -and $fixedFiles -gt 0) { Write-Host 're-run with -Apply to rewrite the files' -ForegroundColor Yellow }
exit 0
