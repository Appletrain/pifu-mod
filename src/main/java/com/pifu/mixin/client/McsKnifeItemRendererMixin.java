package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.knife.client.McsKnifeRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * tacz 类刀皮（MCS2 刀包 / DF 包）的世界内渲染：交给 {@link McsKnifeRenderer} 用 TaCZ 的
 * bedrock 模型 + 姿势节点绘制，取消原版物品模型。
 *
 * <p><b>2026-11-09 重新登记</b>：服主在"A/B/C 三案"里选了 <b>A（TaCZ 原生第三人称 3D）</b>，
 * 所以这里把渲染交给 {@code renderWorld}，定位只用 {@code thirdperson_hand}／{@code fixed}／
 * {@code ground} 节点 + TaCZ 默认缩放（0.6 / 0.6 / 1.2），不再叠加物品模型的 {@code display}。</p>
 *
 * <p>{@code ItemRenderer#render} 在 1.21.1 是 8 参，最后一个是 {@code BakedModel}。</p>
 */
@Mixin(ItemRenderer.class)
public abstract class McsKnifeItemRendererMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void pifu$renderMcsKnife(ItemStack stack, ItemDisplayContext context, boolean leftHand, PoseStack poseStack,
            MultiBufferSource bufferSource, int light, int overlay, BakedModel baseModel, CallbackInfo ci) {
        try {
            if (McsKnifeRenderer.renderWorld(stack, context, poseStack, bufferSource, light, overlay)) {
                ci.cancel();
            }
        } catch (Throwable throwable) {
            // 渲染异常绝不能传染到整个物品渲染流程，但第一次必须留下证据（实机排查全靠这条）。
            if (!McsKnifeItemRendererMixin.LOGGED) {
                McsKnifeItemRendererMixin.LOGGED = true;
                com.pifu.knife.KnifeLog.LOGGER.error("mcs knife world render failed (context {})", context,
                        throwable);
            }
        }
    }

    /** 只记录第一次异常，避免每帧刷屏。 */
    private static boolean LOGGED;
}
