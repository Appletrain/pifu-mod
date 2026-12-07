package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.client.tacz.FirstPersonArms;
import com.pifu.knife.client.McsKnifeAssets;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 第一人称（含 First Person Model 这类"第一人称也画自己"的模组）里，
 * 手里拿着 tacz 骨骼刀皮时，跳过原版左右手臂的绘制 —— 手臂由
 * {@code com.pifu.client.tacz.McsKnifeRenderer} 自绘（与作者的 habitrain_skins 行为一致）。
 */
@Mixin(PlayerRenderer.class)
public abstract class FirstPersonArmsMixin {

    @Inject(method = "render", at = @At("HEAD"))
    private void pifu$beginHideArms(
            AbstractClientPlayer player,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            CallbackInfo ci) {
        if (!FirstPersonArms.isFirstPersonBodyPass(player)) {
            return;
        }
        // 第一人称真实身体渲染（FirstPersonModel 开启并正在绘制本机身体）+ 手里是 MCS 骨骼武器：
        // 把模型手臂与外层袖子藏掉，手臂由我们自己的 McsKnifeRenderer 从 righthand_pos / lefthand_pos 骨画。
        // 衣柜 / 物品栏 / 自定义摆放等 GUI 3D 纸娃娃预览里 isFirstPersonBodyPass 为 false，绝不误伤手臂与手持武器。
        if (McsKnifeAssets.skinIdOf(player.getMainHandItem()) == null
                && McsKnifeAssets.skinIdOf(player.getOffhandItem()) == null) {
            return;
        }
        FirstPersonArms.begin(((PlayerRenderer) (Object) this).getModel());
    }

    @Inject(method = "render", at = @At("RETURN"))
    private void pifu$endHideArms(
            AbstractClientPlayer player,
            float entityYaw,
            float partialTick,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            CallbackInfo ci) {
        FirstPersonArms.end();
    }
}
