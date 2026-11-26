package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.client.tacz.FirstPersonArms;
import com.pifu.knife.client.McsKnifeAssets;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.ItemInHandLayer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 第一人称里"手里那把刀"的兜底：{@code ItemInHandLayer} 会在玩家手骨上再画一张 2D 物品贴图。
 * 我们自己已经在 {@code ItemInHandRenderer#renderArmWithItem} 里画了 3D 刀 + 手臂，
 * 所以在这个窗口内把 2D 那张取消掉，避免"一张贴图 + 一把 3D 刀"。
 *
 * <p>窗口判定用 {@link FirstPersonArms#isHiding()}（只在本机玩家、第一人称、手持 MCS 刀时为真），
 * 第三人称里别人的刀不受影响。</p>
 */
@Mixin(ItemInHandLayer.class)
public abstract class ItemInHandLayerFirstPersonMixin {

    @Inject(method = "renderArmWithItem", at = @At("HEAD"), cancellable = true)
    private void pifu$skipFirstPersonIcon(
            LivingEntity entity,
            ItemStack stack,
            ItemDisplayContext context,
            HumanoidArm arm,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            CallbackInfo ci) {
        if (!FirstPersonArms.isHiding()) {
            return;
        }
        if (McsKnifeAssets.skinIdOf(stack) == null) {
            return;
        }
        ci.cancel();
    }
}
