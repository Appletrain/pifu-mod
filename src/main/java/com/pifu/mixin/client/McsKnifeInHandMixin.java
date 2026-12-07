package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.knife.client.McsKnifeAssets;
import com.pifu.knife.client.McsKnifeRenderer;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * tacz 类刀皮的第一人称：整只手（刀 + 手臂）由 {@link McsKnifeRenderer} 接管，
 * 取消原版手臂/物品渲染，避免两套一起画。
 *
 * <p>1.21.1 签名：{@code renderArmWithItem} 10 参、{@code renderPlayerArm} 6 参。</p>
 */
@Mixin(ItemInHandRenderer.class)
public abstract class McsKnifeInHandMixin {

    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void pifu$renderKnifeArmWithItem(AbstractClientPlayer player, float partialTicks, float pitch,
            InteractionHand hand, float swingProgress, ItemStack stack, float equipProgress, PoseStack poseStack,
            MultiBufferSource bufferSource, int packedLight, CallbackInfo ci) {
        try {
            ItemStack mainHand = player.getMainHandItem();
            if (McsKnifeAssets.skinIdOf(mainHand) == null) {
                return;
            }
            if (hand == InteractionHand.MAIN_HAND) {
                if (McsKnifeRenderer.renderFirstPerson(mainHand, poseStack, bufferSource, packedLight, partialTicks)) {
                    ci.cancel();
                }
            } else if (stack.isEmpty() && McsKnifeAssets.entryOf(mainHand) != null) {
                // 主手是刀且骨骼模型可用时不再画空着的左手
                ci.cancel();
            }
        } catch (Throwable throwable) {
            if (!McsKnifeInHandMixin.LOGGED) {
                McsKnifeInHandMixin.LOGGED = true;
                com.pifu.knife.KnifeLog.LOGGER.error("mcs knife first person render failed", throwable);
            }
        }
    }

    @Inject(method = "renderPlayerArm", at = @At("HEAD"), cancellable = true)
    private void pifu$hideVanillaArm(PoseStack poseStack, MultiBufferSource bufferSource, int packedLight,
            float equipProgress, float swingProgress, HumanoidArm arm, CallbackInfo ci) {
        try {
            var player = Minecraft.getInstance().player;
            if (player == null) {
                return;
            }
            ItemStack mainHand = player.getMainHandItem();
            // 只有"确实由我们画手臂"时才取消原版手臂；资源加载失败就保留原版，避免空手。
            if (McsKnifeAssets.skinIdOf(mainHand) != null && McsKnifeAssets.entryOf(mainHand) != null) {
                ci.cancel();
            }
        } catch (Throwable throwable) {
            if (!McsKnifeInHandMixin.LOGGED) {
                McsKnifeInHandMixin.LOGGED = true;
                com.pifu.knife.KnifeLog.LOGGER.error("mcs knife arm hide failed", throwable);
            }
        }
    }

    /**
     * 第三人称的世界内物品渲染都从 {@code renderItem} 进（玩家/僵尸/盔甲架…），
     * 在这里记住"谁拿着这把刀"，动画才会跟着持有者本人走。
     */
    @Inject(method = "renderItem", at = @At("HEAD"))
    private void pifu$trackHolder(LivingEntity entity, ItemStack stack, net.minecraft.world.item.ItemDisplayContext context,
            boolean leftHand, PoseStack poseStack, MultiBufferSource bufferSource, int light, CallbackInfo ci) {
        McsKnifeRenderer.setAnimator(entity);
    }

    @Inject(method = "renderItem", at = @At("RETURN"))
    private void pifu$clearHolder(LivingEntity entity, ItemStack stack, net.minecraft.world.item.ItemDisplayContext context,
            boolean leftHand, PoseStack poseStack, MultiBufferSource bufferSource, int light, CallbackInfo ci) {
        McsKnifeRenderer.setAnimator(null);
    }

    /** 只记录第一次异常，避免每帧刷屏。 */
    private static boolean LOGGED;
}
