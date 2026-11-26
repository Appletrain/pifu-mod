# Convert-Bbmodel.ps1 -- turn Blockbench .bbmodel projects into Minecraft 1.21.1 model json + png.
#
# A .bbmodel is Blockbench's project file (plain json). Minecraft cannot read it, but everything needed
# is inside: cubes (from/to/inflate/rotation/origin/faces), the texture images (embedded as
# "data:image/png;base64,...") and optionally Blockbench's own "display" section.
#
# What this emits, per project:
#   <id>.json          MC model: elements + textures + texture_size   (faces keep their uv/rotation)
#   <id>.png, <id>_2.png ...   one file per embedded texture, in texture-index order
#
# Conversions that matter:
#   * uv: Blockbench stores uv in TEXTURE PIXELS (0..resolution), Minecraft uses a 0..16 grid scaled by
#     "texture_size". So uv_mc = uv_bb * 16 / resolution and "texture_size" = [resolution, resolution].
#   * rotation: Blockbench cubes carry [x, y, z] degrees. That is emitted as the multi-axis form and
#     .\tools\Fix-1211ModelFormat.ps1 turns it into the 1.21.1 single-axis form (baking multiples of 90).
#   * inflate: Blockbench grows a cube outwards; Minecraft has no such field, so it is folded into
#     from/to (from -= inflate, to += inflate).
#   * textures referenced by a face use their index: "#0", "#1", ... in the same order as the png files.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
#
# Usage:
#   .\tools\Convert-Bbmodel.ps1 -Out <dir>                    # report only
#   .\tools\Convert-Bbmodel.ps1 -Out <dir> -Apply
#   .\tools\Convert-Bbmodel.ps1 -Out <dir> -Path <dir-with-bbmodel-files> -Apply
param(
    [string]$Out = '',
    [switch]$Apply,
    [string[]]$Path = @(),
    [string]$IdPrefix = 'pifu_',
    [hashtable]$IdMap = @{},
    [string]$IdMapFile = ''
)

# A JSON object {"<bbmodel base name>":"<skin id>"} is the only way to hand a map through
# `powershell -File` (a hashtable argument would arrive as a string).
if (-not [string]::IsNullOrWhiteSpace($IdMapFile)) {
    if (-not (Test-Path $IdMapFile)) { throw "id map file not found: $IdMapFile" }
    $json = [System.IO.File]::ReadAllText((Resolve-Path $IdMapFile).Path, [System.Text.Encoding]::UTF8) | ConvertFrom-Json
    foreach ($p in $json.PSObject.Properties) { $IdMap[$p.Name] = $p.Value }
}

$ErrorActionPreference = 'Stop'
$projectRoot = Split-Path -Parent $PSScriptRoot
if ([string]::IsNullOrWhiteSpace($Out)) { $Out = Join-Path $projectRoot 'build\bbmodel-out' }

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

$work = Join-Path ([System.IO.Path]::GetTempPath()) ('pifu-bb-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
$src = Join-Path $work 'src'
$classes = Join-Path $work 'classes'
New-Item -ItemType Directory -Path $src -Force | Out-Null
New-Item -ItemType Directory -Path $classes -Force | Out-Null
New-Item -ItemType Directory -Path $Out -Force | Out-Null
$enc = New-Object System.Text.UTF8Encoding($false)

$converter = @'
import com.google.gson.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.*;

/** Converts a Blockbench .bbmodel project into a Minecraft 1.21.1 model json plus its png textures. */
public final class BbModelConverter {
    private static final String[] DIRECTIONS = {"north", "east", "south", "west", "up", "down"};

    public static void main(String[] args) throws Exception {
        boolean apply = args[0].equals("apply");
        Path outDir = Paths.get(args[1]);
        String idPrefix = args[2];
        List<String> files = Files.readAllLines(Paths.get(args[3]), StandardCharsets.UTF_8);
        Gson gson = new GsonBuilder().setPrettyPrinting().disableHtmlEscaping().create();
        int converted = 0;
        for (String entry : files) {
            String name = entry;
            String forcedId = null;
            int bar = entry.indexOf('|');
            if (bar > 0) {
                name = entry.substring(0, bar);
                forcedId = entry.substring(bar + 1).trim();
                if (forcedId.isEmpty()) forcedId = null;
            }
            Path path = Paths.get(name);
            try {
                convertOne(path, forcedId, outDir, idPrefix, apply, gson);
                converted++;
            } catch (Throwable t) {
                System.out.println("FAILED|" + path.getFileName() + "|" + t.getClass().getSimpleName() + ": " + t.getMessage());
            }
        }
        System.out.println("TOTAL|" + converted);
        System.out.flush();
    }

    private static void convertOne(Path path, String forcedId, Path outDir, String idPrefix, boolean apply, Gson gson) throws Exception {
        {
            JsonObject root = JsonParser.parseString(new String(Files.readAllBytes(path), StandardCharsets.UTF_8)).getAsJsonObject();
            String base = path.getFileName().toString().replaceFirst("(?i)\\.bbmodel$", "");
            // keep only ascii-ish characters for the file/id part; a Chinese-only project name would
            // collapse to nothing, so the caller can pass an explicit id as "path|id" in the list file.
            String slug = base.replaceAll("[^A-Za-z0-9_]+", "_").replaceAll("^_+|_+$", "");
            if (slug.isEmpty()) slug = "unnamed";
            String id = forcedId != null ? forcedId : (idPrefix + slug.toLowerCase(Locale.ROOT));

            double resolution = 16.0;
            if (root.has("resolution") && root.get("resolution").isJsonObject()) {
                resolution = root.getAsJsonObject("resolution").get("width").getAsDouble();
            }

            // ---- textures: decode the embedded pngs, remember which index got which file name
            JsonArray textures = root.has("textures") && root.get("textures").isJsonArray() ? root.getAsJsonArray("textures") : new JsonArray();
            Map<Integer, String> textureRefs = new LinkedHashMap<>();
            List<String> writtenPngs = new ArrayList<>();
            int pngIndex = 0;
            for (int i = 0; i < textures.size(); i++) {
                JsonObject texture = textures.get(i).getAsJsonObject();
                byte[] png = null;
                if (texture.has("source")) {
                    String source = texture.get("source").getAsString();
                    int comma = source.indexOf(',');
                    if (source.startsWith("data:image") && comma > 0) {
                        try {
                            png = Base64.getDecoder().decode(source.substring(comma + 1));
                        } catch (IllegalArgumentException ex) {
                            png = null;
                        }
                    }
                }
                if (png == null || png.length == 0) {
                    System.out.println("NOTE|" + path.getFileName() + "|texture index " + i + " has no embedded image, faces using it reuse texture 0");
                    continue;
                }
                pngIndex++;
                String fileName = pngIndex == 1 ? (id + ".png") : (id + "_" + pngIndex + ".png");
                if (apply) Files.write(outDir.resolve(fileName), png);
                writtenPngs.add(fileName);
                textureRefs.put(i, "#" + i);
            }
            if (writtenPngs.isEmpty()) {
                throw new IllegalStateException("no embedded texture at all");
            }
            int firstIndex = textureRefs.keySet().iterator().next();

            // ---- elements
            JsonArray elements = new JsonArray();
            int exported = 0;
            int skippedFaces = 0;
            if (root.has("elements") && root.get("elements").isJsonArray()) {
                for (JsonElement element : root.getAsJsonArray("elements")) {
                    if (!element.isJsonObject()) continue;
                    JsonObject cube = element.getAsJsonObject();
                    if (cube.has("type") && !"cube".equals(cube.get("type").getAsString())) {
                        System.out.println("NOTE|" + path.getFileName() + "|non-cube element skipped (Minecraft json cannot express meshes)");
                        continue;
                    }
                    if (cube.has("export") && !cube.get("export").getAsBoolean()) continue;
                    if (!cube.has("from") || !cube.has("to")) continue;
                    double[] from = vec(cube.getAsJsonArray("from"));
                    double[] to = vec(cube.getAsJsonArray("to"));
                    if (cube.has("inflate")) {
                        double inflate = cube.get("inflate").getAsDouble();
                        for (int a = 0; a < 3; a++) { from[a] -= inflate; to[a] += inflate; }
                    }
                    JsonObject out = new JsonObject();
                    out.add("from", arr(from));
                    out.add("to", arr(to));
                    if (cube.has("rotation") && cube.get("rotation").isJsonArray()) {
                        double[] rot = vec(cube.getAsJsonArray("rotation"));
                        if (Math.abs(rot[0]) + Math.abs(rot[1]) + Math.abs(rot[2]) > 1.0E-9) {
                            JsonObject rotation = new JsonObject();
                            rotation.add("x", num(rot[0]));
                            rotation.add("y", num(rot[1]));
                            rotation.add("z", num(rot[2]));
                            if (cube.has("origin") && cube.get("origin").isJsonArray()) {
                                rotation.add("origin", arr(vec(cube.getAsJsonArray("origin"))));
                            }
                            out.add("rotation", rotation);
                        }
                    }
                    JsonObject faces = new JsonObject();
                    if (cube.has("faces") && cube.get("faces").isJsonObject()) {
                        for (String direction : DIRECTIONS) {
                            JsonObject face = cube.getAsJsonObject("faces").getAsJsonObject(direction);
                            if (face == null) continue;
                            double[] uv = faceUv(face, resolution);
                            if (uv == null) { skippedFaces++; continue; }
                            JsonObject outFace = new JsonObject();
                            outFace.add("uv", arr(uv));
                            int index = face.has("texture") ? face.get("texture").getAsInt() : firstIndex;
                            outFace.add("texture", new JsonPrimitive(textureRefs.getOrDefault(index, "#" + firstIndex)));
                            if (face.has("rotation")) outFace.add("rotation", num(face.get("rotation").getAsDouble()));
                            faces.add(direction, outFace);
                        }
                    }
                    if (faces.size() == 0) continue;
                    out.add("faces", faces);
                    elements.add(out);
                    exported++;
                }
            }

            // ---- textures block in index order, plus the particle texture (the wardrobe reads it)
            JsonObject textureBlock = new JsonObject();
            int n = 0;
            for (Map.Entry<Integer, String> entry : textureRefs.entrySet()) {
                String ref = n == 0 ? (id) : (id + "_" + (n + 1));
                textureBlock.add(String.valueOf(entry.getKey()), new JsonPrimitive(ref));
                n++;
            }
            String firstRef = textureBlock.get(String.valueOf(firstIndex)).getAsString();
            textureBlock.add("particle", new JsonPrimitive(firstRef));

            JsonObject model = new JsonObject();
            model.add("texture_size", arr(new double[]{resolution, resolution}));
            model.add("textures", textureBlock);
            model.add("elements", elements);
            if (root.has("display") && root.get("display").isJsonObject() && root.getAsJsonObject("display").size() > 0) {
                model.add("display", root.getAsJsonObject("display"));
            }
            model.addProperty("credit", "Converted from the author's Blockbench project by pifu");
            if (apply) Files.write(outDir.resolve(id + ".json"), gson.toJson(model).getBytes(StandardCharsets.UTF_8));
            System.out.println("CONVERTED|" + base + "|" + id + "|elements=" + exported + "|textures=" + writtenPngs.size() +
                    "|resolution=" + (int) resolution + "|display=" + (model.has("display") ? "yes" : "no") + "|skippedFaces=" + skippedFaces);
        }
    }

    /** Blockbench uv is "x1 y1 x2 y2" (or an array) in texture pixels -> Minecraft's 0..16 grid. */
    private static double[] faceUv(JsonObject face, double resolution) {
        if (!face.has("uv")) return null;
        JsonElement uv = face.get("uv");
        double[] values = new double[4];
        if (uv.isJsonArray()) {
            JsonArray a = uv.getAsJsonArray();
            if (a.size() < 4) return null;
            for (int i = 0; i < 4; i++) values[i] = a.get(i).getAsDouble();
        } else if (uv.isJsonPrimitive()) {
            String[] parts = uv.getAsString().trim().split("[\\s,]+");
            if (parts.length < 4) return null;
            for (int i = 0; i < 4; i++) values[i] = Double.parseDouble(parts[i]);
        } else {
            return null;
        }
        double scale = 16.0 / resolution;
        for (int i = 0; i < 4; i++) values[i] = values[i] * scale;
        return values;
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
[System.IO.File]::WriteAllText((Join-Path $src 'BbModelConverter.java'), $converter, $enc)

Write-Host '=== compiling the bbmodel converter ==='
& $javac -encoding UTF-8 -cp $gsonJar -d $classes (Join-Path $src 'BbModelConverter.java')
if ($LASTEXITCODE -ne 0) { Write-Host 'FAIL | javac failed' -ForegroundColor Red; exit 1 }

$listFile = Join-Path $work 'models.txt'
$all = New-Object System.Collections.ArrayList
$searchDirs = if ($Path.Count -gt 0) { $Path } else { @($projectRoot) }
foreach ($dir in $searchDirs) {
    if (-not (Test-Path $dir)) { continue }
    foreach ($file in (Get-ChildItem $dir -Recurse -Filter *.bbmodel)) {
        # an explicit id wins over the derived one: a Chinese-only project name cannot become an id
        $line = $file.FullName
        if ($IdMap.ContainsKey($file.BaseName)) { $line = $file.FullName + '|' + $IdMap[$file.BaseName] }
        [void]$all.Add($line)
    }
}
if ($all.Count -eq 0) { Write-Host 'no .bbmodel found' -ForegroundColor Yellow; Remove-Item $work -Recurse -Force; exit 0 }
[System.IO.File]::WriteAllLines($listFile, [string[]]$all, $enc)
Write-Host ("mode: " + $(if ($Apply) { 'apply' } else { 'report' }) + "   bbmodel files: " + $all.Count + "   -> " + $Out)
$out = & $java '-Dfile.encoding=UTF-8' -cp ($classes + ';' + $gsonJar) BbModelConverter $(if ($Apply) { 'apply' } else { 'report' }) $Out $IdPrefix $listFile

$converted = 0
foreach ($line in @($out)) {
    if ($line -like 'CONVERTED|*') {
        $converted++
        $p = $line.Split('|')
        Write-Host ("  " + $(if ($Apply) { 'wrote' } else { 'would write' }) + " " + $p[2] + "  (" + $p[3] + ", " + $p[4] + ", res=" + ($p[5] -replace 'resolution=','') + ", display=" + ($p[6] -replace 'display=','') + ")")
    } elseif ($line -like 'NOTE|*' -or $line -like 'SKIP|*' -or $line -like 'FAILED|*') {
        Write-Host ("  " + $line) -ForegroundColor Yellow
    }
}
Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
Write-Host ("=== " + $converted + " project(s) " + $(if ($Apply) { 'converted' } else { 'convertible (pass -Apply)' }) + " ===")
if (-not $Apply -and $converted -gt 0) { Write-Host 're-run with -Apply to write the files' -ForegroundColor Yellow }
exit 0
