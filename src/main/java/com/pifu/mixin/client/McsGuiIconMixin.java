package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.client.tacz.McsKnifeModels;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.ModifyVariable;

/**
 * 2026-11-06: the tacz knives draw a bone-driven 3D model in hand, but the inventory / wardrobe slot
 * should show the flat icon the source pack ships ({@code slot_texture}). Both live in the same item
 * model, so in the {@code GUI} context we hand vanilla the plain base model instead -- it is
 * {@code item/generated} + {@code layer0}, i.e. exactly that icon.
 */
@Mixin(ItemRenderer.class)
public abstract class McsGuiIconMixin {

    @ModifyVariable(
            method = "render",
            at = @At("HEAD"),
            argsOnly = true,
            index = 8
    )
    private BakedModel pifu$flatIconInGui(
            BakedModel model,
            ItemStack stack,
            ItemDisplayContext context,
            boolean leftHand,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int light,
            int overlay
    ) {
        if (context == ItemDisplayContext.GUI && model instanceof McsKnifeModels boneDriven) {
            return boneDriven.base();
        }
        return model;
    }
}
