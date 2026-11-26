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
}
