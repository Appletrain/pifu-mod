package com.pifu.client;

import net.minecraft.client.Minecraft;

/**
 * 极小的"每 tick 缓存"工具：给渲染热路径提供<b>同一 tick 内共享</b>的时间戳。
 *
 * <h2>为什么需要</h2>
 * 渲染层的判定（本能透视状态、宿主状态物品、jeb 修饰符、渡鸦狩猎、官方显示皮肤名……）
 * 原来每次<b>每个玩家、每一帧</b>都要走一遍反射 + 注册表查询 + 字符串拼接。
 * 一帧里同一个玩家会被多条线各问一次（本模组的背饰层、皮肤包的帽子层、原版头部层、
 * 物品渲染入口），16 个玩家同屏时就是几百次反射/帧 —— 这是"小卡"的主要来源之一。
 *
 * <p>这些状态本身都是<b>按 tick 变化</b>的（服务端 tick 才会改装备/角色/修饰符），
 * 所以按 tick 记忆一次完全够用：同一 tick 内所有帧共享同一个结果，
 * 最多引入 1 tick（50ms）的延迟，肉眼不可见。</p>
 */
public final class TickCache {

    private TickCache() {
    }

    /**
     * 当前客户端 tick 序号（同一 tick 内所有帧返回值相同）。
     *
     * <p>不在世界里（主菜单、资源重载中）返回 {@link Long#MIN_VALUE}，
     * 调用方据此<b>跳过缓存</b>，行为与优化前完全一致。</p>
     */
    public static long now() {
        var level = Minecraft.getInstance().level;
        return level == null ? Long.MIN_VALUE : level.getGameTime();
    }

    /** 缓存项是否已失效（不同 tick、或不在世界里）。 */
    public static boolean stale(long cachedTick) {
        long now = now();
        return cachedTick != now || now == Long.MIN_VALUE;
    }
}
