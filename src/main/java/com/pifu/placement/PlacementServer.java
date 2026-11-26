package com.pifu.placement;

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
 * 自定义摆放服务端（优化版）：
 * <ul>
 *   <li>进服仅向新玩家<b>单播</b>当前在线玩家的二进制快照，并向其他在线玩家广播该新人单条 Delta；</li>
 *   <li>更新仅广播单条 Delta（无变化跳过落盘与广播，并按玩家 500ms 速率限流）；</li>
 *   <li>离服仅广播 16 字节 Remove 包（只针对确实有摆放数据的玩家），永不重发全服历史存档；</li>
 *   <li>磁盘存档格式保持 {@code world/data/pifu_placements.dat} 100% 兼容旧存档。</li>
 * </ul>
 */
public final class PlacementServer {

    private static final String DATA_NAME = "pifu_placements";
    /** 单玩家 C2S 更新最小间隔（毫秒），防止脚本高频发包刷爆带宽与落盘。 */
    private static final long UPDATE_COOLDOWN_MS = 500L;
    private static final Map<UUID, Long> LAST_UPDATE_MS = new HashMap<>();

    private PlacementServer() {
    }

    public static void register() {
        ServerPlayNetworking.registerGlobalReceiver(PlacementNet.UPDATE, (payload, context) -> {
            ServerPlayer player = context.player();
            MinecraftServer server = context.server();
            server.execute(() -> handleUpdate(server, player, payload.snapshot()));
        });

        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer joining = handler.getPlayer();
            boolean uncapped = com.pifu.compat.ServerConfig.placementUncapped();
            Data data = data(server);

            if (ServerPlayNetworking.canSend(joining, PlacementNet.SYNC)) {
                ServerPlayNetworking.send(joining, new PlacementNet.Hello(uncapped));
                Map<UUID, PlacementSnapshot> online = collectOnlineSnapshots(server, data);
                ServerPlayNetworking.send(joining, new PlacementNet.Sync(uncapped, online));
            }

            // 通知其他在线玩家这位刚上线的玩家已有摆件（仅 1 条增量包）
            PlacementSnapshot own = data.snapshots.get(joining.getUUID());
            if (own != null && (!own.isEmpty() || own.hideEquipped())) {
                broadcastDeltaExcept(server, joining.getUUID(), own);
            }
        });

        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            UUID uuid = handler.getPlayer().getUUID();
            server.execute(() -> {
                LAST_UPDATE_MS.remove(uuid);
                Data data = data(server);
                if (data.snapshots.containsKey(uuid)) {
                    broadcastRemove(server, uuid);
                }
            });
        });
    }

    private static void handleUpdate(MinecraftServer server, ServerPlayer player, PlacementSnapshot incoming) {
        UUID uuid = player.getUUID();
        long now = System.currentTimeMillis();
        Long last = LAST_UPDATE_MS.get(uuid);
        if (last != null && now - last < UPDATE_COOLDOWN_MS) {
            return;
        }

        PlacementSnapshot snapshot = PlacementSnapshot.sanitize(incoming);
        if (snapshot == null) {
            com.pifu.Hats.LOGGER.warn("[pifu] 拒收来自 {} 的自定义摆放数据（格式或数值不合法）", player.getGameProfile().getName());
            return;
        }
        LAST_UPDATE_MS.put(uuid, now);

        Data data = data(server);
        boolean cleared = snapshot.isEmpty() && !snapshot.hideEquipped();
        PlacementSnapshot previous = data.snapshots.get(uuid);
        if (cleared) {
            if (previous == null) {
                return; // 原本就是空的，无需写盘与广播
            }
            data.snapshots.remove(uuid);
            data.setDirty();
            broadcastRemove(server, uuid);
            return;
        }

        if (snapshot.equals(previous)) {
            return; // 数据完全未变化，跳过落盘与广播
        }
        data.snapshots.put(uuid, snapshot);
        data.setDirty();
        broadcastDelta(server, uuid, snapshot);
    }

    private static Map<UUID, PlacementSnapshot> collectOnlineSnapshots(MinecraftServer server, Data data) {
        Map<UUID, PlacementSnapshot> online = new HashMap<>();
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID uuid = player.getUUID();
            PlacementSnapshot snap = data.snapshots.get(uuid);
            if (snap != null && (!snap.isEmpty() || snap.hideEquipped())) {
                online.put(uuid, snap);
            }
        }
        return online;
    }

    private static void broadcastDelta(MinecraftServer server, UUID subject, PlacementSnapshot snapshot) {
        PlacementNet.Delta packet = new PlacementNet.Delta(subject, snapshot);
        for (ServerPlayer target : server.getPlayerList().getPlayers()) {
            if (ServerPlayNetworking.canSend(target, PlacementNet.DELTA)) {
                ServerPlayNetworking.send(target, packet);
            }
        }
    }

    private static void broadcastDeltaExcept(MinecraftServer server, UUID subject, PlacementSnapshot snapshot) {
        PlacementNet.Delta packet = new PlacementNet.Delta(subject, snapshot);
        for (ServerPlayer target : server.getPlayerList().getPlayers()) {
            if (!target.getUUID().equals(subject) && ServerPlayNetworking.canSend(target, PlacementNet.DELTA)) {
                ServerPlayNetworking.send(target, packet);
            }
        }
    }

    private static void broadcastRemove(MinecraftServer server, UUID subject) {
        PlacementNet.Remove packet = new PlacementNet.Remove(subject);
        for (ServerPlayer target : server.getPlayerList().getPlayers()) {
            if (!target.getUUID().equals(subject) && ServerPlayNetworking.canSend(target, PlacementNet.REMOVE)) {
                ServerPlayNetworking.send(target, packet);
            }
        }
    }

    private static Data data(MinecraftServer server) {
        return server.overworld().getDataStorage().computeIfAbsent(Data.FACTORY, DATA_NAME);
    }

    /** 服务器世界存档：玩家 UUID → 解析后的 PlacementSnapshot（落盘仍用 JSON 兼容旧存档）。 */
    public static final class Data extends SavedData {

        public static final SavedData.Factory<Data> FACTORY =
                new SavedData.Factory<>(Data::new, Data::load, null);

        final Map<UUID, PlacementSnapshot> snapshots = new HashMap<>();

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
                    PlacementSnapshot parsed = PlacementSnapshot.sanitize(json);
                    if (parsed != null && (!parsed.isEmpty() || parsed.hideEquipped())) {
                        data.snapshots.put(UUID.fromString(uuid), parsed);
                    }
                } catch (RuntimeException ignored) {
                }
            }
            return data;
        }

        @Override
        public CompoundTag save(CompoundTag tag, HolderLookup.Provider registries) {
            ListTag list = new ListTag();
            for (Map.Entry<UUID, PlacementSnapshot> entry : this.snapshots.entrySet()) {
                CompoundTag item = new CompoundTag();
                item.putString("uuid", entry.getKey().toString());
                item.putString("json", entry.getValue().encode());
                list.add(item);
            }
            tag.put("players", list);
            return tag;
        }
    }
}
