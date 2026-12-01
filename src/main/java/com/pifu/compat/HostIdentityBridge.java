package com.pifu.compat;

import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;

/**
 * 读「主 mod 分支」（{@code habitrain_lottery}）的身份解析结果，让我们的背饰线与自定义摆放
 * 和主 mod 的口径**完全一致**（服主 2026-12-01 决定：做成和主 mod 一致）。
 *
 * <p>宿主 1.1.66 rev2（sha256 {@code 738451B7…EF68A}）新增了单一入口：</p>
 *
 * <pre>
 * public final class DisguiseIdentityBridge {
 *     public static final class Client {
 *         public static Resolution resolve(Entity entity)
 *     }
 *     public record Resolution(Kind kind, UUID targetUuid, boolean psychoMode)
 *     public enum Kind { SELF, HIDDEN_ANONYMOUS, DISGUISED_AS }
 * }
 * </pre>
 *
 * <p>它把「大厅 / DISGUISE 药水（渡鸦狩猎也挂这个）/ 疯魔 / 固定皮肤遮蔽 / jeb 洗牌 /
 * 官方 displayedOwner」全部算完，所以我们只反射这一个方法，不再自己拼条件。</p>
 *
 * <h2>兼容策略</h2>
 * <ul>
 *   <li>老宿主（没有这个类）→ {@link #of(Player)} 返回 {@code null}，调用方退回旧逻辑；</li>
 *   <li>反射失败只记一次 debug，之后恒返回 {@code null}，不影响每帧性能；</li>
 *   <li>结果按 {@link com.pifu.client.TickCache#now()} 每 tick 缓存（jeb 最快按 tick 变）。</li>
 * </ul>
 */
public final class HostIdentityBridge {

    /** 宿主给的身份结论。 */
    public enum Kind {
        /** 显示自己的装备。 */
        SELF,
        /** 不显示（大厅 / 伪装 / 疯魔 / 遮蔽 / jeb 没目标）。 */
        HIDDEN,
        /** 按另一个玩家的装备显示。 */
        DISGUISED
    }

    /** 一次解析结果：{@code target} 只在 {@link Kind#DISGUISED} 时非空。 */
    public record Identity(Kind kind, UUID target) {

        /** 这次该拿谁的皮肤数据；{@link Kind#HIDDEN} 时为 {@code null}。 */
        public UUID owner(UUID self) {
            return switch (kind) {
                case HIDDEN -> null;
                case DISGUISED -> target != null ? target : self;
                case SELF -> self;
            };
        }
    }

    private static final Map<UUID, Entry> CACHE = new HashMap<>();

    private static Method resolveMethod;
    private static Method kindMethod;
    private static Method targetMethod;
    private static boolean failed;
    private static boolean available = true;
    private static boolean loggedUnavailable;

    private HostIdentityBridge() {
    }

    private static final class Entry {
        long tick;
        Identity identity;
        boolean known;
    }

    /**
     * 解析一个玩家的「显示身份」。
     *
     * @return {@code null} = 宿主没提供身份入口（老版本）或反射失效，调用方请退回旧逻辑
     */
    public static Identity of(Player player) {
        if (player == null || !available) {
            return null;
        }
        Entry entry = peek(player);
        long now = com.pifu.client.TickCache.now();
        if (entry != null && entry.known && now != Long.MIN_VALUE && entry.tick == now) {
            return entry.identity;
        }
        Identity value = resolve(player);
        if (value == null && !available) {
            // 反射刚失败：不是"隐藏"，而是"没有入口"，必须让调用方走旧逻辑
            return null;
        }
        if (now != Long.MIN_VALUE) {
            store(player, entry, now, value);
        }
        return value;
    }

    /** 这次该拿谁的皮肤数据；{@code null} = 不显示或没有宿主入口（配合 {@link #of} 判断）。 */
    public static UUID owner(Player player) {
        Identity identity = of(player);
        return identity == null ? null : identity.owner(player.getUUID());
    }

    /** 宿主是否提供了身份入口。 */
    public static boolean available() {
        ensureInit();
        return available;
    }

    /** 断线 / 重载时清缓存。 */
    public static void clearCache() {
        CACHE.clear();
    }

    private static Entry peek(Player player) {
        return CACHE.get(player.getUUID());
    }

    private static void store(Player player, Entry existing, long now, Identity value) {
        if (CACHE.size() >= 256) {
            CACHE.clear();
        }
        Entry entry = existing;
        if (entry == null) {
            entry = new Entry();
            CACHE.put(player.getUUID(), entry);
        }
        entry.tick = now;
        entry.identity = value;
        entry.known = value != null;
    }

    private static Identity resolve(Player player) {
        ensureInit();
        if (!available) {
            return null;
        }
        if (!(player instanceof LivingEntity living)) {
            return null;
        }
        try {
            Object resolution = resolveMethod.invoke(null, living);
            if (resolution == null) {
                return new Identity(Kind.HIDDEN, null);
            }
            Object kind = kindMethod.invoke(resolution);
            String name = kind == null ? "" : ((Enum<?>) kind).name();
            return switch (name) {
                case "DISGUISED_AS" -> {
                    Object target = targetMethod.invoke(resolution);
                    yield target instanceof UUID uuid ? new Identity(Kind.DISGUISED, uuid) : new Identity(Kind.HIDDEN, null);
                }
                case "SELF" -> new Identity(Kind.SELF, null);
                default -> new Identity(Kind.HIDDEN, null);
            };
        } catch (Throwable error) {
            available = false;
            if (!loggedUnavailable) {
                loggedUnavailable = true;
                com.pifu.Hats.LOGGER.debug("[pifu] 主 mod 的身份入口不可用，已退回兼容模式：{}", error.toString());
            }
            return null;
        }
    }

    private static void ensureInit() {
        if (resolveMethod != null || failed) {
            return;
        }
        try {
            Class<?> outer = Class.forName("com.habitrain.lottery.bridge.DisguiseIdentityBridge");
            Class<?> client = Class.forName(outer.getName() + "$Client");
            Class<?> resolution = Class.forName(outer.getName() + "$Resolution");
            Method resolve = null;
            for (Method candidate : client.getDeclaredMethods()) {
                if ("resolve".equals(candidate.getName()) && candidate.getParameterCount() == 1) {
                    resolve = candidate;
                    break;
                }
            }
            if (resolve == null) {
                throw new NoSuchMethodException("DisguiseIdentityBridge$Client#resolve(Entity)");
            }
            resolve.setAccessible(true);
            resolveMethod = resolve;
            kindMethod = resolution.getMethod("kind");
            targetMethod = resolution.getMethod("targetUuid");
            kindMethod.setAccessible(true);
            targetMethod.setAccessible(true);
            available = true;
        } catch (Throwable error) {
            failed = true;
            available = false;
            if (!loggedUnavailable) {
                loggedUnavailable = true;
                com.pifu.Hats.LOGGER.debug("[pifu] 主 mod 没有身份入口（老版本或未安装），退回兼容模式：{}", error.toString());
            }
        }
    }
}
