package com.pifu.placement;

/**
 * 自定义摆放的数值上限规则（2026-11-20 新增，服主定稿）。
 *
 * <p>规则：每件皮肤的缩放只能「缩到更小」，最大就到它<b>自己的默认值</b>
 * （模型 {@code display.head} / {@code display.fixed} 里写的那个 scale）。
 * 例：默认 1.55 的皮肤，界面按 {@code +} 走到 1.5 时再点一下会直接落到 1.55，不会到 1.6。</p>
 *
 * <p>为什么单独抽一个纯函数类：这里全是算术，不碰 IO、不碰 Minecraft，
 * 门禁脚本 {@code tools/Test-CratePoolWrite.ps1} 可以直接编译它做断言
 * （和 {@link com.pifu.compat.RedRosterRules} 同一套办法）。</p>
 *
 * <p>「解除上限」的开关是<b>服务端配置</b> {@code config/pifu-server.json} 里的
 * {@code placementUncapped}（默认 false），给服主临时摆大件用；打开后本机允许到
 * {@link #UNCAPPED_MAX}，其它玩家那边照旧受各自默认值约束。</p>
 */
public final class PlacementLimits {

    /** 缩放下限（和界面原来的 0.1 一致）。 */
    public static final float MIN_SCALE = 0.1F;

    /** 解除上限后的硬顶：和网络层 {@link PlacementSnapshot#SCALE_MAX} 同口径。 */
    public static final float UNCAPPED_MAX = 8.0F;

    private PlacementLimits() {
    }

    /**
     * 把「默认值」规范成可用的上限。默认值缺失（0）或离谱时按 1.0 处理 ——
     * 和 {@code PlacementRenderer.applyDelta} 里 {@code base[6] == 0 ? 1.0 : base[6]} 保持一致。
     */
    public static float saneCap(float cap) {
        if (!Float.isFinite(cap) || cap <= 0.0F) {
            return 1.0F;
        }
        return cap;
    }

    /** 当前允许的最大缩放。 */
    public static float maxScale(float cap, boolean uncapped) {
        float sane = saneCap(cap);
        return uncapped ? Math.max(UNCAPPED_MAX, sane) : sane;
    }

    /** 夹到 {@code [MIN_SCALE, maxScale(cap, uncapped)]}。 */
    public static float clampScale(float value, float cap, boolean uncapped) {
        float max = maxScale(cap, uncapped);
        if (!Float.isFinite(value)) {
            return max;
        }
        return Math.max(MIN_SCALE, Math.min(max, value));
    }

    /**
     * 界面 {@code +/-} 用的步进：加过头时<b>直接顶到上限</b>（服主 2026-11-20 定：</p>
     * 「比如 1.55 是默认的，刚好加到 1.5，再点一下加，就直接到 1.55」）。
     *
     * @param value     当前值
     * @param delta     步长（负数是减）
     * @param cap       这件皮肤的默认值
     * @param uncapped  是否解除了上限
     */
    public static float nudgeScale(float value, float delta, float cap, boolean uncapped) {
        float max = maxScale(cap, uncapped);
        float base = Float.isFinite(value) ? Math.max(MIN_SCALE, Math.min(max, value)) : max;
        float next = base + delta;
        if (delta > 0.0F && next > max) {
            next = max;
        }
        return Math.max(MIN_SCALE, Math.min(max, next));
    }

    /** 值是否已经顶到上限（界面用来提示「已经是默认大小了」）。 */
    public static boolean atCap(float value, float cap, boolean uncapped) {
        return value >= maxScale(cap, uncapped) - 1.0E-4F;
    }
}
