package com.pifu.placement.net;

import com.pifu.placement.PlacementSnapshot;
import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 自定义摆放网络协议 v2（结构化二进制 + 进服单播在线快照 + 变更/离服增量包）。
 *
 * <ul>
 *   <li>{@link Hello}（S→C）：握手并下发服务端 {@code placementUncapped} 配置；</li>
 *   <li>{@link Sync}（S→C）：进服单播，仅包含当前在线玩家的有效快照；</li>
 *   <li>{@link Delta}（S→C）：单个玩家上线或修改摆放时的增量广播（~100 字节）；</li>
 *   <li>{@link Remove}（S→C）：单个玩家离服或清空摆放时的轻量移除包（16 字节）；</li>
 *   <li>{@link Update}（C→S）：玩家保存时上传自己的二进制快照。</li>
 * </ul>
 */
public final class PlacementNet {

    /** 单次在线快照最多解码的在线人数上限（防异常包内存放大）。 */
    public static final int MAX_SYNC_PLAYERS = 2048;

    public static final CustomPacketPayload.Type<Hello> HELLO =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pifu", "placement_hello_v2"));
    public static final CustomPacketPayload.Type<Sync> SYNC =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pifu", "placement_sync_v2"));
    public static final CustomPacketPayload.Type<Delta> DELTA =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pifu", "placement_delta_v2"));
    public static final CustomPacketPayload.Type<Remove> REMOVE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pifu", "placement_remove_v2"));
    public static final CustomPacketPayload.Type<Update> UPDATE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pifu", "placement_update_v2"));

    public static final StreamCodec<FriendlyByteBuf, Hello> HELLO_CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeBoolean(payload.uncapped()),
            buf -> new Hello(buf.readBoolean())
    );

    public static final StreamCodec<FriendlyByteBuf, Sync> SYNC_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeBoolean(payload.uncapped());
                Map<UUID, PlacementSnapshot> map = payload.players();
                int count = Math.min(map.size(), MAX_SYNC_PLAYERS);
                buf.writeVarInt(count);
                int written = 0;
                for (Map.Entry<UUID, PlacementSnapshot> entry : map.entrySet()) {
                    if (written++ >= count) {
                        break;
                    }
                    buf.writeUUID(entry.getKey());
                    entry.getValue().writeBuf(buf);
                }
            },
            buf -> {
                boolean uncapped = buf.readBoolean();
                int count = Math.max(0, Math.min(buf.readVarInt(), MAX_SYNC_PLAYERS));
                Map<UUID, PlacementSnapshot> map = new HashMap<>(Math.max(16, count * 2));
                for (int i = 0; i < count; i++) {
                    UUID uuid = buf.readUUID();
                    PlacementSnapshot snapshot = PlacementSnapshot.readBuf(buf);
                    map.put(uuid, snapshot);
                }
                return new Sync(uncapped, map);
            }
    );

    public static final StreamCodec<FriendlyByteBuf, Delta> DELTA_CODEC = StreamCodec.of(
            (buf, payload) -> {
                buf.writeUUID(payload.player());
                payload.snapshot().writeBuf(buf);
            },
            buf -> new Delta(buf.readUUID(), PlacementSnapshot.readBuf(buf))
    );

    public static final StreamCodec<FriendlyByteBuf, Remove> REMOVE_CODEC = StreamCodec.of(
            (buf, payload) -> buf.writeUUID(payload.player()),
            buf -> new Remove(buf.readUUID())
    );

    public static final StreamCodec<FriendlyByteBuf, Update> UPDATE_CODEC = StreamCodec.of(
            (buf, payload) -> payload.snapshot().writeBuf(buf),
            buf -> new Update(PlacementSnapshot.readBuf(buf))
    );

    private PlacementNet() {
    }

    /** 两端都要调（放在 common 入口里），只登记类型、不注册接收器。 */
    public static void registerPayloads() {
        PayloadTypeRegistry.playS2C().register(HELLO, HELLO_CODEC);
        PayloadTypeRegistry.playS2C().register(SYNC, SYNC_CODEC);
        PayloadTypeRegistry.playS2C().register(DELTA, DELTA_CODEC);
        PayloadTypeRegistry.playS2C().register(REMOVE, REMOVE_CODEC);
        PayloadTypeRegistry.playC2S().register(UPDATE, UPDATE_CODEC);
    }

    public record Hello(boolean uncapped) implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return HELLO;
        }
    }

    public record Sync(boolean uncapped, Map<UUID, PlacementSnapshot> players) implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return SYNC;
        }
    }

    public record Delta(UUID player, PlacementSnapshot snapshot) implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return DELTA;
        }
    }

    public record Remove(UUID player) implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return REMOVE;
        }
    }

    public record Update(PlacementSnapshot snapshot) implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return UPDATE;
        }
    }
}
