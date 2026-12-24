package com.pifu.placement;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;

import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;
import java.util.Optional;

/**
 * 皮肤自己的「默认摆放数值」——也就是它模型里 {@code display} 写的那一套。
 *
 * <p>界面上显示的初始数值来自这里，而不是 0/0/0：这样服主看到的就是「作者写的数据」，
 * 在这个基础上再加减。渲染侧把这套默认值当作基准（{@code 实际渲染 = 锚点 + (界面值 − 默认值)}），
 * 所以数值怎么显示都不会把模型的位置弄跑。</p>
 */
public final class SkinDefaults {

    private static final Map<String, float[]> CACHE = new HashMap<>();

    private SkinDefaults() {
    }

    /** 返回 7 个数值：x,y,z（格）、rx,ry,rz（度）、scale。 */
    public static float[] of(String kind, String skinId) {
        if (kind == null || skinId == null || skinId.isEmpty()) {
            return zero();
        }
        String key = kind + "/" + skinId;
        float[] cached = CACHE.get(key);
        if (cached != null) {
            return cached.clone();
        }
        float[] value = read(kind, skinId);
        CACHE.put(key, value);
        return value.clone();
    }

    /**
     * 渲染热路径专用：直接返回缓存里那份数组，<b>不复制</b>（调用方只读，不能改）。
     *
     * <p>2026-11-26 性能：{@link #of} 每次都会 {@code clone()}，而它被
     * {@code PlacementRenderer#applyDelta} 每帧每个摆件调用一次 —— 20 个玩家人同屏时
     * 每秒上千个 float[7] 垃圾对象。渲染侧只用前 7 个数值，不需要防御性拷贝。</p>
     */
    public static float[] peek(String kind, String skinId) {
        if (kind == null || skinId == null || skinId.isEmpty()) {
            return ZERO;
        }
        String key = kind + "/" + skinId;
        float[] cached = CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        float[] value = read(kind, skinId);
        CACHE.put(key, value);
        return value;
    }

    /** 共享的「什么都没有」数组（只读）。 */
    private static final float[] ZERO = {0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F};

    public static float[] zero() {
        return new float[]{0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F};
    }

    public static void invalidate() {
        CACHE.clear();
    }

    private static float[] read(String kind, String skinId) {
        // 摆放渲染统一走 ItemDisplayContext.HEAD（与我们背饰层同一条线），所以两类都读 display.head；
        // 读 display.fixed 会和实际画面对不上。
        // 背饰在摆放层是用 ItemDisplayContext.FIXED 画的（照主 mod BackSkinLayer），所以读 display.fixed；
        // 帽子用 HEAD，读 display.head。
        String ctx = PlacementSlot.KIND_BACK.equals(kind) ? "fixed" : "head";
        // 首选：直接问主 mod「这件皮的模型是哪个」（最准，任何命名空间都对得上）。
        JsonObject declared = loadDeclaredModel(kind, skinId);
        if (declared != null) {
            float[] parsed = parse(declared, ctx);
            if (parsed != null) {
                return parsed;
            }
        }
        // 其次：按我们自己的命名习惯猜。
        String[] candidates;
        if (PlacementSlot.KIND_BACK.equals(kind)) {
            candidates = new String[]{
                    "starrailexpress:item/skins/back/" + skinId,
                    "hats:item/" + skinId
            };
        } else {
            candidates = new String[]{
                    "hats:item/" + skinId,
                    "starrailexpress:item/skins/hat/" + skinId
            };
        }
        for (String candidate : candidates) {
            JsonObject model = load(candidate);
            if (model == null) {
                continue;
            }
            float[] parsed = parse(model, ctx);
            if (parsed != null) {
                return parsed;
            }
        }
        return zero();
    }

    /** 反射主 mod：{@code HabiSkinApi.fromEntry(entry)} → {@code SkinDefinition#model(false)}。 */
    private static JsonObject loadDeclaredModel(String kind, String skinId) {
        try {
            Class<?> api = Class.forName("com.habitrain.lottery.api.skin.HabiSkinApi");
            Object optional = api.getMethod("fromEntry", String.class).invoke(null, kind + "/" + skinId);
            Object definition = null;
            if (optional instanceof Optional<?> opt) {
                definition = opt.orElse(null);
            } else {
                definition = optional;
            }
            if (definition == null) {
                return null;
            }
            Object model = definition.getClass().getMethod("model", boolean.class).invoke(definition, false);
            if (model == null) {
                return null;
            }
            String text = model.toString(); // ResourceLocation → "namespace:path"
            return load(text);
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static JsonObject load(String modelId) {
        ResourceLocation location;
        try {
            location = ResourceLocation.parse(modelId);
        } catch (RuntimeException ex) {
            return null;
        }
        var manager = Minecraft.getInstance().getResourceManager();
        Optional<Resource> resource = Optional.empty();
        if ("hats".equals(location.getNamespace())
                && location.getPath().startsWith("item/")
                && !location.getPath().startsWith("item/skins/")) {
            String hatName = location.getPath().substring("item/".length());
            if (!hatName.isEmpty() && hatName.indexOf('/') < 0) {
                resource = manager.getResource(
                        ResourceLocation.fromNamespaceAndPath("hats", "skin_models/" + hatName + ".json"));
            }
        }
        if (resource.isEmpty()) {
            ResourceLocation file = ResourceLocation.fromNamespaceAndPath(location.getNamespace(),
                    "models/" + location.getPath() + ".json");
            resource = manager.getResource(file);
        }
        try {
            if (resource.isEmpty()) {
                return null;
            }
            try (InputStreamReader reader = new InputStreamReader(resource.get().open(), StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        } catch (Exception ex) {
            return null;
        }
    }

    private static float[] parse(JsonObject model, String ctx) {
        if (!model.has("display") || !model.get("display").isJsonObject()) {
            return null;
        }
        JsonObject display = model.getAsJsonObject("display");
        JsonObject block = null;
        if (display.has(ctx) && display.get(ctx).isJsonObject()) {
            block = display.getAsJsonObject(ctx);
        } else if (display.has("head") && display.get("head").isJsonObject()) {
            block = display.getAsJsonObject("head");
        }
        if (block == null) {
            return null;
        }
        float[] out = zero();
        if (block.has("translation") && block.get("translation").isJsonArray()) {
            JsonArray t = block.getAsJsonArray("translation");
            for (int i = 0; i < Math.min(3, t.size()); i++) {
                out[i] = t.get(i).getAsFloat() / 16.0F;
            }
        }
        if (block.has("rotation") && block.get("rotation").isJsonArray()) {
            JsonArray r = block.getAsJsonArray("rotation");
            for (int i = 0; i < Math.min(3, r.size()); i++) {
                out[3 + i] = r.get(i).getAsFloat();
            }
        }
        if (block.has("scale") && block.get("scale").isJsonArray()) {
            JsonArray s = block.getAsJsonArray("scale");
            if (s.size() > 0) {
                out[6] = s.get(0).getAsFloat();
            }
        }
        return out;
    }
}
