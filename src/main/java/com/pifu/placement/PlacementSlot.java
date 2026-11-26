package com.pifu.placement;

import com.google.gson.JsonObject;

/**
 * 一个「自定义摆放」栏位：把某件帽子或背饰额外挂在玩家身上，并给出它自己的偏移。
 *
 * <p>数值语义（与渲染顺序一致：先平移，再绕枢轴旋转，最后缩放）：
 * <ul>
 *   <li>{@code offset} 单位是方块格；</li>
 *   <li>{@code rotation} 是角度，按 Z→Y→X 的顺序应用；</li>
 *   <li>{@code scale} 是等比缩放。</li>
 * </ul>
 * 默认值（0,0,0 / 0,0,0 / 1）表示「完全按皮肤自己的 display 摆」，也就是与没有这个功能时一样。
 */
public record PlacementSlot(String kind, String skinId, float offsetX, float offsetY, float offsetZ,
                            float rotationX, float rotationY, float rotationZ, float scale) {

    public static final String KIND_HAT = "hat";
    public static final String KIND_BACK = "back";

    public static PlacementSlot empty() {
        return new PlacementSlot("", "", 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F);
    }

    public boolean isEmpty() {
        return this.skinId == null || this.skinId.isEmpty();
    }

    /** 皮肤条目键，例如 {@code hat/pifu_fzyj}、{@code back/ring_of_the_end}。 */
    public String entry() {
        return this.kind + "/" + this.skinId;
    }

    public boolean isBack() {
        return KIND_BACK.equals(this.kind);
    }

    public float[] offset() {
        return new float[]{this.offsetX, this.offsetY, this.offsetZ};
    }

    public float[] rotation() {
        return new float[]{this.rotationX, this.rotationY, this.rotationZ};
    }

    /** 是否仍处于「默认摆放」（没有任何自定义数值）。 */
    public boolean isDefault() {
        return Math.abs(this.offsetX) < 1.0E-4F && Math.abs(this.offsetY) < 1.0E-4F && Math.abs(this.offsetZ) < 1.0E-4F
                && Math.abs(this.rotationX) < 1.0E-4F && Math.abs(this.rotationY) < 1.0E-4F && Math.abs(this.rotationZ) < 1.0E-4F
                && Math.abs(this.scale - 1.0F) < 1.0E-4F;
    }

    /** 换皮：数值重置为「这件皮肤自己的默认摆放」（模型 display 里写的那一套）。 */
    public PlacementSlot withSkin(String kind, String skinId) {
        return fromDefaults(kind, skinId);
    }

    /** 用皮肤的默认数值建一个槽位。 */
    public static PlacementSlot fromDefaults(String kind, String skinId) {
        float[] d = SkinDefaults.of(kind, skinId);
        return new PlacementSlot(kind, skinId, d[0], d[1], d[2], d[3], d[4], d[5], d[6]);
    }

    /**
     * 修改某一个数值。
     *
     * @param field 0..2 = offset x/y/z，3..5 = rotation x/y/z，6 = scale
     */
    public PlacementSlot withField(int field, float value) {
        float ox = this.offsetX, oy = this.offsetY, oz = this.offsetZ;
        float rx = this.rotationX, ry = this.rotationY, rz = this.rotationZ;
        float sc = this.scale;
        switch (field) {
            case 0 -> ox = value;
            case 1 -> oy = value;
            case 2 -> oz = value;
            case 3 -> rx = value;
            case 4 -> ry = value;
            case 5 -> rz = value;
            case 6 -> sc = value;
            default -> {
            }
        }
        return new PlacementSlot(this.kind, this.skinId, ox, oy, oz, rx, ry, rz, sc);
    }

    public float field(int field) {
        return switch (field) {
            case 0 -> this.offsetX;
            case 1 -> this.offsetY;
            case 2 -> this.offsetZ;
            case 3 -> this.rotationX;
            case 4 -> this.rotationY;
            case 5 -> this.rotationZ;
            case 6 -> this.scale;
            default -> 0.0F;
        };
    }

    public PlacementSlot copyAs(String kind, String skinId) {
        return fromDefaults(kind, skinId);
    }

    public JsonObject toJson() {
        JsonObject json = new JsonObject();
        json.addProperty("kind", this.kind);
        json.addProperty("skin", this.skinId);
        JsonObject off = new JsonObject();
        off.addProperty("x", this.offsetX);
        off.addProperty("y", this.offsetY);
        off.addProperty("z", this.offsetZ);
        json.add("offset", off);
        JsonObject rot = new JsonObject();
        rot.addProperty("x", this.rotationX);
        rot.addProperty("y", this.rotationY);
        rot.addProperty("z", this.rotationZ);
        json.add("rotation", rot);
        json.addProperty("scale", this.scale);
        return json;
    }

    public static PlacementSlot fromJson(JsonObject json) {
        if (json == null) {
            return empty();
        }
        String kind = json.has("kind") ? json.get("kind").getAsString() : "";
        String skin = json.has("skin") ? json.get("skin").getAsString() : "";
        float ox = 0.0F, oy = 0.0F, oz = 0.0F, rx = 0.0F, ry = 0.0F, rz = 0.0F, sc = 1.0F;
        if (json.has("offset") && json.get("offset").isJsonObject()) {
            JsonObject off = json.getAsJsonObject("offset");
            ox = get(off, "x", 0.0F);
            oy = get(off, "y", 0.0F);
            oz = get(off, "z", 0.0F);
        }
        if (json.has("rotation") && json.get("rotation").isJsonObject()) {
            JsonObject rot = json.getAsJsonObject("rotation");
            rx = get(rot, "x", 0.0F);
            ry = get(rot, "y", 0.0F);
            rz = get(rot, "z", 0.0F);
        }
        sc = get(json, "scale", 1.0F);
        return new PlacementSlot(kind, skin, ox, oy, oz, rx, ry, rz, sc);
    }

    private static float get(JsonObject json, String key, float fallback) {
        try {
            return json.has(key) ? json.get(key).getAsFloat() : fallback;
        } catch (RuntimeException ex) {
            return fallback;
        }
    }
}
