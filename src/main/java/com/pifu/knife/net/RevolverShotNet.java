package com.pifu.knife.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

import java.util.UUID;

/** Rsh12 开火视觉同步包。 */
public final class RevolverShotNet {
    public static final CustomPacketPayload.Type<Shot> SHOT = new CustomPacketPayload.Type<>(
            ResourceLocation.fromNamespaceAndPath("pifu", "revolver_shot_v1"));
    public static final StreamCodec<FriendlyByteBuf, Shot> CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeUUID(payload.shooter());
                buf.writeBoolean(payload.customSound());
                buf.writeDouble(payload.x());
                buf.writeDouble(payload.y());
                buf.writeDouble(payload.z());
            },
            buf -> new Shot(buf.readUUID(), buf.readBoolean(), buf.readDouble(), buf.readDouble(), buf.readDouble()));

    private RevolverShotNet() {
    }

    public static void registerPayload() {
        PayloadTypeRegistry.playS2C().register(SHOT, CODEC);
    }

    public static void send(ServerPlayer recipient, UUID shooter, boolean customSound, double x, double y, double z) {
        ServerPlayNetworking.send(recipient, new Shot(shooter, customSound, x, y, z));
    }

    public record Shot(UUID shooter, boolean customSound, double x, double y, double z)
            implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return SHOT;
        }
    }
}
