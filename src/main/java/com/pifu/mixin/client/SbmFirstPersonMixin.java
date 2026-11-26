package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.client.sbm.SbmKnifeGeoRenderer;
import com.pifu.client.sbm.SbmKnifeModels;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * MCS2 刀的<b>第一人称</b>：接管 {@code ItemInHandRenderer#renderArmWithItem}。
 *
 * <p>为什么不用 SBM 的官方第一人称入口？因为那条入口要求给物品注册一个
 * {@code DynamicItemRenderer}（{@code BuiltinItemRendererRegistry}），而刀是主 mod 的
 * <b>共用物品</b>（所有刀皮肤同一个 Item）—— 一旦注册，别的刀皮肤也会被我们的渲染器接管、
 * 变成一张平面图标。TaCZ 也是这么绕的：它自己接 {@code RenderHandEvent}。</p>
 *
 * <p>注入点必须是 {@code renderArmWithItem}（10 参）的 HEAD —— 此时 poseStack 已经在
 * "手持位姿"坐标系里（{@code renderHandsWithItems} 已经 translate 到手上），
 * TaCZ 的 {@code translate(0,1.5,0) · rotZ180 · inverse(idle_view)} 正是这个坐标系下的数。</p>
 */
@Mixin(ItemInHandRenderer.class)
public abstract class SbmFirstPersonMixin {

    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void pifu$renderSbmKnifeFirstPerson(AbstractClientPlayer player, float partialTicks, float pitch,
                                                InteractionHand hand, float swingProgress, ItemStack stack,
                                                float equipProgress, PoseStack poseStack,
                                                MultiBufferSource bufferSource, int packedLight, CallbackInfo ci) {
        if (hand == InteractionHand.MAIN_HAND) {
            if (!SbmKnifeModels.isSbmStack(stack)) {
                return;
            }
            try {
                if (SbmKnifeGeoRenderer.render(stack, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, poseStack,
                        bufferSource, packedLight, net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY)) {
                    ci.cancel();
                }
            } catch (Throwable ignored) {
                // 见 SbmItemRendererMixin：这条链路不许把异常漏出去。
            }
            return;
        }
        // 副手：主手是 SBM 刀时不画副手（SBM 模型自己带了手）
        ItemStack mainHand = player.getMainHandItem();
        if (stack.isEmpty() && SbmKnifeModels.isSbmStack(mainHand)) {
            ci.cancel();
        }
    }

    /** 原版手臂也别画：{@code HandedBedrockModel} 已在 righthand_pos/lefthand_pos 骨上画了手臂。 */
    @Inject(method = "renderPlayerArm", at = @At("HEAD"), cancellable = true)
    private void pifu$noVanillaArmForSbm(PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
                                         float equipProgress, float swingProgress, HumanoidArm arm,
                                         CallbackInfo ci) {
        var player = net.minecraft.client.Minecraft.getInstance().player;
        if (player != null && SbmKnifeModels.isSbmStack(player.getMainHandItem())) {
            ci.cancel();
        }
    }
}
