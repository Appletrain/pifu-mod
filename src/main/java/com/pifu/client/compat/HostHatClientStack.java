package com.pifu.client.compat;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;

/**
 * 反射读宿主 {@code habitrain_skins} 客户端状态里「它这一帧准备画的那一件物品」。
 *
 * <p>用途：本模组要在<b>不依赖自己渲染状态</b>的前提下知道"宿主正在画哪顶帽子"，
 * 从而把挂身体的背饰从头部取消掉（详见 {@code HabitrainSkinsHatLayerMixin} 与
 * {@code HatRenderLayer} 的预览分支）。读的就是宿主渲染层内部用的那两个调用：</p>
 *
 * <pre>
 * String entry = HatAppearanceResolver.virtualEntry(player);
 * ItemStack stack = HatClientState.renderStack(entry);
 * </pre>
 *
 * <p>类名/方法名是从宿主 1.0.50 的 jar 里核对的；对方改版或未安装时反射失败，
 * 本类只返回空并停用，绝不抛给调用方（也就不会连累启动或其它功能）。</p>
 */
public final class HostHatClientStack {

    private static Method virtualEntry;
    private static Method renderStack;
    private static Method entryOf;
    private static boolean failed;

    /** 每 tick 记忆：玩家 UUID → {tick, 物品}。宿主状态只随 tick 变，一帧问一次就够。 */
    private static final java.util.Map<java.util.UUID, Cached> CACHE = new java.util.HashMap<>();

    private static final class Cached {
        long tick;
        ItemStack stack;
    }

    private HostHatClientStack() {
    }

    /** 断线或切换世界时清空缓存，防止 UUID 无限累积。 */
    public static void clearCache() {
        CACHE.clear();
    }

    /** 宿主这一帧要画的那一件；拿不到就是空。 */
    public static ItemStack resolve(AbstractClientPlayer player) {
        if (failed || player == null) {
            return ItemStack.EMPTY;
        }
        long now = com.pifu.client.TickCache.now();
        Cached existing = null;
        if (now != Long.MIN_VALUE) {
            existing = CACHE.get(player.getUUID());
            if (existing != null && existing.tick == now) {
                return existing.stack;
            }
        }
        ItemStack resolved = resolveRaw(player);
        if (now != Long.MIN_VALUE) {
            if (existing != null) {
                existing.tick = now;
                existing.stack = resolved;
            } else {
                if (CACHE.size() >= 256) {
                    CACHE.clear();
                }
                Cached cached = new Cached();
                cached.tick = now;
                cached.stack = resolved;
                CACHE.put(player.getUUID(), cached);
            }
        }
        return resolved;
    }

    /** 按 UUID 读取宿主 {@code HatClientState.entryOf(owner)} 同步缓存（供伪装/jeb 跟随背饰使用）。 */
    public static String entryOf(java.util.UUID owner) {
        if (failed || owner == null) {
            return null;
        }
        try {
            if (entryOf == null) {
                Class<?> state = Class.forName("com.mike.habitrainskins.client.hat.HatClientState");
                entryOf = state.getMethod("entryOf", java.util.UUID.class);
            }
            Object raw = entryOf.invoke(null, owner);
            return raw instanceof String s && !s.isBlank() ? s : null;
        } catch (Throwable t) {
            return null;
        }
    }

    private static ItemStack resolveRaw(AbstractClientPlayer player) {
        try {
            if (virtualEntry == null || renderStack == null) {
                Class<?> resolver = Class.forName("com.mike.habitrainskins.client.hat.HatAppearanceResolver");
                virtualEntry = resolver.getMethod("virtualEntry", AbstractClientPlayer.class);
                Class<?> state = Class.forName("com.mike.habitrainskins.client.hat.HatClientState");
                renderStack = state.getMethod("renderStack", String.class);
            }
            Object entry = virtualEntry.invoke(null, player);
            if (!(entry instanceof String key)) {
                return ItemStack.EMPTY;
            }
            Object stack = renderStack.invoke(null, key);
            return stack instanceof ItemStack item ? item : ItemStack.EMPTY;
        } catch (Throwable t) {
            failed = true;
            return ItemStack.EMPTY;
        }
    }
}
