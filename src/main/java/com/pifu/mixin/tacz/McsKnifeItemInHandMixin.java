/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.net.minecraft.world.InteractionHand
 *  net.minecraft.net.minecraft.world.item.ItemStack
 *  net.minecraft.com.mojang.blaze3d.vertex.PoseStack
 *  net.minecraft.net.minecraft.client.renderer.MultiBufferSource
 *  net.minecraft.net.minecraft.client.player.AbstractClientPlayer
 *  net.minecraft.net.minecraft.client.renderer.ItemInHandRenderer
 *  org.spongepowered.asm.mixin.Mixin
 *  org.spongepowered.asm.mixin.injection.At
 *  org.spongepowered.asm.mixin.injection.Inject
 *  org.spongepowered.asm.mixin.injection.callback.CallbackInfo
 */
package com.pifu.mixin.tacz;
import com.pifu.client.tacz.McsKnifeModels;
import com.pifu.client.tacz.McsKnifeRenderer;
import com.pifu.client.tacz.PifuTaczSkins;

import net.minecraft.world.InteractionHand;
import net.minecraft.world.item.ItemStack;
import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.ItemInHandRenderer;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

@Mixin(value={net.minecraft.client.renderer.ItemInHandRenderer.class}, priority=850)
public abstract class McsKnifeItemInHandMixin {
    @Inject(method={"renderArmWithItem"}, at={@At(value="HEAD")}, cancellable=true)
    private void habitrain_skins$mcsKnife(net.minecraft.client.player.AbstractClientPlayer player, float partial, float pitch, net.minecraft.world.InteractionHand hand, float swing, net.minecraft.world.item.ItemStack stack, float equip, com.mojang.blaze3d.vertex.PoseStack poses, net.minecraft.client.renderer.MultiBufferSource buffers, int light, CallbackInfo ci) {
        String id = PifuTaczSkins.id(player.getMainHandItem());
        if (id == null) {
            return;
        }
        // 走 SBM 链路的那几把由 SbmFirstPersonMixin 负责，别两边都画。
        if (com.pifu.client.sbm.SbmKnifeModels.isSbm(id)) {
            return;
        }
        if (hand == net.minecraft.world.InteractionHand.MAIN_HAND) {
            if (McsKnifeRenderer.firstPerson(player, partial, poses, buffers, light)) {
            com.pifu.client.tacz.McsKnifeModels.logFirstPerson(id);
                ci.cancel();
            }
        } else if (stack.isEmpty() && McsKnifeModels.rig(id) != null && player.isAlive() && !player.isSpectator()) {
            ci.cancel();
        }
    }

    /**
     * 第二条路径：有的模组（真实第一人称 / 动作类）会直接调 renderPlayerArm 画原版手臂，
     * 那条不经过 renderArmWithItem，所以这里单独拦一次。
     */
    @Inject(method={"renderPlayerArm"}, at={@At(value="HEAD")}, cancellable=true)
    private void habitrain_skins$pifuNoVanillaArm(com.mojang.blaze3d.vertex.PoseStack poses,
                                                 net.minecraft.client.renderer.MultiBufferSource buffers,
                                                 int light, float equip, float swing,
                                                 net.minecraft.world.entity.HumanoidArm arm,
                                                 org.spongepowered.asm.mixin.injection.callback.CallbackInfo ci) {
        net.minecraft.client.player.AbstractClientPlayer player = net.minecraft.client.Minecraft.getInstance().player;
        if (player != null && PifuTaczSkins.id(player.getMainHandItem()) != null) {
            ci.cancel();
        }
    }
}
