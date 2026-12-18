# Test-CratePoolWrite.ps1 -- offline behavioural test for CratePoolAutoConfig.
#
# Runs the REAL com/pifu/compat/CratePoolAutoConfig.java against stubs of the host API
# (HabiSkinApi / SkinDefinition / SkinQuality / CrateService) and asserts the promises the
# mod makes: fill empty quality crates, enable only untouched ones, never clobber weights or
# switches an admin set, stay idempotent, honour the config switches, split weapon skins by
# weapon type across the coloured crates, never let anything of ours into the red (crimson)
# crate, keep the prismatic crate complete, keep hats on their rarity, and migrate a pool an
# older version wrote (everything parked in amethyst) without touching anybody else's entries.
#
# Pure ASCII on purpose: PowerShell 5.1 decodes BOM-less UTF-8 files as ANSI.
# Run: powershell -NoProfile -ExecutionPolicy Bypass -File tools\Test-CratePoolWrite.ps1

param(
    [string]$JavaHome = ''
)

$ErrorActionPreference = 'Stop'
$exe = if ([IO.Path]::DirectorySeparatorChar -eq '\') { '.exe' } else { '' }
$projectRoot = Split-Path -Parent $PSScriptRoot
$realSource = Join-Path $projectRoot 'src\main\java\com\pifu\compat\CratePoolAutoConfig.java'
$realConfig = Join-Path $projectRoot 'src\main\java\com\pifu\Config.java'
$realRegistrar = Join-Path $projectRoot 'src\main\java\com\pifu\compat\PifuSkinRegistrar.java'

if (-not (Test-Path $realSource)) { Write-Host "FAIL | missing $realSource" -ForegroundColor Red; exit 1 }

# ------------------------------------------------------------------ toolchain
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

# gson jar (CratePoolAutoConfig uses Gson for the JSON tree).
# Pick the NEWEST version: JsonParser.parseString needs gson >= 2.8.6, and the cache usually
# holds several old copies (2.8.1 sorts above 2.10.1 as a plain string, hence the [version] cast).
$gson = Get-ChildItem (Join-Path $HOME '.gradle\caches\modules-2\files-2.1\com.google.code.gson\gson') -Recurse -Filter 'gson-*.jar' -ErrorAction SilentlyContinue |
    Where-Object { $_.Name -notlike '*-sources.jar' -and $_.Name -notlike '*-javadoc.jar' } |
    ForEach-Object {
        $raw = $_.Name -replace '^gson-', '' -replace '\.jar$', ''
        $parsed = $null
        try { $parsed = [version]$raw } catch { $parsed = $null }
        if ($null -ne $parsed) { [pscustomobject]@{ File = $_; Version = $parsed } }
    } |
    Sort-Object Version -Descending | Select-Object -First 1
if ($null -eq $gson) { Write-Host 'FAIL | a gson jar (>= 2.8.6) is required in the Gradle cache' -ForegroundColor Red; exit 1 }
$gsonJar = $gson.File.FullName
Write-Host ("javac : " + $javac)
Write-Host ("gson  : " + $gsonJar)
Write-Host ""

# ------------------------------------------------------------------ cross-checks on the real sources
$configText = [System.IO.File]::ReadAllText($realConfig, [System.Text.Encoding]::UTF8)
foreach ($field in @('autoCratePool', 'redRosterEnabled', 'forceCrateWeights', 'cratePoolPrismaticAllQualities', 'crateWeightHat',
        'crateWeightWeapon', 'weaponCrateKnife', 'weaponCrateRevolver', 'weaponCrateBat', 'weaponCrateGrenade',
        'crateExtraRewards', 'crateExtraAppleWeight', 'crateExtraAppleAmount',
        'crateExtraCardKind', 'crateExtraCardWeight', 'crateExtraCardAmount')) {
    if ($configText -notmatch ("public static (boolean|int|String) " + $field)) {
        Write-Host ("FAIL | real Config.java has no field " + $field) -ForegroundColor Red
        exit 1
    }
}
# the per-type defaults the pack owner asked for
foreach ($pair in @(@('weaponCrateKnife', 'amethyst'), @('weaponCrateRevolver', 'gilded'),
        @('weaponCrateBat', 'woodland'), @('weaponCrateGrenade', 'cobalt'))) {
    if ($configText -notmatch ($pair[0] + '\s*=\s*"' + $pair[1] + '"')) {
        Write-Host ("FAIL | real Config.java: " + $pair[0] + " default is not " + $pair[1]) -ForegroundColor Red
        exit 1
    }
}
$registrarText = [System.IO.File]::ReadAllText($realRegistrar, [System.Text.Encoding]::UTF8)
if ($registrarText -notmatch 'MOD_ID\s*=\s*"pifu"') { Write-Host 'FAIL | PifuSkinRegistrar.MOD_ID is not "pifu"' -ForegroundColor Red; exit 1 }
if ($registrarText -notmatch 'WEAPON_TYPES\s*=\s*List\.of\("knife",\s*"revolver",\s*"bat",\s*"grenade"\)') {
    Write-Host 'FAIL | PifuSkinRegistrar.WEAPON_TYPES is not knife/revolver/bat/grenade (stub would drift)' -ForegroundColor Red
    exit 1
}

# ------------------------------------------------------------------ stub tree
$work = Join-Path ([IO.Path]::GetTempPath()) ('pifu-crate-test-' + [guid]::NewGuid().ToString('N').Substring(0, 8))
$src = Join-Path $work 'src'
function New-Stub {
    param([string]$Relative, [string]$Body)
    $path = Join-Path $src $Relative
    New-Item -ItemType Directory -Path (Split-Path $path -Parent) -Force | Out-Null
    [System.IO.File]::WriteAllText($path, $Body, (New-Object System.Text.UTF8Encoding($false)))
}
New-Item -ItemType Directory -Path $src -Force | Out-Null

New-Stub 'com\habitrain\lottery\api\skin\SkinQuality.java' @'
package com.habitrain.lottery.api.skin;
public enum SkinQuality {
    WHITE("white"), BLUE("blue"), PURPLE("purple"), GOLD("gold"), RED("red");
    private final String id;
    SkinQuality(String id) { this.id = id; }
    public String id() { return id; }
    public static SkinQuality fromId(String id) {
        for (SkinQuality q : values()) if (q.id.equals(id)) return q;
        return WHITE;
    }
}
'@

New-Stub 'com\habitrain\lottery\api\skin\SkinDefinition.java' @'
package com.habitrain.lottery.api.skin;
public final class SkinDefinition {
    private final String type, id;
    private final SkinQuality quality;
    public SkinDefinition(String type, String id, SkinQuality quality) {
        this.type = type; this.id = id; this.quality = quality;
    }
    public String type() { return type; }
    public String id() { return id; }
    public SkinQuality quality() { return quality; }
}
'@

New-Stub 'com\habitrain\lottery\api\skin\HabiSkinApi.java' @'
package com.habitrain.lottery.api.skin;
import java.util.*;
public final class HabiSkinApi {
    public static final String ENTRYPOINT = "habitrain_lottery_skins";
    private static final List<SkinDefinition> REGS = new ArrayList<>();
    private static final Map<String, String> PROVIDERS = new LinkedHashMap<>();
    private HabiSkinApi() {}
    public static void reset() { REGS.clear(); PROVIDERS.clear(); }
    public static void add(SkinDefinition skin, String provider) {
        REGS.add(skin);
        PROVIDERS.put(skin.type() + "/" + skin.id(), provider);
    }
    public static List<SkinDefinition> registrations() { return List.copyOf(REGS); }
    public static Optional<String> providerOf(String type, String id) {
        return Optional.ofNullable(PROVIDERS.get(type + "/" + id));
    }
}
'@

New-Stub 'com\habitrain\lottery\api\bridge\CrateConfigurationApi.java' @'
package com.habitrain.lottery.api.bridge;
import com.habitrain.lottery.crate.CrateService;
public final class CrateConfigurationApi {
    public static Service service() { return new Service(); }
    public static final class Service {
        public String configJson() { return CrateService.configJson(); }
        public boolean applyConfigJson(String value) { return CrateService.applyConfigJson(value); }
        public String configError() { return CrateService.configError(); }
    }
}
'@

New-Stub 'com\habitrain\lottery\crate\CrateService.java' @'
package com.habitrain.lottery.crate;
public final class CrateService {
    public static String stateJson = "{}";
    public static String lastSubmitted = null;
    public static int applyCalls = 0;
    public static boolean applyResult = true;
    public static String error = "crates.config_failed";
    private CrateService() {}
    public static void reset() { lastSubmitted = null; applyCalls = 0; applyResult = true; error = "crates.config_failed"; }
    public static synchronized String configJson() { return stateJson; }
    public static synchronized boolean applyConfigJson(String json) {
        applyCalls++;
        lastSubmitted = json;
        return applyResult;
    }
    public static synchronized String configError() { return error; }
}
'@

New-Stub 'com\habitrain\lottery\api\player\HabiCardKind.java' @'
package com.habitrain.lottery.api.player;
import java.util.List;
public enum HabiCardKind {
    CIVILIAN("civilian", true),
    NEUTRAL("neutral", true),
    NEUTRAL_FOR_KILLER("neutral_for_killer", true),
    KILLER("killer", true),
    SELF_SELECT("self_select", false),
    LIMIT_BREAK("limit_break", false);
    private final String id;
    private final boolean factionCard;
    HabiCardKind(String id, boolean factionCard) { this.id = id; this.factionCard = factionCard; }
    public String id() { return id; }
    public boolean isFactionCard() { return factionCard; }
    public static List<HabiCardKind> ordered() { return List.of(values()); }
    public static HabiCardKind parse(String raw) {
        if (raw == null) return null;
        String value = raw.trim().toLowerCase(java.util.Locale.ROOT);
        for (HabiCardKind kind : values()) if (kind.id.equals(value) || kind.name().toLowerCase(java.util.Locale.ROOT).equals(value)) return kind;
        return null;
    }
}
'@

New-Stub 'com\pifu\Config.java' @'
package com.pifu;
public class Config {
    public static boolean autoCratePool = true;
    public static boolean redRosterEnabled = true;
    public static boolean forceCrateWeights = false;
    public static boolean cratePoolPrismaticAllQualities = true;
    public static int crateWeightHat = 100;
    public static int crateWeightWeapon = 100;
    public static String weaponCrateKnife = "amethyst";
    public static String weaponCrateRevolver = "gilded";
    public static String weaponCrateBat = "woodland";
    public static String weaponCrateGrenade = "cobalt";
    public static boolean crateExtraRewards = true;
    public static int crateExtraAppleWeight = 30;
    public static int crateExtraAppleAmount = 80;
    public static String crateExtraCardKind = "civilian";
    public static int crateExtraCardWeight = 30;
    public static int crateExtraCardAmount = 1;
    public static void defaults() {
        autoCratePool = true;
        redRosterEnabled = true;
        forceCrateWeights = false;
        cratePoolPrismaticAllQualities = true;
        crateWeightHat = 100;
        crateWeightWeapon = 100;
        weaponCrateKnife = "amethyst";
        weaponCrateRevolver = "gilded";
        weaponCrateBat = "woodland";
        weaponCrateGrenade = "cobalt";
        crateExtraRewards = true;
        crateExtraAppleWeight = 30;
        crateExtraAppleAmount = 80;
        crateExtraCardKind = "civilian";
        crateExtraCardWeight = 30;
        crateExtraCardAmount = 1;
    }
}
'@

New-Stub 'com\pifu\compat\PifuSkinRegistrar.java' @'
package com.pifu.compat;
import java.util.List;
public final class PifuSkinRegistrar {
    public static final String MOD_ID = "pifu";
    public static final List<String> WEAPON_TYPES = List.of("knife", "revolver", "bat", "grenade");
    private PifuSkinRegistrar() {}
}
'@

New-Stub 'org\slf4j\Logger.java' @'
package org.slf4j;
public interface Logger {
    void info(String format, Object... args);
    void warn(String format, Object... args);
    void error(String format, Object... args);
}
'@

New-Stub 'org\slf4j\LoggerFactory.java' @'
package org.slf4j;
public final class LoggerFactory {
    private static final class Out implements Logger {
        private final String name;
        Out(String name) { this.name = name; }
        private void print(String level, String format, Object... args) {
            String message = format;
            if (args != null && args.length > 0) {
                try { message = String.format(format.replace("{}", "%s"), args); } catch (RuntimeException ignored) { }
            }
            // keep the harness output ASCII-only (the console codepage would mangle CJK)
            message = message.replaceAll("[^\\x20-\\x7E]", "?");
            System.out.println("    [" + level + "] " + message);
        }
        public void info(String format, Object... args) { print("info", format, args); }
        public void warn(String format, Object... args) { print("warn", format, args); }
        public void error(String format, Object... args) { print("error", format, args); }
    }
    private LoggerFactory() {}
    public static Logger getLogger(String name) { return new Out(name); }
    public static Logger getLogger(Class<?> type) { return new Out(type.getName()); }
}
'@

New-Stub 'com\pifu\Hats.java' @'
package com.pifu;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
public class Hats {
    public static final String MODID = "pifu";
    public static final Logger LOGGER = LoggerFactory.getLogger("pifu");
}
'@

New-Stub 'net\minecraft\server\MinecraftServer.java' @'
package net.minecraft.server;
public class MinecraftServer {
}
'@

New-Stub 'net\fabricmc\fabric\api\event\lifecycle\v1\ServerTickEvents.java' @'
package net.fabricmc.fabric.api.event.lifecycle.v1;
import net.minecraft.server.MinecraftServer;
public final class ServerTickEvents {
    public interface EndTick { void onEndTick(MinecraftServer server); }
    public static final class Event {
        private final java.util.List<EndTick> listeners = new java.util.ArrayList<>();
        public void register(EndTick listener) { listeners.add(listener); }
        public void fire(MinecraftServer server) { for (EndTick l : listeners) l.onEndTick(server); }
    }
    public static final Event END_SERVER_TICK = new Event();
    private ServerTickEvents() {}
}
'@

# the real class under test
Copy-Item $realSource (Join-Path $src 'com\pifu\compat\CratePoolAutoConfig.java') -Force
# the red-roster rules are pure logic (no FabricLoader / no logger), so the real file is compiled too
Copy-Item (Join-Path $projectRoot 'src\main\java\com\pifu\compat\RedRosterRules.java') `
    (Join-Path $src 'com\pifu\compat\RedRosterRules.java') -Force
# same for the placement scale limits (pure arithmetic, no Minecraft types)
New-Item -ItemType Directory -Path (Join-Path $src 'com\pifu\placement') -Force | Out-Null
Copy-Item (Join-Path $projectRoot 'src\main\java\com\pifu\placement\PlacementLimits.java') `
    (Join-Path $src 'com\pifu\placement\PlacementLimits.java') -Force

# RedSkinRoster itself needs FabricLoader + the config dir, so only its contract is stubbed here;
# it mirrors the real refresh()/qualityOnly() (rules + persistence separated in the real class).
New-Stub 'com\pifu\compat\RedSkinRoster.java' @'
package com.pifu.compat;
import java.util.*;
public final class RedSkinRoster {
    public static final Set<String> ROSTER = new LinkedHashSet<>();
    public static final Set<String> OPTED_OUT = new LinkedHashSet<>();
    private RedSkinRoster() {}
    public static Set<String> refresh(Collection<String> redNow) {
        List<String> added = RedRosterRules.newRedKeys(redNow, ROSTER, OPTED_OUT);
        ROSTER.addAll(added);
        return RedRosterRules.blocked(redNow, ROSTER, OPTED_OUT);
    }
    public static Set<String> qualityOnly(Collection<String> redNow) {
        return redNow == null ? new TreeSet<>() : new TreeSet<>(redNow);
    }
}
'@

# ------------------------------------------------------------------ harness
New-Stub 'Harness.java' @'
import com.google.gson.*;
import com.habitrain.lottery.api.skin.*;
import com.habitrain.lottery.crate.CrateService;
import com.pifu.compat.RedSkinRoster;
import com.pifu.placement.PlacementLimits;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;

import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.util.*;

public final class Harness {
    private static int pass = 0;
    private static int fail = 0;
    private static final Gson GSON = new Gson();
    private static final List<String> QUALITY_CRATES =
            List.of("woodland", "cobalt", "amethyst", "gilded", "crimson");
    /** The four weapon skins this fake catalogue registers (one per weapon type). */
    private static final List<String> OUR_WEAPON_KEYS =
            List.of("knife/k1", "revolver/r2", "bat/b2", "grenade/g2");

    private static void check(String name, boolean ok) {
        check(name, ok, "");
    }

    private static void check(String name, boolean ok, String detail) {
        if (ok) { pass++; System.out.println("PASS | " + name); }
        else { fail++; System.out.println("FAIL | " + name + (detail.isEmpty() ? "" : "  -- " + detail)); }
    }

    /** The six built-in crates exactly as the host writes them on a fresh world. */
    private static JsonObject freshState() {
        JsonObject root = new JsonObject();
        root.addProperty("schemaVersion", 5);
        root.addProperty("revision", 3);
        root.addProperty("weekKey", "");
        root.addProperty("monthKey", "");
        JsonObject crates = new JsonObject();
        String[][] template = {
                {"woodland", "white", "minecraft:oak_planks", "minecraft:tripwire_hook", "woodland"},
                {"cobalt", "blue", "minecraft:lapis_block", "minecraft:iron_nugget", "cobalt"},
                {"amethyst", "purple", "minecraft:amethyst_block", "minecraft:amethyst_shard", "amethyst"},
                {"gilded", "gold", "minecraft:gold_block", "minecraft:gold_nugget", "gilded"},
                {"crimson", "red", "minecraft:redstone_block", "minecraft:redstone", "crimson"},
                {"prismatic", "white", "minecraft:prismarine", "minecraft:echo_shard", "prismatic"}
        };
        for (String[] row : template) {
            JsonObject crate = new JsonObject();
            crate.addProperty("enabled", false);
            crate.addProperty("duplicateProtection", false);
            crate.addProperty("customPool", true);
            crate.add("skinWeights", new JsonObject());
            crate.addProperty("archived", false);
            crate.addProperty("name", "screen.habitrain_lottery.crate." + row[0]);
            crate.addProperty("description", "screen.habitrain_lottery.crate." + row[0] + ".hint");
            crate.addProperty("tier", row[1]);
            crate.addProperty("icon", row[2]);
            crate.addProperty("keyName", "screen.habitrain_lottery.crate.key." + row[0]);
            crate.addProperty("keyIcon", row[3]);
            crate.addProperty("color", -6674625);
            crate.addProperty("appearancePreset", row[4]);
            crate.addProperty("badge", "star");
            crate.addProperty("skinDrawCount", 1);
            crate.addProperty("rollCount", 1);
            crate.addProperty("minimumSkinCount", 0);
            crate.addProperty("allowSameSkinInOneOpen", false);
            crate.addProperty("rewardMode", "unified_pool");
            crate.add("extraRewards", new JsonArray());
            JsonObject limits = new JsonObject();
            for (String q : new String[]{"white", "blue", "purple", "gold", "red"}) {
                JsonObject limit = new JsonObject();
                limit.addProperty("period", "weekly");
                limit.addProperty("limit", -1);
                limits.add(q, limit);
            }
            crate.add("outputLimits", limits);
            crates.add(row[0], crate);
        }
        root.add("crates", crates);
        root.add("outputWeeklyUsed", new JsonObject());
        root.add("outputMonthlyUsed", new JsonObject());
        root.add("skinProduced", new JsonObject());
        root.add("pendingOpens", new JsonObject());
        return root;
    }

    /** Five hats (one per rarity we ship), one weapon skin per weapon type, one foreign skin. */
    private static void catalog() {
        HabiSkinApi.reset();
        HabiSkinApi.add(new SkinDefinition("hat", "w1", SkinQuality.WHITE), "pifu");
        HabiSkinApi.add(new SkinDefinition("hat", "w2", SkinQuality.WHITE), "pifu");
        HabiSkinApi.add(new SkinDefinition("hat", "b1", SkinQuality.BLUE), "pifu");
        HabiSkinApi.add(new SkinDefinition("hat", "p1", SkinQuality.PURPLE), "pifu");
        HabiSkinApi.add(new SkinDefinition("hat", "g1", SkinQuality.GOLD), "pifu");
        // red quality (MYTHIC) + owner-named "manual only": no pool may take it (CratePoolAutoConfig.MANUAL_ONLY)
        HabiSkinApi.add(new SkinDefinition("hat", "ring_of_the_end", SkinQuality.RED), "pifu");
        HabiSkinApi.add(new SkinDefinition("knife", "k1", SkinQuality.PURPLE), "pifu");
        HabiSkinApi.add(new SkinDefinition("revolver", "r2", SkinQuality.PURPLE), "pifu");
        HabiSkinApi.add(new SkinDefinition("bat", "b2", SkinQuality.PURPLE), "pifu");
        HabiSkinApi.add(new SkinDefinition("grenade", "g2", SkinQuality.PURPLE), "pifu");
        HabiSkinApi.add(new SkinDefinition("revolver", "r1", SkinQuality.RED), "other_mod");
    }

    /** Where each weapon type is expected to land with the shipped defaults. */
    private static Map<String, String> expectedPlacement() {
        Map<String, String> expected = new TreeMap<>();
        expected.put("woodland", "bat/b2");
        expected.put("cobalt", "grenade/g2");
        expected.put("amethyst", "knife/k1");
        expected.put("gilded", "revolver/r2");
        expected.put("crimson", "");
        return expected;
    }

    /** crate id -> comma-joined list of OUR weapon entries it holds (sorted, deterministic). */
    private static Map<String, String> weaponPlacement(JsonObject state) {
        Map<String, String> placement = new TreeMap<>();
        for (String crateId : QUALITY_CRATES) {
            List<String> keys = new ArrayList<>();
            for (String key : OUR_WEAPON_KEYS) {
                if (weights(state, crateId).has(key)) { keys.add(key); }
            }
            placement.put(crateId, String.join(",", keys));
        }
        return placement;
    }

    private static JsonObject submitted() {
        return JsonParser.parseString(CrateService.lastSubmitted).getAsJsonObject();
    }

    private static JsonObject crate(JsonObject state, String id) {
        return state.getAsJsonObject("crates").getAsJsonObject(id);
    }

    private static JsonObject weights(JsonObject state, String crateId) {
        return crate(state, crateId).getAsJsonObject("skinWeights");
    }

    private static int weight(JsonObject state, String crateId, String key) {
        JsonElement e = weights(state, crateId).get(key);
        return e == null ? -1 : e.getAsInt();
    }

    private static boolean has(JsonObject state, String crateId, String key) {
        return weights(state, crateId).has(key);
    }

    private static boolean empty(JsonObject state, String crateId) {
        return weights(state, crateId).entrySet().isEmpty();
    }

    private static List<String> keysStartingWith(JsonObject state, String crateId, String prefix) {
        List<String> keys = new ArrayList<>();
        for (Map.Entry<String, JsonElement> entry : weights(state, crateId).entrySet()) {
            if (entry.getKey().startsWith(prefix)) { keys.add(entry.getKey()); }
        }
        Collections.sort(keys);
        return keys;
    }

    private static boolean enabled(JsonObject state, String id) {
        return crate(state, id).get("enabled").getAsBoolean();
    }

    private static JsonArray extras(JsonObject state, String id) {
        JsonElement e = crate(state, id).get("extraRewards");
        return e != null && e.isJsonArray() ? e.getAsJsonArray() : new JsonArray();
    }

    private static JsonObject extraOf(JsonObject state, String crateId, String type) {
        for (JsonElement e : extras(state, crateId)) {
            JsonObject o = e.getAsJsonObject();
            JsonElement t = o.get("type");
            if (t != null && type.equals(t.getAsString())) return o;
        }
        return null;
    }

    private static void run() throws Exception {
        Method apply = Class.forName("com.pifu.compat.CratePoolAutoConfig").getDeclaredMethod("apply");
        apply.setAccessible(true);
        apply.invoke(null);
    }

    /** Runs the merge with System.out captured, so the harness can count the warnings it logged. */
    private static String captureRun() throws Exception {
        PrintStream original = System.out;
        ByteArrayOutputStream buffer = new ByteArrayOutputStream();
        try {
            System.setOut(new PrintStream(buffer, true, "UTF-8"));
            run();
        } finally {
            System.setOut(original);
        }
        return buffer.toString("UTF-8");
    }

    private static int countWarnings(String log) {
        int count = 0;
        for (String line : log.split("\n")) {
            if (line.contains("[warn]")) { count++; }
        }
        return count;
    }

    /** A complete "the old version already ran" pool: hats by rarity, every weapon in amethyst. */
    private static JsonObject legacyState() {
        JsonObject legacy = freshState();
        weights(legacy, "woodland").addProperty("hat/w1", 100);
        weights(legacy, "woodland").addProperty("hat/w2", 100);
        weights(legacy, "cobalt").addProperty("hat/b1", 100);
        weights(legacy, "amethyst").addProperty("hat/p1", 100);
        weights(legacy, "amethyst").addProperty("knife/k1", 42);        // already in its crate: must not change
        weights(legacy, "amethyst").addProperty("revolver/r2", 100);    // wrong crate: must move
        weights(legacy, "amethyst").addProperty("bat/b2", 100);         // wrong crate: must move
        weights(legacy, "amethyst").addProperty("grenade/g2", 100);     // wrong crate: must move
        weights(legacy, "amethyst").addProperty("knife/emerald_claw", 55); // host's own entry: must stay
        weights(legacy, "gilded").addProperty("hat/g1", 100);
        weights(legacy, "crimson").addProperty("revolver/r2", 100);     // hand-edited into the red crate
        for (String key : new String[]{"hat/w1", "hat/w2", "hat/b1", "hat/p1", "hat/g1",
                "knife/k1", "revolver/r2", "bat/b2", "grenade/g2"}) {
            weights(legacy, "prismatic").addProperty(key, key.equals("knife/k1") ? 7 : 100);
        }
        return legacy;
    }

    public static void main(String[] args) throws Exception {
        Class<?> cfg = Class.forName("com.pifu.Config");
        Method defaults = cfg.getDeclaredMethod("defaults");

        // ---------------------------------------------------------- 1. fresh world
        defaults.invoke(null);
        catalog();
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        check("fresh world: config submitted once", CrateService.applyCalls == 1, "calls=" + CrateService.applyCalls);
        JsonObject s = submitted();

        check("hats unchanged: white hats -> woodland",
                keysStartingWith(s, "woodland", "hat/").equals(List.of("hat/w1", "hat/w2"))
                        && weight(s, "woodland", "hat/w1") == 100);
        check("hats unchanged: blue hat -> cobalt", keysStartingWith(s, "cobalt", "hat/").equals(List.of("hat/b1")));
        check("hats unchanged: purple hat -> amethyst", keysStartingWith(s, "amethyst", "hat/").equals(List.of("hat/p1")));
        check("hats unchanged: gold hat -> gilded", keysStartingWith(s, "gilded", "hat/").equals(List.of("hat/g1")));
        check("hats by rarity only: red crate stays hat-free", keysStartingWith(s, "crimson", "hat/").isEmpty());
        check("manual-only (red) hat is in no crate at all",
                weight(s, "woodland", "hat/ring_of_the_end") == -1
                        && weight(s, "cobalt", "hat/ring_of_the_end") == -1
                        && weight(s, "amethyst", "hat/ring_of_the_end") == -1
                        && weight(s, "gilded", "hat/ring_of_the_end") == -1
                        && weight(s, "crimson", "hat/ring_of_the_end") == -1
                        && weight(s, "prismatic", "hat/ring_of_the_end") == -1,
                "woodland=" + weight(s, "woodland", "hat/ring_of_the_end")
                        + " prismatic=" + weight(s, "prismatic", "hat/ring_of_the_end"));

        check("weapon skins split by type (knife->amethyst, revolver->gilded, bat->woodland, grenade->cobalt)",
                weaponPlacement(s).equals(expectedPlacement()), weaponPlacement(s).toString());
        check("crimson receives nothing at all", empty(s, "crimson") && !enabled(s, "crimson"));
        check("prismatic gets every pifu skin except the manual-only one", weights(s, "prismatic").size() == 9
                && weight(s, "prismatic", "hat/w1") == 100 && weight(s, "prismatic", "knife/k1") == 100
                && weight(s, "prismatic", "revolver/r2") == 100 && weight(s, "prismatic", "bat/b2") == 100
                && weight(s, "prismatic", "grenade/g2") == 100);
        check("prismatic excludes other mods' skins", weight(s, "prismatic", "revolver/r1") == -1);
        check("the five filled crates + prismatic were enabled", enabled(s, "woodland") && enabled(s, "cobalt")
                && enabled(s, "amethyst") && enabled(s, "gilded") && enabled(s, "prismatic"));
        check("schemaVersion + revision preserved", s.get("schemaVersion").getAsInt() == 5
                && s.get("revision").getAsInt() == 3);
        check("host-forced fields present", crate(s, "woodland").get("customPool").getAsBoolean()
                && "unified_pool".equals(crate(s, "woodland").get("rewardMode").getAsString())
                && crate(s, "woodland").get("minimumSkinCount").getAsInt() == 0);
        check("admin rule fields untouched", "weekly".equals(crate(s, "woodland").getAsJsonObject("outputLimits")
                .getAsJsonObject("white").get("period").getAsString())
                && crate(s, "woodland").get("rollCount").getAsInt() == 1
                && !crate(s, "woodland").get("duplicateProtection").getAsBoolean());

        // ---------------------------------------------------------- 1b. green apples + cards
        JsonObject apples = extraOf(s, "woodland", "green_apples");
        JsonObject card = extraOf(s, "woodland", "card");
        check("extras: green apples amount 80 / weight 30 / maxPerOpen 1", apples != null
                && apples.get("amount").getAsInt() == 80 && apples.get("weight").getAsInt() == 30
                && apples.get("maxPerOpen").getAsInt() == 1 && apples.get("chance").getAsDouble() == 0.0);
        check("extras: civilian card amount 1 / weight 30", card != null
                && "civilian".equals(card.get("cardKind").getAsString())
                && card.get("amount").getAsInt() == 1 && card.get("weight").getAsInt() == 30);
        check("extras: every filled crate got both", extras(s, "cobalt").size() == 2
                && extras(s, "amethyst").size() == 2 && extras(s, "gilded").size() == 2
                && extras(s, "prismatic").size() == 2);
        check("extras: the crate we did not fill stays bare", extras(s, "crimson").size() == 0);

        // ---------------------------------------------------------- 2. idempotent
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(s);
        run();
        check("second run is a no-op (nothing submitted)", CrateService.applyCalls == 0, "calls=" + CrateService.applyCalls);

        // ---------------------------------------------------------- 3. keep the admin's weights
        defaults.invoke(null);
        catalog();
        CrateService.reset();
        JsonObject state3 = freshState();
        weights(state3, "amethyst").addProperty("hat/p1", 7);
        weights(state3, "woodland").addProperty("hat/w1", 250);
        CrateService.stateJson = GSON.toJson(state3);
        run();
        JsonObject s3 = submitted();
        check("admin weight 7 on hat/p1 kept", weight(s3, "amethyst", "hat/p1") == 7, "got=" + weight(s3, "amethyst", "hat/p1"));
        check("admin weight 250 on hat/w1 kept", weight(s3, "woodland", "hat/w1") == 250);
        check("missing entries still added (knife, second white hat, revolver)",
                weight(s3, "amethyst", "knife/k1") == 100 && weight(s3, "woodland", "hat/w2") == 100
                        && weight(s3, "gilded", "revolver/r2") == 100);
        check("woodland not re-enabled (it already had weights)", !enabled(s3, "woodland"));
        check("admin-configured crates get no green apples/cards", extras(s3, "woodland").size() == 0
                && extras(s3, "amethyst").size() == 0);

        // ------------------------------------------- 3b. add-only guarantee (owner rule, 2026-10-08)
        // First time a skin enters a crate it gets crateWeightHat/crateWeightWeapon (default 100).
        // After that, nothing the mod does on a later update may change it: not the weight, not the crate.
        defaults.invoke(null);
        catalog();
        CrateService.reset();
        JsonObject state3b = freshState();
        // the admin moved hat/p1 out of its default crate (amethyst) into gilded and set it to 42
        weights(state3b, "amethyst").remove("hat/p1");
        weights(state3b, "gilded").addProperty("hat/p1", 42);
        CrateService.stateJson = GSON.toJson(state3b);
        run();
        JsonObject s3b = submitted();
        check("admin-moved skin keeps its crate and weight", weight(s3b, "gilded", "hat/p1") == 42,
                "got=" + weight(s3b, "gilded", "hat/p1"));
        check("admin-moved skin is not duplicated into its default crate",
                !weights(s3b, "amethyst").has("hat/p1"));
        check("untouched new skins still enter at the default 100",
                weights(s3b, "woodland").has("hat/w2") && weight(s3b, "woodland", "hat/w2") == 100);

        // ---------------------------------------------------------- 4. force weights
        defaults.invoke(null);
        catalog();
        cfg.getField("forceCrateWeights").setBoolean(null, true);
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(state3);
        run();
        JsonObject s4 = submitted();
        check("forceCrateWeights rewrites hat/p1 7 -> 100", weight(s4, "amethyst", "hat/p1") == 100);

        // ---------------------------------------------------------- 5. weight 0 = group not distributed
        defaults.invoke(null);
        catalog();
        cfg.getField("crateWeightHat").setInt(null, 0);
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        JsonObject s5 = submitted();
        check("weight 0: no hat entries added anywhere",
                keysStartingWith(s5, "woodland", "hat/").isEmpty() && keysStartingWith(s5, "cobalt", "hat/").isEmpty()
                        && keysStartingWith(s5, "amethyst", "hat/").isEmpty()
                        && keysStartingWith(s5, "gilded", "hat/").isEmpty()
                        && keysStartingWith(s5, "prismatic", "hat/").isEmpty());
        check("weight 0: weapon placement untouched by the hat switch",
                weaponPlacement(s5).equals(expectedPlacement()), weaponPlacement(s5).toString());
        check("weight 0: weapon crates enabled, crimson still not",
                enabled(s5, "woodland") && enabled(s5, "cobalt") && enabled(s5, "amethyst")
                        && enabled(s5, "gilded") && enabled(s5, "prismatic") && !enabled(s5, "crimson"));
        check("weight 0: extras only on crates we actually filled", extras(s5, "amethyst").size() == 2
                && extras(s5, "prismatic").size() == 2 && extras(s5, "crimson").size() == 0);

        // ---------------------------------------------------------- 6. prismatic can be switched off
        defaults.invoke(null);
        catalog();
        cfg.getField("cratePoolPrismaticAllQualities").setBoolean(null, false);
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        JsonObject s6 = submitted();
        check("prismatic off: prismatic left empty", empty(s6, "prismatic"),
                "size=" + weights(s6, "prismatic").size());
        check("prismatic off: prismatic stays disabled", !enabled(s6, "prismatic"));
        check("prismatic off: no extras on prismatic either", extras(s6, "prismatic").size() == 0);
        check("prismatic off: quality crates still filled by type",
                weaponPlacement(s6).equals(expectedPlacement())
                        && keysStartingWith(s6, "woodland", "hat/").size() == 2);

        // ---------------------------------------------------------- 6b. extras switch + invalid card kind
        defaults.invoke(null);
        catalog();
        cfg.getField("crateExtraRewards").setBoolean(null, false);
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        JsonObject s6b = submitted();
        check("crateExtraRewards=false: skins still added, no apples/cards",
                weight(s6b, "woodland", "hat/w1") == 100 && weight(s6b, "woodland", "bat/b2") == 100
                        && extras(s6b, "woodland").size() == 0);

        defaults.invoke(null);
        catalog();
        cfg.getField("crateExtraCardKind").set(null, "bogus");
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        JsonObject fallbackCard = extraOf(submitted(), "woodland", "card");
        check("invalid card kind falls back to civilian", fallbackCard != null
                && "civilian".equals(fallbackCard.get("cardKind").getAsString()));

        // ---------------------------------------------------------- 7. off switch
        defaults.invoke(null);
        catalog();
        cfg.getField("autoCratePool").setBoolean(null, false);
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        check("autoCratePool=false: nothing submitted", CrateService.applyCalls == 0);

        // ---------------------------------------------------------- 8. host not ready
        defaults.invoke(null);
        catalog();
        CrateService.reset();
        CrateService.stateJson = "{\"schemaVersion\":5,\"revision\":0}";
        run();
        check("host not ready: nothing submitted, no exception", CrateService.applyCalls == 0);

        // ---------------------------------------------------------- 9. host rejects the write
        defaults.invoke(null);
        catalog();
        CrateService.reset();
        CrateService.applyResult = false;
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        check("host rejection is handled (no exception, logged)", CrateService.applyCalls == 1);

        // ---------------------------------------------------------- 10. tick entry point
        defaults.invoke(null);
        catalog();
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        Class.forName("com.pifu.compat.CratePoolAutoConfig").getDeclaredMethod("register").invoke(null);
        ServerTickEvents.END_SERVER_TICK.fire(new MinecraftServer());
        ServerTickEvents.END_SERVER_TICK.fire(new MinecraftServer());
        check("tick entry point runs the merge exactly once", CrateService.applyCalls == 1, "calls=" + CrateService.applyCalls);

        // ---------------------------------------------------------- 11. crimson mapping is refused
        defaults.invoke(null);
        catalog();
        cfg.getField("weaponCrateKnife").set(null, "crimson");
        cfg.getField("weaponCrateRevolver").set(null, "crimson");
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        String crimsonLog = captureRun();
        JsonObject s11 = submitted();
        check("crimson mapping: knife falls back to its default crate (amethyst)",
                weight(s11, "amethyst", "knife/k1") == 100 && !has(s11, "gilded", "knife/k1"));
        check("crimson mapping: revolver falls back to its default crate (gilded)",
                weight(s11, "gilded", "revolver/r2") == 100);
        check("crimson mapping: the other two types are unaffected",
                weaponPlacement(s11).equals(expectedPlacement()), weaponPlacement(s11).toString());
        check("crimson mapping: crimson still receives nothing at all",
                empty(s11, "crimson") && !enabled(s11, "crimson"));
        check("crimson mapping: warned exactly once", countWarnings(crimsonLog) == 1,
                "warnings=" + countWarnings(crimsonLog));

        // ---------------------------------------------------------- 12. migration of an already-written pool
        defaults.invoke(null);
        catalog();
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(legacyState());
        run();
        check("migration: wrote the migrated pool", CrateService.applyCalls == 1, "calls=" + CrateService.applyCalls);
        JsonObject m = submitted();
        check("migration: every weapon type ends up in its mapped crate",
                weaponPlacement(m).equals(expectedPlacement()), weaponPlacement(m).toString());
        check("migration: knife already in amethyst keeps the admin weight 42",
                weight(m, "amethyst", "knife/k1") == 42, "got=" + weight(m, "amethyst", "knife/k1"));
        check("migration: host's own knife/emerald_claw untouched (weight 55)",
                weight(m, "amethyst", "knife/emerald_claw") == 55);
        check("migration: our stale entries left amethyst",
                !has(m, "amethyst", "revolver/r2") && !has(m, "amethyst", "bat/b2") && !has(m, "amethyst", "grenade/g2"));
        check("migration: the red crate was emptied of ours",
                empty(m, "crimson") && weight(m, "crimson", "revolver/r2") == -1);
        check("migration: moved entries carry today's weight (100)", weight(m, "gilded", "revolver/r2") == 100
                && weight(m, "woodland", "bat/b2") == 100 && weight(m, "cobalt", "grenade/g2") == 100);
        check("migration: hats untouched by the move", has(m, "woodland", "hat/w1") && has(m, "woodland", "hat/w2")
                && has(m, "cobalt", "hat/b1") && has(m, "amethyst", "hat/p1") && has(m, "gilded", "hat/g1"));
        check("migration: prismatic untouched (same keys, same weights)",
                weights(m, "prismatic").size() == 9 && weight(m, "prismatic", "knife/k1") == 7
                        && weight(m, "prismatic", "revolver/r2") == 100 && weight(m, "prismatic", "bat/b2") == 100);
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(m);
        run();
        check("migration: a second run reports no changes and writes nothing",
                CrateService.applyCalls == 0, "calls=" + CrateService.applyCalls);

        // ---------------------------------------------------------- 13. the per-type crate is configurable
        defaults.invoke(null);
        catalog();
        cfg.getField("weaponCrateKnife").set(null, "gilded");
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        JsonObject s13 = submitted();
        check("weaponCrateKnife=gilded: knife follows the config",
                weight(s13, "gilded", "knife/k1") == 100 && !has(s13, "amethyst", "knife/k1"));
        check("weaponCrateKnife=gilded: the other types keep their defaults",
                "bat/b2".equals(weaponPlacement(s13).get("woodland"))
                        && "grenade/g2".equals(weaponPlacement(s13).get("cobalt"))
                        && "knife/k1,revolver/r2".equals(weaponPlacement(s13).get("gilded"))
                        && "".equals(weaponPlacement(s13).get("crimson")), weaponPlacement(s13).toString());

        // ---------------------------------------------------------- 14. unknown target crate: no data loss
        defaults.invoke(null);
        catalog();
        cfg.getField("weaponCrateKnife").set(null, "vip_crate");
        CrateService.reset();
        JsonObject unknown = freshState();
        weights(unknown, "amethyst").addProperty("knife/k1", 100); // the knife is where it already lives
        CrateService.stateJson = GSON.toJson(unknown);
        run();
        JsonObject s14 = submitted();
        check("unknown target crate: the knife is neither deleted nor duplicated",
                weight(s14, "amethyst", "knife/k1") == 100 && !s14.getAsJsonObject("crates").has("vip_crate"));
        check("unknown target crate: the rest of the split still happens",
                weaponPlacement(s14).equals(expectedPlacement()), weaponPlacement(s14).toString());

        // ---------------------------------------------------------- 15. red roster (owner rule, 2026-11-16)
        // Red skins are collected into a roster at boot; every roster key is kept out of every pool.
        // Deleting a key by hand opts it out (it pools like any other skin again, and is never re-added).
        defaults.invoke(null);
        RedSkinRoster.ROSTER.clear();
        RedSkinRoster.OPTED_OUT.clear();
        catalog();
        HabiSkinApi.add(new SkinDefinition("knife", "mcs_red1", SkinQuality.RED), "pifu");
        HabiSkinApi.add(new SkinDefinition("back", "ring_of_the_end", SkinQuality.RED), "pifu");
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        JsonObject s15 = submitted();
        check("red roster: a red knife reaches neither a coloured crate nor the prismatic one",
                weight(s15, "amethyst", "knife/mcs_red1") == -1
                        && weight(s15, "prismatic", "knife/mcs_red1") == -1
                        && weight(s15, "crimson", "knife/mcs_red1") == -1);
        check("red roster: back-typed ring_of_the_end is kept out as well (MANUAL_ONLY key fix)",
                weight(s15, "amethyst", "back/ring_of_the_end") == -1
                        && weight(s15, "prismatic", "back/ring_of_the_end") == -1
                        && weight(s15, "crimson", "back/ring_of_the_end") == -1);
        check("red roster: the new reds were appended to the roster",
                RedSkinRoster.ROSTER.contains("knife/mcs_red1")
                        && RedSkinRoster.ROSTER.contains("back/ring_of_the_end"));
        check("red roster: purple skins still land where they did before",
                weight(s15, "amethyst", "knife/k1") == 100 && weight(s15, "cobalt", "hat/b1") == 100);

        // The owner deletes a line from the roster => it is opted out and pools normally again.
        RedSkinRoster.ROSTER.remove("knife/mcs_red1");
        RedSkinRoster.OPTED_OUT.add("knife/mcs_red1");
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        JsonObject s15b = submitted();
        check("red roster: an opted-out red skin is pooled like any other skin",
                weight(s15b, "amethyst", "knife/mcs_red1") == 100
                        && weight(s15b, "prismatic", "knife/mcs_red1") == 100);
        check("red roster: an opted-out key is never re-added to the roster",
                !RedSkinRoster.ROSTER.contains("knife/mcs_red1"));

        // A roster key that is not red anymore (downgraded) stops being blocked.
        RedSkinRoster.ROSTER.clear();
        RedSkinRoster.OPTED_OUT.clear();
        RedSkinRoster.ROSTER.add("hat/g1"); // hat/g1 is GOLD in the catalogue
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        JsonObject s15c = submitted();
        check("red roster: a stale roster key that is not red anymore is not blocked",
                weight(s15c, "gilded", "hat/g1") == 100);

        // Roster switch off => the runtime quality filter still keeps every red out.
        cfg.getField("redRosterEnabled").set(null, false);
        RedSkinRoster.ROSTER.clear();
        RedSkinRoster.OPTED_OUT.clear();
        catalog();
        HabiSkinApi.add(new SkinDefinition("knife", "mcs_red1", SkinQuality.RED), "pifu");
        HabiSkinApi.add(new SkinDefinition("back", "ring_of_the_end", SkinQuality.RED), "pifu");
        CrateService.reset();
        CrateService.stateJson = GSON.toJson(freshState());
        run();
        JsonObject s15d = submitted();
        check("red roster off: the runtime quality filter still keeps every red out",
                weight(s15d, "amethyst", "knife/mcs_red1") == -1
                        && weight(s15d, "prismatic", "knife/mcs_red1") == -1
                        && weight(s15d, "amethyst", "back/ring_of_the_end") == -1);
        cfg.getField("redRosterEnabled").set(null, true);

        // ------------------------------------------------ 16. placement scale cap (2026-11-20)
        check("placement cap: a value above the skin's default is clamped down",
                Math.abs(PlacementLimits.clampScale(3.0F, 1.55F, false) - 1.55F) < 1.0E-4F);
        check("placement cap: '+' that would overshoot lands exactly on the cap",
                Math.abs(PlacementLimits.nudgeScale(1.5F, 0.1F, 1.55F, false) - 1.55F) < 1.0E-4F);
        check("placement cap: shrinking below the cap is untouched",
                Math.abs(PlacementLimits.nudgeScale(1.5F, -0.1F, 1.55F, false) - 1.4F) < 1.0E-4F);
        check("placement cap: the floor stays at 0.1",
                Math.abs(PlacementLimits.clampScale(0.0F, 1.55F, false) - 0.1F) < 1.0E-4F);
        check("placement cap: uncapped lets the owner pass the default but not past 8",
                Math.abs(PlacementLimits.clampScale(3.0F, 1.55F, true) - 3.0F) < 1.0E-4F
                        && Math.abs(PlacementLimits.clampScale(99.0F, 1.55F, true) - 8.0F) < 1.0E-4F);
        check("placement cap: a missing default (0) counts as 1.0",
                Math.abs(PlacementLimits.clampScale(5.0F, 0.0F, false) - 1.0F) < 1.0E-4F);

        System.out.println();
        System.out.println("=== result: " + pass + " passed, " + fail + " failed ===");
        if (fail > 0) System.exit(1);
    }
}
'@

# ------------------------------------------------------------------ compile + run
$classes = Join-Path $work 'classes'
New-Item -ItemType Directory -Path $classes -Force | Out-Null
$sources = Get-ChildItem $src -Recurse -Filter *.java | ForEach-Object { $_.FullName }
Write-Host "=== compiling real CratePoolAutoConfig against host stubs ==="
& $javac -encoding UTF-8 -cp $gsonJar -d $classes $sources
if ($LASTEXITCODE -ne 0) { Write-Host 'FAIL | javac failed' -ForegroundColor Red; exit 1 }

Write-Host "=== running behaviour assertions ==="
& $java '-Dfile.encoding=UTF-8' -cp ($classes + [IO.Path]::PathSeparator + $gsonJar) Harness
$code = $LASTEXITCODE
Remove-Item $work -Recurse -Force -ErrorAction SilentlyContinue
exit $code
