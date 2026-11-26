package com.pifu.client.sbm;

import com.github.mcmodderanchor.simplebedrockmodel.v1.client.model.HandedBedrockModel;
import com.github.mcmodderanchor.simplebedrockmodel.v1.common.model.BedrockBone;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * 用 SBM 的 {@link HandedBedrockModel} 画 MCS2 刀（数据原样，不换算）。
 *
 * <p>三种上下文，两套定位：</p>
 * <ul>
 *   <li><b>第三人称 / fixed / ground</b> —— 直接用 SBM 自己的
 *       {@code BedrockModelBase#applyTransform}，它把 {@code thirdperson_hand} / {@code fixed} /
 *       {@code ground} 骨的世界变换求逆后应用。这和 TaCZ 的
 *       {@code GunItemRenderer#applyPositioningNodeTransform} 是同一套数学（TaCZ 的
 *       {@code 1.5 - y/16} 只是补偿它根骨存的是 {@code 24 - pivot.y}）。</li>
 *   <li><b>第一人称</b> —— SBM 会去找 {@code firstperson_hand} 骨，而 MCS2 的 5 个 geo
 *       <b>都没有</b>这根骨（只有 {@code views → idle_view / iron_view}）。所以这里照抄 TaCZ
 *       {@code FirstPersonRenderGunEvent#applyFirstPersonPositioningTransform} 的做法：
 *       {@code translate(0,1.5,0) · rotZ(180) · inverse(idle_view) · translate(0,-1.5,0)}。</li>
 * </ul>
 *
 * <p>{@code HandedBedrockModel} 会把 {@code lefthand_pos} / {@code righthand_pos} 两根"占位手骨"
 * 藏起来，改画原版第一人称手臂（TaCZ 的 {@code LeftHandRender}/{@code RightHandRender} 同一思路），
 * 所以 {@code setRenderHand} 只在第一人称打开，否则第三人称会额外挂一条手臂。</p>
 */
public final class SbmKnifeGeoRenderer {

    /** 第一人称整体的微调（单位：格）。先给 0，实机对照后再调。 */
    private static final float FP_OFFSET_X = 0.0F;
    private static final float FP_OFFSET_Y = 0.0F;
    private static final float FP_OFFSET_Z = 0.0F;

    private SbmKnifeGeoRenderer() {
    }

    /**
     * 画出这一叠物品。返回 false 表示"这次不归我管"，调用方继续走原版。
     */
    public static boolean render(ItemStack stack, ItemDisplayContext ctx, PoseStack poseStack,
                                 MultiBufferSource bufferSource, int light, int overlay) {
        if (ctx == ItemDisplayContext.GUI || ctx == ItemDisplayContext.HEAD) {
            // GUI 用物品模型自带的图标，HEAD 保持原版
            return false;
        }
        HandedBedrockModel model = SbmKnifeModels.modelFor(stack);
        ResourceLocation texture = SbmKnifeModels.textureOf(stack);
        if (model == null || texture == null) {
            return false;
        }
        boolean firstPerson = ctx == ItemDisplayContext.FIRST_PERSON_RIGHT_HAND
                || ctx == ItemDisplayContext.FIRST_PERSON_LEFT_HAND;
        model.setRenderHand(firstPerson);
        poseStack.pushPose();
        try {
            if (firstPerson) {
                applyFirstPerson(poseStack, model);
            } else {
                if (ctx == ItemDisplayContext.GROUND) {
                    poseStack.translate(0.5, 0.3125, 0.5);
                } else {
                    poseStack.translate(0.5, 0.5, 0.5);
                }
                model.applyTransform(poseStack, ctx);
            }
            model.renderToBuffer(poseStack, bufferSource.getBuffer(RenderType.entityCutoutNoCull(texture)),
                    light, overlay);
        } finally {
            poseStack.popPose();
        }
        return true;
    }

    /** TaCZ 第一人称定位：idle_view 骨的逆变换（照抄，不做近似）。 */
    private static void applyFirstPerson(PoseStack poseStack, HandedBedrockModel model) {
        poseStack.translate(FP_OFFSET_X, 1.5 + FP_OFFSET_Y, FP_OFFSET_Z);
        poseStack.mulPose(Axis.ZP.rotationDegrees(180.0F));
        BedrockBone idleView = model.getBone("idle_view");
        if (idleView != null) {
            poseStack.mulPose(idleView.getGlobalTransform().invert());
        }
        poseStack.translate(0.0F, -1.5F, 0.0F);
    }
}
