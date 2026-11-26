package com.pifu.compat;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pifu.Hats;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.time.OffsetDateTime;
import java.time.temporal.ChronoUnit;
import java.util.Collection;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import net.fabricmc.loader.api.FabricLoader;

/**
 * 红皮名单：{@code config/pifu-red-roster.json}（服主 2026-11-16 定稿）。
 *
 * <h2>它解决什么问题</h2>
 * 红皮（{@code SkinQuality.RED}）按服主要求<b>只能手动放进奖池</b>。可是「哪件是红皮」原本只由代码里的
 * 前缀白名单决定：后来有人把某件皮肤从紫改成红，自动入池就会把它塞进箱子，还可能把作者已经调好的
 * 卡池搅乱（旧版本就因为 {@code hat/ring_of_the_end} 实际注册成了 {@code back/...} 而漏掉，见
 * {@link CratePoolAutoConfig} 的 {@code MANUAL_ONLY}）。
 *
 * <p>现在的做法是「有一份看得见、改得动的名单」：每次开服扫一遍本模组注册表，把当前所有红皮并进名单
 * （只增不删），然后<b>按名单</b>做「不自动入池」。于是：</p>
 * <ul>
 *   <li>名单里的键 → 品质箱、棱彩箱都不进，服主自己手动上线；</li>
 *   <li>服主手动从名单里删掉某条 → 记进 {@code optedOut} 永久放行，以后开服<b>不会</b>再自动加回来；</li>
 *   <li>已经躺在箱子里的红皮 → 原样保留，不改权重、不挪箱子、不删除（服主的配置是权威）。</li>
 * </ul>
 *
 * <p>文件形状（{@code slots} 之外字段出错不影响入池，读失败时会先备份成 {@code .broken} 再重建）：</p>
 * <pre>
 * {
 *   "version": 1,
 *   "updatedAt": "2026-11-16T18:40:00+08:00",
 *   "skins": ["back/ring_of_the_end", "knife/pifu_mcs_xxx"],
 *   "optedOut": []
 * }
 * </pre>
 *
 * <p>只有真正的「刷新 + 拦截判定」在这里；规则本身在 {@link RedRosterRules}（纯逻辑，门禁直接测）。</p>
 */
public final class RedSkinRoster {

    /** 名单文件名（放在 {@code config/} 下，全局一份，跟存档无关）。 */
    public static final String FILE_NAME = "pifu-red-roster.json";
    /** 当前文件格式版本。 */
    private static final int VERSION = 1;
    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

    private static final Set<String> SKINS = new TreeSet<>();
    private static final Set<String> OPTED_OUT = new TreeSet<>();
    private static boolean loaded;
    private static boolean dirty;

    private RedSkinRoster() {
    }

    /** 名单文件路径：{@code config/pifu-red-roster.json}。 */
    public static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve(FILE_NAME);
    }

    /** 当前名单（副本，按字典序）。 */
    public static synchronized Set<String> skins() {
        ensureLoaded();
        return new TreeSet<>(SKINS);
    }

    /** 服主手动放行的键（副本，按字典序）。 */
    public static synchronized Set<String> optedOut() {
        ensureLoaded();
        return new TreeSet<>(OPTED_OUT);
    }

    /**
     * 刷新名单并返回<b>本次要拦掉的键</b>。只增不删；有变化才落盘。
     *
     * @param redNow 当前本模组注册表里所有红皮的键（{@code type/id}）
     */
    public static synchronized Set<String> refresh(Collection<String> redNow) {
        ensureLoaded();
        List<String> added = RedRosterRules.newRedKeys(redNow, SKINS, OPTED_OUT);
        if (!added.isEmpty()) {
            SKINS.addAll(added);
            dirty = true;
            Hats.LOGGER.info("[pifu] 红皮名单新增 {} 条（这些皮肤不会自动入池，需要上线请手动添加）：{}",
                    added.size(), String.join(", ", added));
        }
        List<String> stale = RedRosterRules.staleKeys(redNow, SKINS);
        if (!stale.isEmpty()) {
            Hats.LOGGER.warn("[pifu] 红皮名单里有 {} 条当前已不是红皮（被降级或皮肤已移除），仍保留在名单里、"
                    + "也不会自动入池；确实想让它自动进箱子，请把这一行从 {} 删掉并写进 optedOut",
                    stale.size(), FILE_NAME);
            Hats.LOGGER.warn("[pifu] 当前不是红皮的名单条目：{}", String.join(", ", stale));
        }
        saveIfDirty();
        Set<String> blocked = RedRosterRules.blocked(redNow, SKINS, OPTED_OUT);
        Hats.LOGGER.info("[pifu] 红皮名单：共 {} 条（手动放行 {} 条），本次拦截 {} 条不自动入池",
                SKINS.size(), OPTED_OUT.size(), blocked.size());
        return blocked;
    }

    /** 名单功能关闭时（{@code Config.redRosterEnabled=false}）用的兜底：直接按运行时品质拦。 */
    public static Set<String> qualityOnly(Collection<String> redNow) {
        return redNow == null ? new TreeSet<>() : new TreeSet<>(redNow);
    }

    // ------------------------------------------------------------------ 文件 IO

    private static void ensureLoaded() {
        if (loaded) {
            return;
        }
        loaded = true;
        SKINS.clear();
        OPTED_OUT.clear();
        Path path = file();
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            String text = Files.readString(path, StandardCharsets.UTF_8);
            if (text.isBlank()) {
                return;
            }
            JsonElement parsed = JsonParser.parseString(text);
            if (!parsed.isJsonObject()) {
                throw new IllegalStateException("root is not a JSON object");
            }
            JsonObject root = parsed.getAsJsonObject();
            readInto(root, "skins", SKINS);
            readInto(root, "optedOut", OPTED_OUT);
        } catch (Exception e) {
            SKINS.clear();
            OPTED_OUT.clear();
            backupBroken(path);
            Hats.LOGGER.warn("[pifu] 红皮名单 {} 读取失败（{}），已按空名单处理并重建；"
                    + "如果里面有你自己整理的放行列表，请从 {} 手工恢复", path, e.toString(), path.getFileName() + ".broken");
        }
    }

    private static void readInto(JsonObject root, String field, Set<String> target) {
        JsonElement element = root.get(field);
        if (element == null || !element.isJsonArray()) {
            return;
        }
        JsonArray array = element.getAsJsonArray();
        for (JsonElement one : array) {
            if (one == null || !one.isJsonPrimitive()) {
                continue;
            }
            String key = one.getAsString().trim().toLowerCase(java.util.Locale.ROOT);
            if (!key.isEmpty() && key.indexOf('/') > 0) {
                target.add(key);
            }
        }
    }

    private static void backupBroken(Path path) {
        Path backup = path.resolveSibling(path.getFileName() + ".broken");
        try {
            if (!Files.exists(backup)) {
                Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING);
            }
        } catch (IOException e) {
            Hats.LOGGER.warn("[pifu] 红皮名单备份失败：{}", e.toString());
        }
    }

    private static void saveIfDirty() {
        if (!dirty) {
            return;
        }
        dirty = false;
        JsonObject root = new JsonObject();
        root.addProperty("version", VERSION);
        root.addProperty("updatedAt", OffsetDateTime.now().truncatedTo(ChronoUnit.SECONDS).toString());
        JsonArray skins = new JsonArray();
        for (String key : SKINS) {
            skins.add(key);
        }
        root.add("skins", skins);
        JsonArray optedOut = new JsonArray();
        for (String key : OPTED_OUT) {
            optedOut.add(key);
        }
        root.add("optedOut", optedOut);
        Path path = file();
        try {
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
        } catch (IOException e) {
            Hats.LOGGER.warn("[pifu] 红皮名单写入失败（{}）：本次仍按内存里的名单拦截", e.toString());
        }
    }
}
