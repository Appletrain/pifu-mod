package com.pifu.placement;

import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pifu.placement.net.PlacementNet;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.ListTag;
import net.minecraft.nbt.Tag;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.saveddata.SavedData;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 自定义摆放的<b>服务端</b>：存盘 + 校验 + 广播（2026-11-15 新增，为了「别人也能看到」）。
 *
 * <p>数据存在服务器世界存档里（{@code world/data/pifu_placements.dat}），每个玩家一条
 * {@link PlacementSnapshot} 的 JSON。玩家一进服就把全量快照广播一遍，之后任何人保存都会再广播一次，
 * 于是所有装了同版 pifu 的客户端看到的摆件与「隐藏原装备」状态完全一致。</p>
 *
 * <p>安全：客户端发来的 JSON 一律过 {@link PlacementSnapshot#sanitize(String)} —— 只接受
 * {@code hat/}、{@code back/} 两种皮肤键、数值在合理区间、最多 2 格、不许重复；
 * 不合法直接丢弃（只记一条日志），不写存档、不广播。</p>
 *
 * <p>只在 dedicated server 上初始化（见 {@code Hats#onInitialize} 的环境判断）；
 * 客户端自己不会加载这个类，客户端与服务端不匹配时客户端也不会发包（靠 Hello 握手）。</p>
 */
public final class PlacementServer {

    private static final String DATA_NAME = "pifu_placements";

    private PlacementServer() {
    }

    public static void register() {
        // C→S：玩家保存时上传自己的状态
        ServerPlayNetworking.registerGlobalReceiver(PlacementNet.UPDATE, (payload, context) -> {
            ServerPlayer player = context.player();
            MinecraftServer server = context.server();
            server.execute(() -> handleUpdate(server, player, payload.json()));
        });

        // 进服：先握手（告诉客户端「支持同步」），再广播全量
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (!ServerPlayNetworking.canSend(player, PlacementNet.SYNC)) {
                return;
            }
            ServerPlayNetworking.send(player, new PlacementNet.Hello());
            broadcast(server);
        });

        // 退服也要广播一次，免得别人身上还挂着已经离开的玩家的摆件
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                server.execute(() -> broadcast(server)));
    }

    private static void handleUpdate(MinecraftServer server, ServerPlayer player, String json) {
        PlacementSnapshot snapshot = PlacementSnapshot.sanitize(json);
        if (snapshot == null) {
            com.pifu.Hats.LOGGER.warn("[pifu] 拒收来自 {} 的自定义摆放数据（格式或数值不合法）", player.getGameProfile().getName());
            return;
        }
        Data data = data(server);
        if (snapshot.isEmpty() && !snapshot.hideEquipped()) {
            data.entries.remove(player.getUUID());
        } else {
            data.entries.put(player.getUUID(), snapshot.encode());
        }
        data.setDirty();
        broadcast(server);
    }

    private static void broadcast(MinecraftServer server) {
        String json = fullSnapshot(server);
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            if (ServerPlayNetworking.canSend(player, PlacementNet.SYNC)) {
                ServerPlayNetworking.send(player, new PlacementNet.Sync(json));
            }
        }
    }

    private static String fullSnapshot(MinecraftServer server) {
        JsonObject players = new JsonObject();
        for (Map.Entry<UUID, String> entry : data(server).entries.entrySet()) {
            players.addProperty(entry.getKey().toString(), entry.getValue());
        }
        JsonObject root = new JsonObject();
        root.add("players", players);
        // 服务端配置下发（2026-11-20）：客户端据此决定「缩放上限」是否解除
        root.addProperty("uncapped", com.pifu.compat.ServerConfig.placementUncapped());
        return root.toString();
    }

    private static Data data(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Data.FACTORY, DATA_NAME);
    }

    /** 服务器世界存档里的一小张表：玩家 UUID → 快照 JSON。 */
    public static final class Data extends SavedData {

        public static final SavedData.Factory<Data> FACTORY =
                new SavedData.Factory<>(Data::new, Data::load, null);

        final Map<UUID, String> entries = new HashMap<>();

        private static Data load(CompoundTag tag, HolderLookup.Provider registries) {
            Data data = new Data();
            ListTag list = tag.getList("players", Tag.TAG_COMPOUND);
            for (int i = 0; i < list.size(); i++) {
                CompoundTag entry = list.getCompound(i);
                String uuid = entry.getString("uuid");
                String json = entry.getString("json");
                if (uuid.isEmpty() || json.isEmpty()) {
                    continue;
                }
                try {
                    // 读盘时也过一遍校验：存档被手改坏也不会把客户端画崩
                    if (PlacementSnapshot.parse(json) != null) {
                        data.entries.put(UUID.fromString(uuid), json);
                    }
                } catch (RuntimeException ignored) {
                }
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Map.Entry<UUID, String> entry : this.entries.entrySet()) {
                CompoundTag item = new CompoundTag();
                item.putString("uuid", entry.getKey().toString());
                item.putString("json", entry.getValue());
                list.add(item);
            }
            tag.put("players", list);
            return tag;
        }
    }
}
