package com.pifu.compat;

import net.fabricmc.loader.api.FabricLoader;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.minecraft.world.entity.player.Player;

/** 使用宿主公开的身份判定，每 tick 缓存，宿主缺失时使用原兼容路径。 */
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

    private static boolean available = FabricLoader.getInstance().isModLoaded("habitrain_lottery");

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
     * @return {@code null} = 宿主没提供身份入口（老版本）或调用失败，调用方请退回旧逻辑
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
            // 查询失败：不是"隐藏"，而是"没有入口"，必须让调用方走旧逻辑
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
        try {
            return Host.resolve(player);
        } catch (RuntimeException | LinkageError error) {
            available = false;
            com.pifu.Hats.LOGGER.debug("[pifu] 主 mod 的身份入口不可用，已退回兼容模式：{}", error.toString());
            return null;
        }
    }

    private static final class Host {
        static Identity resolve(Player player) {
            var result = com.habitrain.lottery.api.skin.client.CustomSkinRenderPipeline.client().resolve(player);
            if (result == null) return new Identity(Kind.HIDDEN, null);
            return switch (result.kind()) {
                case SELF -> new Identity(Kind.SELF, null);
                case HIDDEN_ANONYMOUS -> new Identity(Kind.HIDDEN, null);
                case DISGUISED_AS -> result.targetUuid() == null
                        ? new Identity(Kind.HIDDEN, null)
                        : new Identity(Kind.DISGUISED, result.targetUuid());
            };
        }
    }
}
