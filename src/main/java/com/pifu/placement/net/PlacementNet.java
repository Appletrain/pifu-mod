package com.pifu.placement.net;

import net.fabricmc.fabric.api.networking.v1.PayloadTypeRegistry;
import net.minecraft.network.FriendlyByteBuf;
import net.minecraft.network.codec.StreamCodec;
import net.minecraft.network.protocol.common.custom.CustomPacketPayload;
import net.minecraft.resources.ResourceLocation;

/**
 * 自定义摆放的网络包（2026-11-15 新增，为了「别人也能看到」）。
 *
 * <p>三个包，都用一段 JSON 字符串承载（{@link com.pifu.placement.PlacementSnapshot#encode()}）：
 * <ul>
 *   <li>{@link Hello}（S→C）：告诉客户端「这个服务器支持同步」。<b>客户端只有收到它才会发包</b>，
 *       所以服务器还是老版 pifu 时，客户端自动退回「只在本机生效」，不会因为未知包被踢。</li>
 *   <li>{@link Sync}（S→C）：全量快照，{@code {"players":{"&lt;uuid&gt;":"&lt;快照JSON字符串&gt;"}}}。</li>
 *   <li>{@link Update}（C→S）：玩家自己保存时上传的那一份。</li>
 * </ul>
 *
 * <p>注意：1.21.1 的接口叫 {@link CustomPacketPayload}（不是 1.21.2+ 的 CustomPayload），
 * 类型用 {@code CustomPacketPayload.Type}。</p>
 */
public final class PlacementNet {

    /** 单个包的 JSON 上限（全量快照可能带几十个玩家）。 */
    public static final int MAX_JSON = 262144;

    public static final CustomPacketPayload.Type<Hello> HELLO =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pifu", "placement_hello"));
    public static final CustomPacketPayload.Type<Sync> SYNC =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pifu", "placement_sync"));
    public static final CustomPacketPayload.Type<Update> UPDATE =
            new CustomPacketPayload.Type<>(ResourceLocation.fromNamespaceAndPath("pifu", "placement_update"));

    public static final StreamCodec<FriendlyByteBuf, Hello> HELLO_CODEC =
            StreamCodec.of((buffer, payload) -> {
            }, buffer -> new Hello());
    public static final StreamCodec<FriendlyByteBuf, Sync> SYNC_CODEC =
            StreamCodec.of((buffer, payload) -> buffer.writeUtf(payload.json(), MAX_JSON),
                    buffer -> new Sync(buffer.readUtf(MAX_JSON)));
    public static final StreamCodec<FriendlyByteBuf, Update> UPDATE_CODEC =
            StreamCodec.of((buffer, payload) -> buffer.writeUtf(payload.json(), MAX_JSON),
                    buffer -> new Update(buffer.readUtf(MAX_JSON)));

    private PlacementNet() {
    }

    /** 两端都要调（放在 common 入口里），只登记类型、不注册接收器。 */
    public static void registerPayloads() {
        PayloadTypeRegistry.playS2C().register(HELLO, HELLO_CODEC);
        PayloadTypeRegistry.playS2C().register(SYNC, SYNC_CODEC);
        PayloadTypeRegistry.playC2S().register(UPDATE, UPDATE_CODEC);
    }

    /** 「这个服务器会同步」的握手包。 */
    public record Hello() implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return HELLO;
        }
    }

    /** 全量快照。 */
    public record Sync(String json) implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return SYNC;
        }
    }

    /** 玩家自己的状态上传。 */
    public record Update(String json) implements CustomPacketPayload {
        @Override
        public CustomPacketPayload.Type<? extends CustomPacketPayload> type() {
            return UPDATE;
        }
    }
}
