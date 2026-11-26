package com.pifu.client.render;

import com.pifu.Hats;
import net.minecraft.world.item.ItemStack;

import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 背饰渲染诊断（只读、只在客户端、每个组合只打一次）。
 *
 * <h2>保留它的理由</h2>
 * 2026-10-07 的排查里，"背饰整顶不见/跑到头上"这类问题靠猜来回改了四五轮，
 * 而这一行日志一次就把范围缩到三选一。现在架构收敛完成（本模组只画背饰），
 * 保留 <b>一次性</b> 的来源播报，成本是一行日志，收益是下次出问题不用再猜：
 *
 * <ul>
 *   <li>{@code 来源=宿主状态} —— 与上游那条渲染线同源（正常情况）；</li>
 *   <li>{@code 来源=头盔槽} —— 宿主状态读不到，退回头部槽位；</li>
 *   <li>{@code 来源=预览} —— 主 mod 衣柜/仓库预览；</li>
 *   <li>{@code 来源=空} —— 三处都没有物品（装备侧问题，不是渲染侧）。</li>
 * </ul>
 *
 * <p><b>曾经有过的"每 5 秒统计各渲染线取消次数"已删除</b>（2026-10-07 排查结束后）：
 * 那部分只在定位"哪条渲染线在画"时有用，现在归属已确定，留着只是噪音。</p>
 */
public final class HatRenderDiagnostics {

    private static final Set<String> LOGGED = ConcurrentHashMap.newKeySet();

    private HatRenderDiagnostics() {
    }

    /**
     * 记录本模组渲染层这一帧解析到的物品与来源（同一来源+物品+锚点组合只打一次）。
     *
     * @param source     {@code 宿主状态} / {@code 头盔槽} / {@code 预览} / {@code 空}
     * @param hat        解析到的物品栈（可能为空）
     * @param bodyAnchor 是否背饰（决定这一帧我们画不画）
     */
    public static void noteResolution(String source, ItemStack hat, boolean bodyAnchor) {
        // 性能：这是每帧每玩家都会走的热路径；组合很快就播报完了，
        // 记满 LOG_LIMIT 种之后直接不再拼字符串（省掉每帧的字符串分配）。
        if (closed) {
            return;
        }
        String key = source + '|' + (hat == null || hat.isEmpty() ? "空" : hat.getItem().toString()) + '|' + bodyAnchor;
        if (!LOGGED.add(key)) {
            return;
        }
        Hats.LOGGER.info("[pifu] 背饰解析：来源={} 物品={} 锚点={} → {}",
                source,
                hat == null || hat.isEmpty() ? "空" : hat.getItem(),
                bodyAnchor ? "body" : "head/未知",
                bodyAnchor ? "本模组画躯干" : "交给上游那条线");
        if (LOGGED.size() >= LOG_LIMIT) {
            closed = true;
        }
    }

    private static final int LOG_LIMIT = 24;

    private static volatile boolean closed;
}
