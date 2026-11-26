package com.pifu.client;

import com.pifu.placement.PlacementLimits;
import com.pifu.placement.PlacementSlot;
import com.pifu.placement.SkinDefaults;

/**
 * 客户端侧的「缩放上限」查询（2026-11-20 新增，服主定稿）。
 *
 * <p>上限 = 这件皮肤模型里写的默认缩放（帽子取 {@code display.head.scale[0]}，
 * 背饰取 {@code display.fixed.scale[0]}），走 {@link SkinDefaults#of(String, String)}，
 * 和「恢复默认」按钮读的是同一份数据，所以不会出现「默认值比上限还大」的矛盾。</p>
 *
 * <p>「是不是解除了上限」由服务端配置决定：进服时服务端在 Sync 包里带下来，
 * 单人游戏则读本机 {@code config/pifu-server.json}。</p>
 */
public final class PlacementCaps {

    private PlacementCaps() {
    }

    /** 这件皮肤自己的默认缩放（也就是它允许的最大缩放）。 */
    public static float cap(String kind, String skinId) {
        try {
            // peek：只读上限数值，不需要防御性拷贝（界面每帧都会问一次）。
            float[] base = SkinDefaults.peek(kind, skinId);
            return PlacementLimits.saneCap(base[6]);
        } catch (RuntimeException ex) {
            return 1.0F;
        }
    }

    public static float cap(PlacementSlot slot) {
        if (slot == null || slot.isEmpty()) {
            return 1.0F;
        }
        return cap(slot.kind(), slot.skinId());
    }

    /** 当前是否解除了上限（服务端下发优先，否则读本机服务端配置）。 */
    public static boolean uncapped() {
        return PlacementNetClient.uncapped();
    }

    /** 把缩放夹到「不小于 0.1、不大于该皮肤默认值」。 */
    public static float clamp(float value, PlacementSlot slot) {
        return PlacementLimits.clampScale(value, cap(slot), uncapped());
    }

    /** {@code +/-} 步进：加过头直接顶到上限。 */
    public static float nudge(float value, float delta, PlacementSlot slot) {
        return PlacementLimits.nudgeScale(value, delta, cap(slot), uncapped());
    }
}
