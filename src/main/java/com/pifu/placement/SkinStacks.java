package com.pifu.placement;

import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;
import java.util.Optional;

/**
 * 用主 mod 的 {@code SkinItems.preview(entry)} 造一件「只用于预览/摆放」的物品栈。
 *
 * <p>全程反射：主 mod 不在或版本不匹配时返回 {@link ItemStack#EMPTY}，
 * 摆放功能自然不显示，但客户端照常启动。</p>
 */
public final class SkinStacks {

    private static Method preview;
    private static Method entryOf;
    private static Method fromEntry;
    private static Method modelOf;
    private static Method bakedModel;
    private static boolean resolved;
    private static boolean broken;

    private SkinStacks() {
    }

    private static synchronized boolean resolve() {
        if (resolved) {
            return !broken;
        }
        resolved = true;
        try {
            Class<?> items = Class.forName("com.habitrain.lottery.api.skin.SkinItems");
            preview = items.getMethod("preview", String.class);
            try {
                entryOf = items.getMethod("entryOf", ItemStack.class);
            } catch (NoSuchMethodException ignored) {
                entryOf = null;
            }
            try {
                Class<?> api = Class.forName("com.habitrain.lottery.api.skin.HabiSkinApi");
                fromEntry = api.getMethod("fromEntry", String.class);
                Class<?> definition = Class.forName("com.habitrain.lottery.api.skin.SkinDefinition");
                modelOf = definition.getMethod("model", boolean.class);
            } catch (Throwable ignored) {
                fromEntry = null;
                modelOf = null;
            }
            try {
                Class<?> client = Class.forName("com.habitrain.lottery.client.SkinClient");
                bakedModel = client.getMethod("bakedModel", net.minecraft.resources.ResourceLocation.class);
            } catch (Throwable ignored) {
                bakedModel = null;
            }
        } catch (Throwable ex) {
            broken = true;
            com.pifu.Hats.LOGGER.info("[pifu] 主 mod 的 SkinItems.preview 不可用（{}），自定义摆放不显示", ex.toString());
        }
        return !broken;
    }

    /** 物品上的皮肤条目键（{@code hat/xxx} / {@code back/xxx}）；不是皮肤物品返回 {@code null}。 */
    public static String entryOf(ItemStack stack) {
        if (stack == null || stack.isEmpty() || !resolve() || entryOf == null) {
            return null;
        }
        try {
            Object value = entryOf.invoke(null, stack);
            return value instanceof String text && !text.isEmpty() ? text : null;
        } catch (Throwable ex) {
            return null;
        }
    }

    public static ItemStack preview(String entry) {
        if (entry == null || entry.isEmpty() || !resolve()) {
            return ItemStack.EMPTY;
        }
        try {
            Object value = preview.invoke(null, entry);
            if (value instanceof Optional<?> optional) {
                value = optional.orElse(null);
            }
            return value instanceof ItemStack stack ? stack : ItemStack.EMPTY;
        } catch (Throwable ex) {
            return ItemStack.EMPTY;
        }
    }

    /**
     * 这件皮肤自己的模型 id（{@code SkinDefinition#model(false)}），拿不到返回 {@code null}。
     *
     * <p>用途（2026-11-30）：摆件以前只拿"纸"去画、把换模型完全交给宿主，宿主换不上时
     * 屏幕上就是一张纸。拿到 id 后自己查模型并显式传给 {@code ItemRenderer.render}，
     * 与主 mod {@code BackSkinLayer} 的做法一致。</p>
     */
    public static net.minecraft.resources.ResourceLocation modelId(String entry) {
        if (entry == null || entry.isEmpty() || !resolve() || fromEntry == null || modelOf == null) {
            return null;
        }
        try {
            Object optional = fromEntry.invoke(null, entry);
            Object definition = optional instanceof Optional<?> opt ? opt.orElse(null) : optional;
            if (definition == null) {
                return null;
            }
            Object value = modelOf.invoke(definition, false);
            return value instanceof net.minecraft.resources.ResourceLocation id ? id : null;
        } catch (Throwable ex) {
            return null;
        }
    }

    /**
     * 按 id 向宿主要"已经烘出来的那份模型"（{@code SkinClient#bakedModel(ResourceLocation)}）。
     *
     * <p>2026-12-06 修：摆放原来查 {@code ModelManager#getModel(new ModelResourceLocation(id, "inventory"))}，
     * 而头饰模型是用 {@code context.addModels(id)} 加进烘焙队列的**裸 id**，没有 {@code #inventory} 变体，
     * 于是每次都拿到 missing → {@code modelFor} 返回 null → 摆件整件不画（不报错、日志也没有痕迹）。
     * 宿主这条入口是裸 id 查表、拿不到就返回 null，与它自己 {@code BackSkinLayer} 的做法一致。</p>
     */
    public static net.minecraft.client.resources.model.BakedModel bakedModel(
            net.minecraft.resources.ResourceLocation id) {
        if (id == null || !resolve() || bakedModel == null) {
            return null;
        }
        try {
            Object value = bakedModel.invoke(null, id);
            return value instanceof net.minecraft.client.resources.model.BakedModel model ? model : null;
        } catch (Throwable ex) {
            return null;
        }
    }
}
