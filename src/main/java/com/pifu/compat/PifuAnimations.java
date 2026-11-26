package com.pifu.compat;

import com.habitrain.lottery.api.skin.SkinAnimation;
import com.habitrain.lottery.api.skin.SkinEffects;
import com.pifu.Hats;

import java.util.LinkedHashMap;
import java.util.Map;

/**
 * 动态皮肤适配：把"要动的皮肤"翻译成主 mod 的官方动画 API（{@link SkinAnimation}）。
 *
 * <h2>为什么用它的 API 而不是自己换模型</h2>
 * 2026-10-07 架构收敛前，本模组用"逐帧换模型"（{@code HatFrames} + {@code <id>__f1/__f2} 模型）
 * 表达动态效果 —— 那是第二套机制，且模型数、注册数、解锁数都会被它搅乱。收敛后改用主 mod 自带的
 * {@code SkinAnimation}：声明式（自转 / 摆动 / 浮动 / 呼吸），由主 mod 的
 * {@code SkinAnimationModels} 在渲染时包一层变换，本模组<b>零渲染代码</b>。
 *
 * <h2>可用参数（均为官方上限内，超界主 mod 会拒绝）</h2>
 * <ul>
 *   <li>{@code spin(SpinAxis, 度/tick)} —— 上限 180 度/tick；轴 {@code X/Y/Z}；</li>
 *   <li>{@code wobble(度, 周期tick)} —— 左右摆动，上限 45 度；</li>
 *   <li>{@code bob(单位, 周期tick)} —— 上下浮动，上限 8 单位；</li>
 *   <li>{@code pulse(幅度, 周期tick)} —— 呼吸缩放，取值范围 −0.9 ~ 4.0（0.06 = 放大 6%）；</li>
 *   <li>{@code slots(Slot...)} —— 生效槽位：{@code GUI / HELD / THROWN / FIXED / HEAD}
 *       （就是原版 ItemDisplayContext；帽子用 HEAD，手持武器用 HELD，物品栏图标用 GUI）。</li>
 * </ul>
 *
 * <h2>怎么加一条</h2>
 * 在下面的 {@link #HAT_ANIMATIONS} / {@link #WEAPON_ANIMATIONS} 里加一行即可 ——
 * 注册时由 {@link #registerAll()} 一次性挂上去，不需要改别处。
 *
 * <p><b>注意</b>：贴图帧动画（{@code .png.mcmeta}，例如 RGB 礼帽、终末之环的 30 帧旋转条）
 * 是原版能力，与这里无关，保持原样即可。</p>
 */
public final class PifuAnimations {

    /** 一条动画的声明（用官方 builder 翻译，字段与官方一一对应）。 */
    private record Spec(
            SkinAnimation.SpinAxis spinAxis,
            float spinDegreesPerTick,
            float wobbleDegrees,
            float wobblePeriodTicks,
            float bobUnits,
            float bobPeriodTicks,
            float pulseAmount,
            float pulsePeriodTicks,
            SkinAnimation.Slot[] slots) {
    }

    /**
     * 帽子（{@code type = "hat"}，键 = 帽子 id）。
     *
     * <p>目前只放了一条<b>保守试点</b>：{@code pifu_lengmou_gu}（冷眸蛊）原本用逐帧换模型做开合，
     * 那套机制已随收敛删除，这里用"轻微呼吸 + 轻微浮动"表达等效的"活着"感。
     * 幅度取很小（6% / 0.1 单位），不会让人觉得模型在抽搐；周期 60 tick（3 秒）。</p>
     */
    private static final Map<String, Spec> HAT_ANIMATIONS = new LinkedHashMap<>();

    /**
     * 武器（键 = {@code "<类型>/<id>"}，类型 = knife / revolver / bat / grenade）。
     *
     * <p>刻意留空：武器动效属于手感改动，等服主点名再加（改一行即可）。</p>
     */
    private static final Map<String, Spec> WEAPON_ANIMATIONS = new LinkedHashMap<>();

    static {
        // 试点：冷眸蛊（帽子，HEAD 槽）—— 呼吸 6% + 浮动 0.1 单位，周期 3 秒
        HAT_ANIMATIONS.put("pifu_lengmou_gu",
                new Spec(null, 0f, 0f, 0f, 0.1f, 60f, 0.06f, 60f,
                        new SkinAnimation.Slot[] {SkinAnimation.Slot.HEAD}));
    }

    private PifuAnimations() {
    }

    /**
     * 把所有声明的动画挂到主 mod 的皮肤效果系统上。
     *
     * <p>必须在皮肤注册<b>之后</b>调用：主 mod 的 {@code registerAnimation} 会检查皮肤是否存在
     * （未知 id 只记一条 warn，不会抛）。{@code PifuSkinRegistrar} 在注册完成后调用本方法。</p>
     */
    public static void registerAll() {
        int count = 0;
        for (Map.Entry<String, Spec> entry : HAT_ANIMATIONS.entrySet()) {
            if (register("hat", entry.getKey(), entry.getValue())) {
                count++;
            }
        }
        for (Map.Entry<String, Spec> entry : WEAPON_ANIMATIONS.entrySet()) {
            int slash = entry.getKey().indexOf('/');
            if (slash <= 0) {
                continue;
            }
            if (register(entry.getKey().substring(0, slash), entry.getKey().substring(slash + 1), entry.getValue())) {
                count++;
            }
        }
        if (count > 0) {
            Hats.LOGGER.info("[pifu] 动态皮肤适配：已用主模组 SkinAnimation 挂上 {} 条动画声明", count);
        }
    }

    private static boolean register(String type, String id, Spec spec) {
        try {
            SkinAnimation.Builder builder = SkinAnimation.builder();
            if (spec.spinAxis() != null && spec.spinDegreesPerTick() != 0f) {
                builder.spin(spec.spinAxis(), spec.spinDegreesPerTick());
            }
            if (spec.wobbleDegrees() != 0f) {
                builder.wobble(spec.wobbleDegrees(), Math.max(spec.wobblePeriodTicks(), 1f));
            }
            if (spec.bobUnits() != 0f) {
                builder.bob(spec.bobUnits(), Math.max(spec.bobPeriodTicks(), 1f));
            }
            if (spec.pulseAmount() != 0f) {
                builder.pulse(spec.pulseAmount(), Math.max(spec.pulsePeriodTicks(), 1f));
            }
            builder.slots(spec.slots());
            SkinEffects.registerAnimation(type, id, builder.build());
            return true;
        } catch (Throwable t) {
            // 参数越界 / 皮肤未注册：只记日志，绝不影响注册流程（最坏情况就是这条动画不生效）。
            Hats.LOGGER.warn("[pifu] 动画声明挂载失败：{}/{} —— {}", type, id, t.toString());
            return false;
        }
    }
}
