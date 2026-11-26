/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.mojang.blaze3d.vertex.PoseStack
 *  com.mojang.blaze3d.vertex.VertexConsumer
 *  javax.annotation.Nonnull
 *  javax.annotation.Nullable
 *  net.minecraft.client.renderer.LightTexture
 *  net.minecraft.world.item.ItemDisplayContext
 */
package com.pifu.knife.client.model;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pifu.knife.client.model.IFunctionalRenderer;
import com.pifu.knife.client.model.bedrock.BedrockPart;
import java.util.function.Function;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.item.ItemDisplayContext;

public class FunctionalBedrockPart
extends BedrockPart {
    public Function<BedrockPart, IFunctionalRenderer> functionalRenderer;

    public FunctionalBedrockPart(Function<BedrockPart, IFunctionalRenderer> functionalRenderer, String name) {
        super(name);
        this.functionalRenderer = functionalRenderer;
    }

    public FunctionalBedrockPart(Function<BedrockPart, IFunctionalRenderer> functionalRenderer, BedrockPart part) {
        super(part.name);
        this.cubes.addAll(part.cubes);
        this.children.addAll(part.children);
        this.x = part.x;
        this.y = part.y;
        this.z = part.z;
        this.xRot = part.xRot;
        this.yRot = part.yRot;
        this.zRot = part.zRot;
        this.offsetX = part.offsetX;
        this.offsetY = part.offsetY;
        this.offsetZ = part.offsetZ;
        this.visible = part.visible;
        this.mirror = part.mirror;
        this.setInitRotationAngle(part.getInitRotX(), part.getInitRotY(), part.getInitRotZ());
        this.xScale = part.xScale;
        this.yScale = part.yScale;
        this.zScale = part.zScale;
        this.functionalRenderer = functionalRenderer;
    }

    @Override
    public void render(PoseStack poseStack, ItemDisplayContext transformType, VertexConsumer consumer, int light, int overlay, float red, float green, float blue, float alpha) {
        int cubePackedLight = light;
        if (this.illuminated) {
            cubePackedLight = LightTexture.pack((int)15, (int)15);
        }
        poseStack.pushPose();
        this.translateAndRotateAndScale(poseStack);
        if (this.functionalRenderer != null) {
            IFunctionalRenderer renderer = this.functionalRenderer.apply(this);
            if (renderer != null) {
                renderer.render(poseStack, consumer, transformType, cubePackedLight, overlay);
            } else if (this.visible) {
                super.compile(poseStack.last(), consumer, cubePackedLight, overlay, red, green, blue, alpha);
                for (BedrockPart part : this.children) {
                    part.render(poseStack, transformType, consumer, cubePackedLight, overlay, red, green, blue, alpha);
                }
            }
        } else if (this.visible) {
            super.compile(poseStack.last(), consumer, cubePackedLight, overlay, red, green, blue, alpha);
            for (BedrockPart part : this.children) {
                part.render(poseStack, transformType, consumer, cubePackedLight, overlay, red, green, blue, alpha);
            }
        }
        poseStack.popPose();
    }
}

