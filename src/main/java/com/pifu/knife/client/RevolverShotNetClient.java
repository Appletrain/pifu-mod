package com.pifu.knife.client;

import com.pifu.knife.net.RevolverShotNet;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.player.Player;

/** 接收服务端权威枪击状态，驱动本机可见的第三人称动作和自定义枪声。 */
public final class RevolverShotNetClient {
    private static final net.minecraft.resources.ResourceLocation RSH12_SHOT =
            net.minecraft.resources.ResourceLocation.fromNamespaceAndPath("pifu", "rsh12/rsh12_shoot");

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
        if (shooter != null) {
            RevolverThirdPersonPose.recordShot(shooter);
        }
        if (payload.customSound()) {
            mc.getSoundManager().play(new SimpleSoundInstance(
                    RSH12_SHOT, SoundSource.PLAYERS, 1.0f, 1.0f,
                    net.minecraft.client.resources.sounds.SoundInstance.createUnseededRandom(),
                    false, 0, net.minecraft.client.resources.sounds.SoundInstance.Attenuation.LINEAR,
                    payload.x(), payload.y(), payload.z(), false));
        }
    }
}
