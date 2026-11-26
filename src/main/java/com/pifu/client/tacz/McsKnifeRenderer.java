/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.net.minecraft.client.renderer.entity.player.PlayerRenderer
 *  net.minecraft.net.minecraft.world.entity.Entity
 *  net.minecraft.net.minecraft.world.entity.HumanoidArm
 *  net.minecraft.net.minecraft.client.renderer.RenderType
 *  net.minecraft.net.minecraft.resources.ResourceLocation
 *  net.minecraft.net.minecraft.client.Minecraft
 *  net.minecraft.com.mojang.blaze3d.vertex.PoseStack
 *  net.minecraft.com.mojang.blaze3d.vertex.VertexConsumer
 *  net.minecraft.net.minecraft.client.renderer.MultiBufferSource
 *  net.minecraft.net.minecraft.client.renderer.texture.OverlayTexture
 *  net.minecraft.net.minecraft.client.player.AbstractClientPlayer
 *  net.minecraft.com.mojang.math.Axis
 *  org.joml.Matrix3f
 *  org.joml.Matrix3fc
 *  org.joml.Matrix4f
 *  org.joml.Matrix4fc
 *  org.joml.Vector3f
 *  org.joml.Vector3fc
 */
package com.pifu.client.tacz;

import com.pifu.client.tacz.PifuTaczSkins;
import com.pifu.client.tacz.McsKnifeAnimation;
import com.pifu.client.tacz.McsKnifeModels;
import com.pifu.client.tacz.McsKnifeRig;
import com.pifu.client.tacz.McsKnifeTimeline;
import com.pifu.client.tacz.UspRig;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.client.Minecraft;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.player.AbstractClientPlayer;
import com.mojang.math.Axis;
import org.joml.Matrix3f;
import org.joml.Matrix3fc;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class McsKnifeRenderer {
    private McsKnifeRenderer() {
    }

    public static boolean firstPerson(net.minecraft.client.player.AbstractClientPlayer player, float partial, com.mojang.blaze3d.vertex.PoseStack poses, net.minecraft.client.renderer.MultiBufferSource buffers, int light) {
        String id = PifuTaczSkins.id(player.getMainHandItem());
        McsKnifeRig rig = McsKnifeModels.rig(id);
        if (rig == null || !player.isAlive() || player.isSpectator()) {
            return false;
        }
        McsKnifeRenderer.renderPose(player, id, rig, McsKnifeAnimation.frame(player, partial), poses, buffers, light, player.getMainArm() == net.minecraft.world.entity.HumanoidArm.LEFT);
        return true;
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    public static void renderPose(net.minecraft.client.player.AbstractClientPlayer player, String id, McsKnifeRig rig, McsKnifeTimeline.Frame frame, com.mojang.blaze3d.vertex.PoseStack poses, net.minecraft.client.renderer.MultiBufferSource buffers, int light, boolean left) {
        Matrix4f[] bones = rig.pose(frame);
        poses.pushPose();
        try {
            if (left) {
                poses.scale(-1.0f, 1.0f, 1.0f);
            }
            poses.scale(0.0625f, 0.0625f, 0.0625f);
            McsKnifeRenderer.apply(poses, rig.source().firstPersonBasis());
            net.minecraft.resources.ResourceLocation texture = net.minecraft.resources.ResourceLocation.fromNamespaceAndPath((String)"starrailexpress", (String)("textures/item/skins/knife/" + id + ".png"));
            for (int i = 0; i < bones.length; ++i) {
                UspRig.Bone bone = rig.source().bones().get(i);
                if (bone.faces().isEmpty()) continue;
                poses.pushPose();
                try {
                    McsKnifeRenderer.apply(poses, bones[i]);
                    com.mojang.blaze3d.vertex.VertexConsumer consumer = buffers.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull((net.minecraft.resources.ResourceLocation)texture));
                    Matrix4f matrix = poses.last().pose();
                    Matrix3f normalMatrix = matrix.normal(new Matrix3f());
                    for (UspRig.Face face : bone.faces()) {
                        Vector3f normal = normalMatrix.transform(new Vector3f((Vector3fc)face.normal())).normalize();
                        for (float[] v : face.vertices()) {
                            consumer.addVertex(matrix, v[0], v[1], v[2]).setColor(-1).setUv(v[3], v[4]).setOverlay(net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY).setLight(light).setNormal(normal.x, normal.y, normal.z);
                        }
                    }
                    continue;
                }
                finally {
                    poses.popPose();
                }
            }
            if (!player.isInvisible()) {
                McsKnifeRenderer.arm(player, poses, buffers, light, bones[rig.source().index("righthand_pos")], left, true);
                if (player.getOffhandItem().isEmpty()) {
                    McsKnifeRenderer.arm(player, poses, buffers, light, bones[rig.source().index("lefthand_pos")], left, false);
                }
            }
        }
        finally {
            poses.popPose();
        }
    }

    /*
     * WARNING - Removed try catching itself - possible behaviour change.
     */
    private static void arm(net.minecraft.client.player.AbstractClientPlayer player, com.mojang.blaze3d.vertex.PoseStack poses, net.minecraft.client.renderer.MultiBufferSource buffers, int light, Matrix4f anchor, boolean mirror, boolean holding) {
        poses.pushPose();
        try {
            McsKnifeRenderer.apply(poses, anchor);
            poses.mulPose(com.mojang.math.Axis.ZP.rotationDegrees(180.0f));
            poses.scale(16.0f, 16.0f, 16.0f);
            if (mirror) {
                poses.scale(-1.0f, 1.0f, 1.0f);
            }
            poses.last().normal().set((Matrix3fc)poses.last().pose().normal(new Matrix3f()));
            net.minecraft.client.renderer.entity.player.PlayerRenderer renderer = (net.minecraft.client.renderer.entity.player.PlayerRenderer)(Object)net.minecraft.client.Minecraft.getInstance().getEntityRenderDispatcher().getRenderer(player);
            if (holding != mirror) {
                renderer.renderRightHand(poses, buffers, light, player);
            } else {
                renderer.renderLeftHand(poses, buffers, light, player);
            }
        }
        finally {
            poses.popPose();
        }
    }

    private static void apply(com.mojang.blaze3d.vertex.PoseStack poses, Matrix4f matrix) {
        poses.last().pose().mul((Matrix4fc)matrix);
        poses.last().normal().set((Matrix3fc)poses.last().pose().normal(new Matrix3f()));
    }
}

