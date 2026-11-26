package com.pifu.client;

import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.pifu.compat.ServerConfig;
import com.pifu.placement.PlacementSnapshot;
import com.pifu.placement.PlacementStore;
import com.pifu.placement.net.PlacementNet;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayNetworking;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

import java.util.HashMap;
import java.util.Map;
import java.util.UUID;

/**
 * 自定义摆放的<b>客户端</b>接收端（2026-11-15 新增）：
 * 收服务端广播的全量快照、缓存别的玩家的摆放、把自己的保存上传上去。
 *
 * <p>兼容策略：只有收到服务器的 {@link PlacementNet.Hello} 之后才允许发包。
 * 服务器还是老版 pifu（不认识这些包）时客户端什么都不发，功能自动退回「只在本机生效」，
 * 不会被服务器当成未知包踢掉。</p>
 */
public final class PlacementNetClient {

    private static final Map<UUID, PlacementSnapshot> REMOTE = new HashMap<>();

    private static boolean hello;
    private static boolean pushedOwn;

    /** 服务端下发的「解除缩放上限」开关（2026-11-20）。 */
    private static boolean uncapped;
    private static boolean uncappedKnown;

    private PlacementNetClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(PlacementNet.HELLO,
                (payload, context) -> context.client().execute(() -> hello = true));
        ClientPlayNetworking.registerGlobalReceiver(PlacementNet.SYNC,
                (payload, context) -> context.client().execute(() -> onSync(payload.json())));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            REMOTE.clear();
            hello = false;
            pushedOwn = false;
            uncappedKnown = false;
            uncapped = false;
        });
    }

    /** 服务端是否支持同步（收到过 Hello）。 */
    public static boolean canSync() {
        return hello;
    }

    /**
     * 缩放上限是否被解除（2026-11-20）：服主在服务端 {@code config/pifu-server.json} 里
     * 开 {@code placementUncapped}，客户端进服后会随 Sync 包拿到；还没连上服务器
     * （单人游戏）时读本机同名配置文件。
     */
    public static boolean uncapped() {
        return uncappedKnown ? uncapped : ServerConfig.placementUncapped();
    }

    /** 别的玩家的摆放；没有就返回 {@code null}。 */
    public static PlacementSnapshot remote(UUID player) {
        return REMOTE.get(player);
    }

    /** 把自己当前的状态发给服务器（保存按钮 / 进服首次迁移时调用）。 */
    public static void sendOwn() {
        if (!hello) {
            return;
        }
        try {
            if (!ClientPlayNetworking.canSend(PlacementNet.UPDATE)) {
                return;
            }
            ClientPlayNetworking.send(new PlacementNet.Update(PlacementStore.snapshot().encode()));
        } catch (RuntimeException ex) {
            com.pifu.Hats.LOGGER.warn("[pifu] 自定义摆放上传失败：{}", ex.toString());
        }
    }

    private static void onSync(String json) {
        Map<UUID, PlacementSnapshot> parsed = new HashMap<>();
        try {
            JsonObject root = JsonParser.parseString(json).getAsJsonObject();
            // 服务端配置（2026-11-20）：放在 players 之前解析，这样空快照也能拿到开关
            if (root.has("uncapped") && root.get("uncapped").isJsonPrimitive()) {
                uncapped = root.get("uncapped").getAsBoolean();
                uncappedKnown = true;
            }
            JsonObject players = root.getAsJsonObject("players");
            if (players != null) {
                for (Map.Entry<String, JsonElement> entry : players.entrySet()) {
                    if (entry.getValue() == null || !entry.getValue().isJsonPrimitive()) {
                        continue;
                    }
                    PlacementSnapshot snapshot = PlacementSnapshot.parse(entry.getValue().getAsString());
                    if (snapshot != null) {
                        parsed.put(UUID.fromString(entry.getKey()), snapshot);
                    }
                }
            }
        } catch (RuntimeException ex) {
            return;
        }
        REMOTE.clear();
        REMOTE.putAll(parsed);

        LocalPlayer self = Minecraft.getInstance().player;
        if (self == null) {
            return;
        }
        PlacementSnapshot mine = parsed.get(self.getUUID());
        if (mine != null) {
            // 服务器已经存过我的状态 → 以它为准（正在编辑中的本地改动不覆盖）
            if (!PlacementStore.isDirty() && !PlacementStore.snapshot().encode().equals(mine.encode())) {
                PlacementStore.adopt(mine);
            }
        } else if (!pushedOwn) {
            // 服务器还没有我的记录 → 把本机这份传上去（老玩家第一次连新版服务器的迁移）
            pushedOwn = true;
            sendOwn();
        }
    }
}
