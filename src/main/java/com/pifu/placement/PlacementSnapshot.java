package com.pifu.placement;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.network.FriendlyByteBuf;

import java.util.Arrays;
import java.util.HashSet;
import java.util.Locale;
import java.util.Set;
import java.util.regex.Pattern;

/**
 * 「自定义摆放」的完整状态：{@value #SLOT_COUNT} 个栏位 + 「隐藏原装备」开关。
 *
 * <p>这个类只依赖 Gson（不碰任何客户端类），客户端与服务端共用同一份：
 * 客户端把自己这份编码成 JSON 发给服务端，服务端校验后再用同一份 JSON 广播给所有客户端，
 * 于是「别人看到的」和「你自己看到的」永远是同一套数据。</p>
 *
 * <p>2026-11-15 服主定稿：栏位从 3 个改成 2 个。</p>
 */
public final class PlacementSnapshot {

    /** 栏位数量（服主定稿：2）。 */
    public static final int SLOT_COUNT = 2;

    /** 单个玩家 JSON 的字节上限（服务端拒收更大的包）。 */
    public static final int MAX_JSON = 8192;

    // 数值合法区间：防客户端发 NaN / 1e9 之类把别人客户端画崩。
    private static final float OFFSET_LIMIT = 16.0F;
    private static final float ROTATION_LIMIT = 3600.0F;
    private static final float SCALE_MIN = 0.05F;
    private static final float SCALE_MAX = 8.0F;
    private static final Pattern SKIN_ID = Pattern.compile("[a-z0-9_.-]{1,64}");

    private final PlacementSlot[] slots;
    private final boolean hideEquipped;

    private PlacementSnapshot(PlacementSlot[] slots, boolean hideEquipped) {
        this.slots = slots;
        this.hideEquipped = hideEquipped;
    }

    public static PlacementSnapshot empty() {
        return new PlacementSnapshot(emptySlots(), false);
    }

    public static PlacementSnapshot of(PlacementSlot[] slots, boolean hideEquipped) {
        PlacementSlot[] copy = emptySlots();
        if (slots != null) {
            for (int i = 0; i < SLOT_COUNT && i < slots.length; i++) {
                copy[i] = slots[i] == null ? PlacementSlot.empty() : slots[i];
            }
        }
        return new PlacementSnapshot(copy, hideEquipped);
    }

    private static PlacementSlot[] emptySlots() {
        PlacementSlot[] slots = new PlacementSlot[SLOT_COUNT];
        for (int i = 0; i < SLOT_COUNT; i++) {
            slots[i] = PlacementSlot.empty();
        }
        return slots;
    }

    public PlacementSlot slot(int index) {
        return index >= 0 && index < SLOT_COUNT ? this.slots[index] : PlacementSlot.empty();
    }

    public boolean hideEquipped() {
        return this.hideEquipped;
    }

    /** 一个栏位都没填。 */
    public boolean isEmpty() {
        for (PlacementSlot slot : this.slots) {
            if (!slot.isEmpty()) {
                return false;
            }
        }
        return true;
    }

    public PlacementSnapshot withSlot(int index, PlacementSlot slot) {
        PlacementSlot[] copy = this.slots.clone();
        if (index >= 0 && index < SLOT_COUNT) {
            copy[index] = slot == null ? PlacementSlot.empty() : slot;
        }
        return new PlacementSnapshot(copy, this.hideEquipped);
    }

    public PlacementSnapshot withHideEquipped(boolean hide) {
        return new PlacementSnapshot(this.slots.clone(), hide);
    }

    public JsonObject toJson() {
        JsonObject root = new JsonObject();
        root.addProperty("version", 2);
        root.addProperty("hideEquipped", this.hideEquipped);
        JsonArray array = new JsonArray();
        for (PlacementSlot slot : this.slots) {
            array.add(slot.toJson());
        }
        root.add("slots", array);
        return root;
    }

    public String encode() {
        return toJson().toString();
    }

    /** 解析并校验；不合法返回 {@code null}（服务端靠它拒收脏包）。 */
    public static PlacementSnapshot parse(String json) {
        if (json == null || json.isEmpty() || json.length() > MAX_JSON) {
            return null;
        }
        try {
            JsonElement element = JsonParser.parseString(json);
            return element != null && element.isJsonObject() ? fromJson(element.getAsJsonObject()) : null;
        } catch (RuntimeException ex) {
            return null;
        }
    }

    /** 宽容读取（本地存档用）：结构不对的字段按默认值处理，不抛异常。 */
    public static PlacementSnapshot fromJson(JsonObject root) {
        if (root == null) {
            return empty();
        }
        PlacementSlot[] slots = emptySlots();
        if (root.has("slots") && root.get("slots").isJsonArray()) {
            JsonArray array = root.getAsJsonArray("slots");
            for (int i = 0; i < SLOT_COUNT && i < array.size(); i++) {
                JsonElement element = array.get(i);
                if (element != null && element.isJsonObject()) {
                    slots[i] = PlacementSlot.fromJson(element.getAsJsonObject());
                }
            }
        }
        boolean hide = root.has("hideEquipped") && root.get("hideEquipped").isJsonPrimitive()
                && root.get("hideEquipped").getAsBoolean();
        return new PlacementSnapshot(slots, hide);
    }

    /**
     * 服务端用的严格校验：只接受合法皮肤键、最多 {@value #SLOT_COUNT} 格、禁止同一件重复。
     *
     * <p>数值（位移 / 旋转 / 缩放）越界<b>不再整份丢弃</b>，而是夹到边界（2026-11-20 改）：
     * 旧客户端或手改存档送来的 3.0 只是「超出上限」，不该让这个玩家在别人那边凭空消失。
     * 只有「认不出的皮肤键 / 同槽重复 / JSON 坏掉」才返回 {@code null}。</p>
     *
     * @return 规范化后的快照；键不合法返回 {@code null}
     */
    public static PlacementSnapshot sanitize(String json) {
        return sanitize(parse(json));
    }

    /** 对已反序列化的快照执行服务端严格校验与范围夹紧；键不合法或同槽重复返回 {@code null}。 */
    public static PlacementSnapshot sanitize(PlacementSnapshot raw) {
        if (raw == null) {
            return null;
        }
        PlacementSlot[] slots = emptySlots();
        Set<String> seen = new HashSet<>(SLOT_COUNT * 2);
        for (int i = 0; i < SLOT_COUNT; i++) {
            PlacementSlot slot = raw.slots[i];
            if (slot == null || slot.isEmpty()) {
                continue;
            }
            String kind = slot.kind() == null ? "" : slot.kind().toLowerCase(Locale.ROOT);
            String id = slot.skinId() == null ? "" : slot.skinId().toLowerCase(Locale.ROOT);
            if (!PlacementSlot.KIND_HAT.equals(kind) && !PlacementSlot.KIND_BACK.equals(kind)) {
                return null;
            }
            if (!SKIN_ID.matcher(id).matches()) {
                return null;
            }
            if (!seen.add(kind + "/" + id)) {
                return null;
            }
            slots[i] = new PlacementSlot(kind, id,
                    clampValue(slot.offsetX(), OFFSET_LIMIT), clampValue(slot.offsetY(), OFFSET_LIMIT),
                    clampValue(slot.offsetZ(), OFFSET_LIMIT),
                    clampValue(slot.rotationX(), ROTATION_LIMIT), clampValue(slot.rotationY(), ROTATION_LIMIT),
                    clampValue(slot.rotationZ(), ROTATION_LIMIT),
                    clampScale(slot.scale()));
        }
        return new PlacementSnapshot(slots, raw.hideEquipped);
    }

    /** 二进制序列化（替代 JSON-in-JSON 二次转义，体积缩减约 80% 且零 JSON 解析）。 */
    public void writeBuf(FriendlyByteBuf buf) {
        int mask = this.hideEquipped ? 1 : 0;
        for (int i = 0; i < SLOT_COUNT; i++) {
            if (!this.slots[i].isEmpty()) {
                mask |= (1 << (i + 1));
            }
        }
        buf.writeByte(mask);
        for (int i = 0; i < SLOT_COUNT; i++) {
            PlacementSlot slot = this.slots[i];
            if (slot.isEmpty()) {
                continue;
            }
            buf.writeByte(PlacementSlot.KIND_BACK.equals(slot.kind()) ? 1 : 0);
            buf.writeUtf(slot.skinId(), 64);
            buf.writeFloat(slot.offsetX());
            buf.writeFloat(slot.offsetY());
            buf.writeFloat(slot.offsetZ());
            buf.writeFloat(slot.rotationX());
            buf.writeFloat(slot.rotationY());
            buf.writeFloat(slot.rotationZ());
            buf.writeFloat(slot.scale());
        }
    }

    /** 二进制反序列化。 */
    public static PlacementSnapshot readBuf(FriendlyByteBuf buf) {
        int mask = buf.readUnsignedByte();
        boolean hide = (mask & 1) != 0;
        PlacementSlot[] slots = emptySlots();
        for (int i = 0; i < SLOT_COUNT; i++) {
            if ((mask & (1 << (i + 1))) == 0) {
                continue;
            }
            int kindByte = buf.readUnsignedByte();
            String kind = kindByte == 1 ? PlacementSlot.KIND_BACK : PlacementSlot.KIND_HAT;
            String skinId = buf.readUtf(64);
            float ox = buf.readFloat();
            float oy = buf.readFloat();
            float oz = buf.readFloat();
            float rx = buf.readFloat();
            float ry = buf.readFloat();
            float rz = buf.readFloat();
            float sc = buf.readFloat();
            slots[i] = new PlacementSlot(kind, skinId, ox, oy, oz, rx, ry, rz, sc);
        }
        return new PlacementSnapshot(slots, hide);
    }

    @Override
    public boolean equals(Object other) {
        if (this == other) {
            return true;
        }
        if (!(other instanceof PlacementSnapshot that)) {
            return false;
        }
        return this.hideEquipped == that.hideEquipped && Arrays.equals(this.slots, that.slots);
    }

    @Override
    public int hashCode() {
        return 31 * Boolean.hashCode(this.hideEquipped) + Arrays.hashCode(this.slots);
    }

    /** 夹到 {@code [-limit, limit]}；NaN/∞ 归零。 */
    private static float clampValue(float value, float limit) {
        if (!Float.isFinite(value)) {
            return 0.0F;
        }
        return Math.max(-limit, Math.min(limit, value));
    }

    /** 夹到 {@code [SCALE_MIN, SCALE_MAX]}；NaN/∞ 取最小可行值。 */
    private static float clampScale(float value) {
        if (!Float.isFinite(value)) {
            return SCALE_MIN;
        }
        return Math.max(SCALE_MIN, Math.min(SCALE_MAX, value));
    }
}
