package com.pifu.client;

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
 * 自定义摆放的客户端接收端（v2 二进制增量同步）。
 */
public final class PlacementNetClient {

    private static final Map<UUID, PlacementSnapshot> REMOTE = new HashMap<>();

    private static boolean hello;
    private static boolean pushedOwn;
    private static boolean uncapped;
    private static boolean uncappedKnown;

    private PlacementNetClient() {
    }

    public static void register() {
        ClientPlayNetworking.registerGlobalReceiver(PlacementNet.HELLO,
                (payload, context) -> context.client().execute(() -> {
                    hello = true;
                    uncapped = payload.uncapped();
                    uncappedKnown = true;
                }));
        ClientPlayNetworking.registerGlobalReceiver(PlacementNet.SYNC,
                (payload, context) -> context.client().execute(() -> onSync(payload.uncapped(), payload.players())));
        ClientPlayNetworking.registerGlobalReceiver(PlacementNet.DELTA,
                (payload, context) -> context.client().execute(() -> onDelta(payload.player(), payload.snapshot())));
        ClientPlayNetworking.registerGlobalReceiver(PlacementNet.REMOVE,
                (payload, context) -> context.client().execute(() -> REMOTE.remove(payload.player())));
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            REMOTE.clear();
            hello = false;
            pushedOwn = false;
            uncappedKnown = false;
            uncapped = false;
        });
    }

    public static boolean canSync() {
        return hello;
    }

    public static boolean uncapped() {
        return uncappedKnown ? uncapped : ServerConfig.placementUncapped();
    }

    public static PlacementSnapshot remote(UUID player) {
        return REMOTE.get(player);
    }

    public static void sendOwn() {
        if (!hello) {
            return;
        }
        try {
            if (!ClientPlayNetworking.canSend(PlacementNet.UPDATE)) {
                return;
            }
            ClientPlayNetworking.send(new PlacementNet.Update(PlacementStore.snapshot()));
        } catch (RuntimeException ex) {
            com.pifu.Hats.LOGGER.warn("[pifu] 自定义摆放上传失败：{}", ex.toString());
        }
    }

    private static void onSync(boolean serverUncapped, Map<UUID, PlacementSnapshot> players) {
        uncapped = serverUncapped;
        uncappedKnown = true;
        REMOTE.clear();
        if (players != null) {
            REMOTE.putAll(players);
        }

        LocalPlayer self = Minecraft.getInstance().player;
        if (self == null) {
            return;
        }
        PlacementSnapshot mine = REMOTE.get(self.getUUID());
        if (mine != null) {
            if (!PlacementStore.isDirty() && !PlacementStore.snapshot().equals(mine)) {
                PlacementStore.adopt(mine);
            }
        } else if (!pushedOwn) {
            pushedOwn = true;
            PlacementSnapshot local = PlacementStore.snapshot();
            if (!local.isEmpty() || local.hideEquipped()) {
                sendOwn();
            }
        }
    }

    private static void onDelta(UUID uuid, PlacementSnapshot snapshot) {
        if (uuid == null || snapshot == null) {
            return;
        }
        REMOTE.put(uuid, snapshot);
        LocalPlayer self = Minecraft.getInstance().player;
        if (self != null && self.getUUID().equals(uuid)
                && !PlacementStore.isDirty() && !PlacementStore.snapshot().equals(snapshot)) {
            PlacementStore.adopt(snapshot);
        }
    }
}
