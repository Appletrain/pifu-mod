package com.pifu.knife.client;

import com.pifu.Config;
import com.pifu.knife.net.RevolverShotNet;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

/** 接收服务端权威枪击状态，驱动本机可见的第三人称动作和自定义枪声（支持 Rsh12 三态枪声、A-Y 沙鹰与紫晶银纹 R46）。 */
public final class RevolverShotNetClient {
    private static final ResourceLocation RSH12_SHOT =
            ResourceLocation.fromNamespaceAndPath("pifu", "rsh12/rsh12_shoot");
    private static final ResourceLocation RSH12_SHOT_PROTO =
            ResourceLocation.fromNamespaceAndPath("pifu", "rsh12/rsh12_shoot_proto");
    private static final ResourceLocation AYY_DEAGLE_SHOT =
            ResourceLocation.fromNamespaceAndPath("pifu", "ayy_deagle/deagle_fire");
    /** 紫晶银纹·玩家右手 R46 的独立 shoot 音效（换弹时额外渲染真实左手）。 */
    private static final ResourceLocation VIOLET_SILVER_R46_SHOT =
            ResourceLocation.fromNamespaceAndPath("pifu", "violet_silver_r46/shoot");

    private RevolverShotNetClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(RevolverShotNet.SHOT, (payload, context) ->
                context.client().execute(() -> onShot(payload)));
    }

    private static void onShot(RevolverShotNet.Shot payload) {
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return;
        }
        Player shooter = mc.level.getPlayerByUUID(payload.shooter());
        String skinId = null;
        if (shooter != null) {
            RevolverThirdPersonPose.recordShot(shooter);
            skinId = McsKnifeAssets.skinIdOf(shooter.getMainHandItem());
        }
        if (payload.customSound()) {
            ResourceLocation soundId = resolveShotSound(skinId);
            if (soundId != null) {
                mc.getSoundManager().play(new SimpleSoundInstance(
                        soundId, SoundSource.PLAYERS, 1.0f, 1.0f,
                        net.minecraft.client.resources.sounds.SoundInstance.createUnseededRandom(),
                        false, 0, net.minecraft.client.resources.sounds.SoundInstance.Attenuation.LINEAR,
                        payload.x(), payload.y(), payload.z(), false));
            }
        }
    }

    private static ResourceLocation resolveShotSound(String skinId) {
        if ("pifu_ayy_deagle".equals(skinId)) {
            return AYY_DEAGLE_SHOT;
        }
        if ("pifu_mcs_violet_silver_r46".equals(skinId)) {
            return VIOLET_SILVER_R46_SHOT;
        }
        int mode = Math.floorMod(Config.rsh12SoundMode, 3);
        if (mode == 0) {
            return null;
        }
        return mode == 2 ? RSH12_SHOT_PROTO : RSH12_SHOT;
    }
}
