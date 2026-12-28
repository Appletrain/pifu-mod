package com.pifu.laowu;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerPlayer;

/** 老吴围巾受击哈气动画同步包。 */
public final class LaowuScarfHissNet {
    public static final CustomPacketPayload.Type<Hiss> HISS = new CustomPacketPayload.Type<>(
            ResourceLocation.fromNamespaceAndPath("pifu", "laowu_scarf_hiss_v1"));
    public static final StreamCodec<FriendlyByteBuf, Hiss> CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeVarInt(payload.targetEntityId()),
            buf -> new Hiss(buf.readVarInt()));

    private LaowuScarfHissNet() {
    }

    public static void registerPayload() {
        PayloadTypeRegistry.playS2C().register(HISS, CODEC);
    }

    public static void send(ServerPlayer recipient, int targetEntityId) {
        if (ServerPlayNetworking.canSend(recipient, HISS)) {
            ServerPlayNetworking.send(recipient, new Hiss(targetEntityId));
        }
    }

    public record Hiss(int targetEntityId) implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return HISS;
        }
    }
}
