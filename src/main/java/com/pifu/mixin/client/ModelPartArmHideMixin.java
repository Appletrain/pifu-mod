package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pifu.client.tacz.FirstPersonArms;
import net.minecraft.client.model.geom.ModelPart;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * Skips the arm roots of the player model while {@link FirstPersonArms} says so
 * (first person + local player + bone driven knife in hand). Cancelling the arm
 * also skips its child parts (sleeves), so nothing of the vanilla arm is left.
 */
@Mixin(ModelPart.class)
public abstract class ModelPartArmHideMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void pifu$skipArmInFirstPerson(
            PoseStack poseStack,
            VertexConsumer buffer,
            int packedLight,
            int packedOverlay,
            CallbackInfo ci) {
        if (FirstPersonArms.shouldHide((ModelPart) (Object) this)) {
            ci.cancel();
        }
    }
}
