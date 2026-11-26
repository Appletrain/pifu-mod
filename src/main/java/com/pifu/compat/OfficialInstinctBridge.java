package com.pifu.compat;

import java.lang.reflect.Method;

/**
 * 软接入官方的「本能透视」状态（杀手 / 多数中立的 Alt 键本能）。
 *
 * <pre>
 *   io.wifi.starrailexpress.client.SREClient#isInstinctEnabled()  → boolean
 * </pre>
 *
 * <p>官方这个方法是<b>唯一</b>判定入口（{@code javap -c} 读过）：它先取
 * {@code SREClient.isKiller()} 与 {@code SREGameWorldComponent.getRole(player).canUseInstinct()}
 * 决定"这名玩家有没有本能"，再叠加 {@code isInstinctToggleEnabled}（切换模式 / 按住模式）
 * 与 {@code isHoldSpecialItem} 等条件，返回"此刻本能透视是否真的开着"。
 * 所以我们不需要自己去读按键、读角色、读配置 —— 直接问它。</p>
 *
 * <p>用途：本能透视期间客户端<b>不渲染帽子与背饰</b>（本模组的模型面数大，
 * 全部玩家同时开本能时是最重的场景；官方这时本来就在看发光轮廓，皮肤细节看不到）。
 * 只影响显示，不影响解锁 / 装备 / 奖池。</p>
 */
public final class OfficialInstinctBridge {

    private static Method instinctMethod;
    private static boolean resolved;
    private static boolean available;

    private OfficialInstinctBridge() {
    }

    private static void init() {
        if (resolved) {
            return;
        }
        resolved = true;
        try {
            Class<?> client = Class.forName("io.wifi.starrailexpress.client.SREClient");
            instinctMethod = client.getMethod("isInstinctEnabled");
            available = instinctMethod != null;
        } catch (Throwable t) {
            available = false;
        }
    }

    // 性能：这个方法一帧里会被问很多次（每个玩家的背饰层 / 皮肤包帽子层 / 原版头部层各一次），
    // 而官方状态只随 tick 变化 → 按 tick 记忆一次（同一 tick 内所有帧共享结果）。
    private static long cachedTick = Long.MIN_VALUE;
    private static boolean cachedValue;

    /** 本地玩家此刻是否正在本能透视（官方 {@code SREClient.isInstinctEnabled()}）。 */
    public static boolean isActive() {
        long now = com.pifu.client.TickCache.now();
        if (now != Long.MIN_VALUE && now == cachedTick) {
            return cachedValue;
        }
        boolean value = queryRaw();
        if (now != Long.MIN_VALUE) {
            cachedTick = now;
            cachedValue = value;
        }
        return value;
    }

    private static boolean queryRaw() {
        init();
        if (!available) {
            return false;
        }
        try {
            Object v = instinctMethod.invoke(null);
            return v instanceof Boolean b && b;
        } catch (Throwable t) {
            available = false;
            return false;
        }
    }

    /** 是否应该因为本能透视而跳过皮肤渲染（受 {@code pifu.json} 的 hideCosmeticsInInstinct 控制）。 */
    public static boolean shouldSkipCosmetics() {
        return com.pifu.Config.hideCosmeticsInInstinct && isActive();
    }
}
