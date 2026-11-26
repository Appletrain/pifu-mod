package com.pifu.placement;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.fabricmc.loader.api.FabricLoader;

import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;

/**
 * 「自定义摆放」的本地数据：{@value PlacementSnapshot#SLOT_COUNT} 个附加栏位 + 「隐藏原装备」开关。
 *
 * <p>存盘位置 {@code config/pifu-placement.json}。这个文件同时是「我的草稿」：
 * 连上装了新版 pifu 的服务器后，保存会顺带把这份状态同步上去（见 {@code PlacementNetClient}）；
 * 服务器已经存过则进服时以服务器那份为准。</p>
 *
 * <p>2026-11-15：栏位 3 → 2。老存档里第 3 格会被丢弃（丢弃前把原文件备份成
 * {@code pifu-placement.json.bak-v3}，只备份一次）。</p>
 */
public final class PlacementStore {

    /** 栏位数量（服主定稿：2）。 */
    public static final int SLOT_COUNT = PlacementSnapshot.SLOT_COUNT;

    private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();
    private static final PlacementSlot[] SLOTS = new PlacementSlot[SLOT_COUNT];

    private static boolean loaded;
    private static boolean dirty;
    private static boolean hideEquipped;

    /**
     * 上一次构造出来的快照（2026-11-26 性能：渲染每帧、四条「隐藏原装备」拦截每帧都会问
     * {@link #snapshot()}，原来每次都 new 一份 —— 20 个玩家人同屏时每秒几千个临时对象）。
     * 任何写入（{@link #set}、{@link #setHideEquipped}、{@link #adopt}、{@link #load}）都置空。
     */
    private static volatile PlacementSnapshot cachedSnapshot;

    static {
        for (int i = 0; i < SLOT_COUNT; i++) {
            SLOTS[i] = PlacementSlot.empty();
        }
    }

    private PlacementStore() {
    }

    public static PlacementSlot get(int index) {
        return index >= 0 && index < SLOT_COUNT ? SLOTS[index] : PlacementSlot.empty();
    }

    public static void set(int index, PlacementSlot slot) {
        if (index < 0 || index >= SLOT_COUNT) {
            return;
        }
        SLOTS[index] = slot == null ? PlacementSlot.empty() : slot;
        cachedSnapshot = null;
        dirty = true;
    }

    public static void clear(int index) {
        set(index, PlacementSlot.empty());
    }

    /** 「隐藏原装备」开关：打开后正常装备的帽子/背饰不再显示，只显示栏位里的摆件。 */
    public static boolean hideEquipped() {
        return hideEquipped;
    }

    public static void setHideEquipped(boolean hide) {
        hideEquipped = hide;
        cachedSnapshot = null;
        dirty = true;
    }

    public static boolean isDirty() {
        return dirty;
    }

    public static void markSaved() {
        dirty = false;
    }

    /** 某个栏位当前是否被占用（用于 UI 与「禁止同槽重复」判定）。 */
    public static boolean isUsed(String entryKey) {
        if (entryKey == null || entryKey.isEmpty()) {
            return false;
        }
        for (PlacementSlot slot : SLOTS) {
            if (!slot.isEmpty() && entryKey.equals(slot.entry())) {
                return true;
            }
        }
        return false;
    }

    /** 当前状态（渲染与网络同步用）。同一份状态返回同一个对象，写入时才失效。 */
    public static PlacementSnapshot snapshot() {
        load();
        PlacementSnapshot cached = cachedSnapshot;
        if (cached != null) {
            return cached;
        }
        PlacementSnapshot built = PlacementSnapshot.of(SLOTS, hideEquipped);
        cachedSnapshot = built;
        return built;
    }

    /** 采纳一份外部状态（服务端同步下来的那份），并立刻落盘。 */
    public static synchronized void adopt(PlacementSnapshot snapshot) {
        loaded = true;
        PlacementSnapshot source = snapshot == null ? PlacementSnapshot.empty() : snapshot;
        for (int i = 0; i < SLOT_COUNT; i++) {
            SLOTS[i] = source.slot(i);
        }
        hideEquipped = source.hideEquipped();
        cachedSnapshot = source;
        dirty = false;
        save();
    }

    private static Path file() {
        return FabricLoader.getInstance().getConfigDir().resolve("pifu-placement.json");
    }

    public static synchronized void load() {
        if (loaded) {
            return;
        }
        loaded = true;
        cachedSnapshot = null;
        Path path = file();
        if (!Files.isRegularFile(path)) {
            return;
        }
        try {
            String text = Files.readString(path, StandardCharsets.UTF_8);
            JsonObject root = JsonParser.parseString(text).getAsJsonObject();
            JsonArray slots = root.has("slots") && root.get("slots").isJsonArray()
                    ? root.getAsJsonArray("slots") : new JsonArray();
            // 老存档（3 格）先备份再降级，免得第 3 格的数据凭空消失。
            if (slots.size() > SLOT_COUNT) {
                backup(path);
            }
            for (int i = 0; i < SLOT_COUNT && i < slots.size(); i++) {
                JsonElement element = slots.get(i);
                SLOTS[i] = element != null && element.isJsonObject()
                        ? PlacementSlot.fromJson(element.getAsJsonObject())
                        : PlacementSlot.empty();
            }
            hideEquipped = root.has("hideEquipped") && root.get("hideEquipped").isJsonPrimitive()
                    && root.get("hideEquipped").getAsBoolean();
        } catch (Exception ex) {
            com.pifu.Hats.LOGGER.warn("[pifu] 读取 pifu-placement.json 失败，本次使用默认摆放：{}", ex.toString());
        }
    }

    private static void backup(Path path) {
        Path backup = path.resolveSibling("pifu-placement.json.bak-v3");
        if (Files.isRegularFile(backup)) {
            return;
        }
        try {
            Files.copy(path, backup, StandardCopyOption.REPLACE_EXISTING);
            com.pifu.Hats.LOGGER.info("[pifu] 栏位 3→2：已把老存档备份到 {}", backup.getFileName());
        } catch (Exception ex) {
            com.pifu.Hats.LOGGER.warn("[pifu] 备份 pifu-placement.json 失败：{}", ex.toString());
        }
    }

    public static synchronized void save() {
        JsonObject root = new JsonObject();
        root.addProperty("version", 2);
        root.addProperty("note", "自定义摆放：每格 = 一件帽子/背饰，offset 单位格，rotation 角度，scale 等比；hideEquipped = 隐藏正常装备的帽子/背饰");
        root.addProperty("hideEquipped", hideEquipped);
        JsonArray slots = new JsonArray();
        for (PlacementSlot slot : SLOTS) {
            slots.add(slot.toJson());
        }
        root.add("slots", slots);
        try {
            Path path = file();
            Files.createDirectories(path.getParent());
            Files.writeString(path, GSON.toJson(root), StandardCharsets.UTF_8);
            dirty = false;
        } catch (Exception ex) {
            com.pifu.Hats.LOGGER.warn("[pifu] 写入 pifu-placement.json 失败：{}", ex.toString());
        }
    }

    /**
     * 把某个栏位的偏移叠到当前 pose 上（栈顶已被调用方定位到锚点）。
     *
     * <p>顺序：平移 → 旋转（Z→Y→X）→ 缩放。默认值下这三个操作都是恒等变换。</p>
     */
    public static void apply(PoseStack poseStack, PlacementSlot slot) {
        if (slot == null || slot.isEmpty()) {
            return;
        }
        poseStack.translate(slot.offsetX(), slot.offsetY(), slot.offsetZ());
        if (slot.rotationZ() != 0.0F) {
            poseStack.mulPose(Axis.ZP.rotationDegrees(slot.rotationZ()));
        }
        if (slot.rotationY() != 0.0F) {
            poseStack.mulPose(Axis.YP.rotationDegrees(slot.rotationY()));
        }
        if (slot.rotationX() != 0.0F) {
            poseStack.mulPose(Axis.XP.rotationDegrees(slot.rotationX()));
        }
        float scale = slot.scale();
        if (scale > 0.0F && Math.abs(scale - 1.0F) > 1.0E-4F) {
            poseStack.scale(scale, scale, scale);
        }
    }
}
