/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  io.wifi.starrailexpress.api.ChargeableItem
 *  io.wifi.starrailexpress.api.ChargeableItemRegistry
 *  net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents
 *  net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents
 *  net.fabricmc.loader.api.FabricLoader
 *  net.minecraft.net.minecraft.world.InteractionHand
 *  net.minecraft.net.minecraft.world.entity.HumanoidArm
 *  net.minecraft.net.minecraft.world.entity.player.Player
 *  net.minecraft.net.minecraft.world.item.Item
 *  net.minecraft.net.minecraft.client.multiplayer.ClientLevel
 *  net.minecraft.net.minecraft.client.player.AbstractClientPlayer
 */
package com.pifu.client.tacz;

import com.pifu.client.tacz.PifuTaczSkins;
import com.pifu.client.tacz.McsKnifeModels;
import com.pifu.client.tacz.McsKnifeRig;
import com.pifu.client.tacz.McsKnifeTimeline;
import java.util.HashMap;
import java.util.Map;
import java.util.UUID;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.Item;
import net.minecraft.client.multiplayer.ClientLevel;
import net.minecraft.client.player.AbstractClientPlayer;

public final class McsKnifeAnimation {
    /** 官方刀蓄力时长（tick）；带二维相机效果时官方是 4，这里取 8。 */
    private static final int CHARGE_TICKS = 8;

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("pifu/tacz");
    private static long lastTrace;
    private static final Map<UUID, State> STATES = new HashMap<UUID, State>();
    private static net.minecraft.client.multiplayer.ClientLevel level;

    private McsKnifeAnimation() {
    }

    public static void register() {
        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level != level) {
                STATES.clear();
                level = client.level;
            }
            if (level == null || client.isPaused()) {
                return;
            }
            STATES.entrySet().removeIf(entry -> {
                net.minecraft.client.player.AbstractClientPlayer p;
                net.minecraft.world.entity.player.Player patt0$temp = level.getPlayerByUUID((UUID)entry.getKey());
                return !(patt0$temp instanceof net.minecraft.client.player.AbstractClientPlayer) || !McsKnifeAnimation.active(p = (net.minecraft.client.player.AbstractClientPlayer)patt0$temp);
            });
            for (net.minecraft.client.player.AbstractClientPlayer player : level.players()) {
                State state;
                if (!McsKnifeAnimation.active(player) || (state = McsKnifeAnimation.state(player)) == null) continue;
                boolean using = player.isUsingItem() && player.getUsedItemHand() == net.minecraft.world.InteractionHand.MAIN_HAND;
                state.timeline.tick(using, using ? player.getTicksUsingItem() : 0, using ? McsKnifeAnimation.chargeDuration(player) : 8, player.swinging && player.swingingArm == net.minecraft.world.InteractionHand.MAIN_HAND, player.swingTime);
            }
        });
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            STATES.clear();
            level = null;
        });
    }

    private static boolean active(net.minecraft.client.player.AbstractClientPlayer player) {
        return player.isAlive() && !player.isSpectator() && PifuTaczSkins.id(player.getMainHandItem()) != null;
    }

    private static int chargeDuration(net.minecraft.client.player.AbstractClientPlayer player) {
        return FabricLoader.getInstance().isModLoaded("starrailexpress") ? UpstreamCharge.duration(player) : 8;
    }

    public static McsKnifeTimeline.Frame frame(net.minecraft.client.player.AbstractClientPlayer player, float partial) {
        if (!McsKnifeAnimation.active(player)) {
            return McsKnifeTimeline.Frame.IDLE;
        }
        State state = McsKnifeAnimation.state(player);
        McsKnifeTimeline.Frame f = state == null ? McsKnifeTimeline.Frame.IDLE : state.timeline.frame(partial);
        McsKnifeAnimation.trace(player, f);
        return f;
    }

    private static void trace(net.minecraft.client.player.AbstractClientPlayer player, McsKnifeTimeline.Frame f) {
        long now = System.currentTimeMillis();
        if (now - lastTrace < 1000L) {
            return;
        }
        lastTrace = now;
        LOGGER.info("tacz: frame clip={} t={} using={} swinging={} anim={}", f.clip(), String.format("%.2f", f.seconds()),
                player.isUsingItem(), player.swinging, String.format("%.2f", player.getAttackAnim(0.0f)));
    }

    private static State state(net.minecraft.client.player.AbstractClientPlayer player) {
        String id = PifuTaczSkins.id(player.getMainHandItem());
        McsKnifeRig rig = McsKnifeModels.rig(id);
        if (rig == null) {
            return null;
        }
        State state = STATES.get(player.getUUID());
        if (state == null || !state.matches(player, id)) {
            state = new State(player, id, rig);
            STATES.put(player.getUUID(), state);
        }
        return state;
    }

    private static final class UpstreamCharge {
        private UpstreamCharge() {
        }

        static int duration(net.minecraft.client.player.AbstractClientPlayer player) {
            
            return 8;
        }
    }

    private static final class State {
        final String skin;
        final net.minecraft.world.item.Item item;
        final int slot;
        final net.minecraft.world.entity.HumanoidArm arm;
        final McsKnifeRig rig;
        final McsKnifeTimeline timeline;

        State(net.minecraft.client.player.AbstractClientPlayer player, String skin, McsKnifeRig rig) {
            this.skin = skin;
            this.rig = rig;
            this.item = player.getMainHandItem().getItem();
            this.slot = player.getInventory().selected;
            this.arm = player.getMainArm();
            this.timeline = new McsKnifeTimeline(rig.source().duration("draw"), rig.source().duration("melee_push"), rig.source().duration("inspect"));
        }

        boolean matches(net.minecraft.client.player.AbstractClientPlayer player, String id) {
            return this.skin.equals(id) && this.item == player.getMainHandItem().getItem() && this.slot == player.getInventory().selected && this.arm == player.getMainArm() && this.rig == McsKnifeModels.rig(id);
        }
    }
}

