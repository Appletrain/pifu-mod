/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.mojang.blaze3d.vertex.PoseStack
 *  com.mojang.blaze3d.vertex.PoseStack$Pose
 *  com.mojang.blaze3d.vertex.VertexConsumer
 *  com.mojang.math.Axis
 *  it.unimi.dsi.fastutil.objects.ObjectArrayList
 *  it.unimi.dsi.fastutil.objects.ObjectList
 *  javax.annotation.Nullable
 *  net.minecraft.client.renderer.LightTexture
 *  net.minecraft.world.item.ItemDisplayContext
 *  net.minecraftforge.api.distmarker.Dist
 *  net.minecraftforge.api.distmarker.OnlyIn
 *  org.joml.Quaternionf
 */
package com.pifu.knife.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.pifu.knife.client.model.bedrock.BedrockCube;
import it.unimi.dsi.fastutil.objects.ObjectArrayList;
import it.unimi.dsi.fastutil.objects.ObjectList;
import java.util.Random;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Quaternionf;

public class BedrockPart {
    public final String name;
    public final ObjectList<BedrockCube> cubes = new ObjectArrayList();
    public final ObjectList<BedrockPart> children = new ObjectArrayList();
    public float x;
    public float y;
    public float z;
    public float xRot;
    public float yRot;
    public float zRot;
    public float offsetX;
    public float offsetY;
    public float offsetZ;
    public boolean visible = true;
    public boolean illuminated = false;
    public boolean mirror;
    public Quaternionf additionalQuaternion = new Quaternionf(0.0f, 0.0f, 0.0f, 1.0f);
    public float xScale = 1.0f;
    public float yScale = 1.0f;
    public float zScale = 1.0f;
    protected BedrockPart parent;
    private float initRotX;
    private float initRotY;
    private float initRotZ;
    /** 缓存静态绑定旋转四元数（Rz·Ry·Rx），避免每帧调用 Axis.*.rotation 分配 3 个 Quaternionf。 */
    private float cachedRx = Float.NaN;
    private float cachedRy;
    private float cachedRz;
    private Quaternionf cachedStaticRot;

    public BedrockPart(String name) {
        this.name = name;
    }

    public void setPos(float x, float y, float z) {
        this.x = x;
        this.y = y;
        this.z = z;
    }

    public void render(PoseStack poseStack, ItemDisplayContext transformType, VertexConsumer consumer, int light, int overlay) {
        this.render(poseStack, transformType, consumer, light, overlay, 1.0f, 1.0f, 1.0f, 1.0f);
    }

    public void render(PoseStack poseStack, ItemDisplayContext transformType, VertexConsumer consumer, int light, int overlay, float red, float green, float blue, float alpha) {
        if (!this.visible || (this.cubes.isEmpty() && this.children.isEmpty())) {
            return;
        }
        int cubePackedLight = this.illuminated ? LightTexture.pack(15, 15) : light;
        poseStack.pushPose();
        this.translateAndRotateAndScale(poseStack);
        if (!this.cubes.isEmpty()) {
            this.compile(poseStack.last(), consumer, cubePackedLight, overlay, red, green, blue, alpha);
        }
        for (int i = 0, n = this.children.size(); i < n; i++) {
            this.children.get(i).render(poseStack, transformType, consumer, cubePackedLight, overlay, red, green, blue, alpha);
        }
        poseStack.popPose();
    }

    public void translateAndRotateAndScale(PoseStack poseStack) {
        float tx = this.offsetX + this.x * 0.0625f;
        float ty = this.offsetY + this.y * 0.0625f;
        float tz = this.offsetZ + this.z * 0.0625f;
        if (tx != 0.0f || ty != 0.0f || tz != 0.0f) {
            poseStack.translate(tx, ty, tz);
        }
        if (this.zRot != 0.0f || this.yRot != 0.0f || this.xRot != 0.0f) {
            if (this.cachedStaticRot == null || this.cachedRx != this.xRot || this.cachedRy != this.yRot || this.cachedRz != this.zRot) {
                if (this.cachedStaticRot == null) {
                    this.cachedStaticRot = new Quaternionf();
                } else {
                    this.cachedStaticRot.identity();
                }
                if (this.zRot != 0.0f) {
                    this.cachedStaticRot.rotateZ(this.zRot);
                }
                if (this.yRot != 0.0f) {
                    this.cachedStaticRot.rotateY(this.yRot);
                }
                if (this.xRot != 0.0f) {
                    this.cachedStaticRot.rotateX(this.xRot);
                }
                this.cachedRx = this.xRot;
                this.cachedRy = this.yRot;
                this.cachedRz = this.zRot;
            }
            poseStack.mulPose(this.cachedStaticRot);
        }
        Quaternionf aq = this.additionalQuaternion;
        if (aq.x != 0.0f || aq.y != 0.0f || aq.z != 0.0f || aq.w != 1.0f) {
            poseStack.mulPose(aq);
        }
        if (this.xScale != 1.0f || this.yScale != 1.0f || this.zScale != 1.0f) {
            poseStack.scale(this.xScale, this.yScale, this.zScale);
        }
    }

    public void compile(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay, float red, float green, float blue, float alpha) {
        for (int i = 0, n = this.cubes.size(); i < n; i++) {
            this.cubes.get(i).compile(pose, consumer, light, overlay, red, green, blue, alpha);
        }
    }

    public BedrockCube getRandomCube(Random random) {
        return (BedrockCube)this.cubes.get(random.nextInt(this.cubes.size()));
    }

    public boolean isEmpty() {
        return this.cubes.isEmpty();
    }

    public void setInitRotationAngle(float x, float y, float z) {
        this.initRotX = x;
        this.initRotY = y;
        this.initRotZ = z;
    }

    public float getInitRotX() {
        return this.initRotX;
    }

    public float getInitRotY() {
        return this.initRotY;
    }

    public float getInitRotZ() {
        return this.initRotZ;
    }

    public void addChild(BedrockPart model) {
        this.children.add(model);
    }

    public BedrockPart getParent() {
        return this.parent;
    }
}

