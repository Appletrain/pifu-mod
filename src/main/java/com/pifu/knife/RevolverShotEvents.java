package com.pifu.knife;

import com.habitrain.lottery.api.skin.SkinItems;
import com.habitrain.lottery.api.skin.SkinSounds;
import com.pifu.knife.net.RevolverShotNet;
import io.wifi.starrailexpress.contract.combat.WeaponCombatEvents;
import io.wifi.starrailexpress.contract.combat.WeaponCombatEvents.FireVerdict;
import io.wifi.starrailexpress.contract.combat.WeaponCombatEvents.GunFireContext;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.level.ServerPlayer;

import java.util.HashMap;
import java.util.Iterator;
import java.util.Map;

/** 服务端枪击事件把 Rsh12 / A-Y / 紫晶银纹 R46 等骨骼左轮的动画与专属枪声同步给附近客户端。 */
public final class RevolverShotEvents {
    private static final String RSH12_ENTRY = "revolver/pifu_rsh12";
    private static final String AYY_DEAGLE_ENTRY = "revolver/pifu_ayy_deagle";
    /** 紫晶银纹·玩家右手 R46：第三人称射击/换弹需要服务端广播开火事件。 */
    private static final String VIOLET_SILVER_PREFIX = "revolver/pifu_mcs_violet_silver";
    private static final long MAX_TRACK_AGE_TICKS = 200L;
    private static final Map<GunFireContext, Long> CUSTOM_SOUND_SHOTS = new HashMap<>();

    private RevolverShotEvents() {
    }

    public static void register() {
        WeaponCombatEvents.BEFORE_GUN_FIRE.register(WeaponCombatEvents.PHASE_DEFAULT,
                RevolverShotEvents::beforeGunFire);
        WeaponCombatEvents.AFTER_GUN_FIRED.register(WeaponCombatEvents.PHASE_DEFAULT,
                RevolverShotEvents::afterGunFired);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> CUSTOM_SOUND_SHOTS.clear());
    }

    private static FireVerdict beforeGunFire(GunFireContext context, FireVerdict.Proceed current) {
        if (!isRsh12(context) || current.suppressSound() || !customSoundEnabled(context)) {
            return current;
        }
        pruneExpired(context.serverGameTime());
        CUSTOM_SOUND_SHOTS.put(context, context.serverGameTime());
        return new FireVerdict.Proceed(current.resolvedTarget(), true, current.suppressMuzzleFlash(),
                current.suppressTracer(), current.consumeAmmoOrDurability(), current.cooldownMultiplier(),
                current.dropBrokenWeaponOnMiss());
    }

    private static void afterGunFired(GunFireContext context, FireVerdict.Proceed applied, boolean targetEliminated) {
        boolean customSound = CUSTOM_SOUND_SHOTS.remove(context) != null;
        if (isRsh12(context)) {
            broadcast(context, customSound && applied.suppressSound());
        }
    }

    private static void broadcast(GunFireContext context, boolean customSound) {
        ServerPlayer shooter = context.shooter();
        var level = shooter.serverLevel();
        for (ServerPlayer viewer : level.players()) {
            if (viewer.distanceToSqr(shooter) <= 64.0 * 64.0
                    && net.fabricmc.fabric.api.networking.v1.ServerPlayNetworking.canSend(viewer, RevolverShotNet.SHOT)) {
                RevolverShotNet.send(viewer, shooter.getUUID(), customSound,
                        shooter.getX(), shooter.getEyeY(), shooter.getZ());
            }
        }
    }

    private static boolean isRsh12(GunFireContext context) {
        if (context.kind() != WeaponCombatEvents.GunKind.REVOLVER) {
            return false;
        }
        String entry = SkinItems.entryOf(context.weaponStack());
        return RSH12_ENTRY.equals(entry) || AYY_DEAGLE_ENTRY.equals(entry)
                || (entry != null && entry.startsWith(VIOLET_SILVER_PREFIX));
    }

    private static boolean customSoundEnabled(GunFireContext context) {
        try {
            String entry = SkinItems.entryOf(context.weaponStack());
            if (entry == null || !entry.startsWith("revolver/")) {
                return false;
            }
            String id = entry.substring("revolver/".length());
            return SkinSounds.supports("revolver", id)
                    && SkinSounds.isEnabled(context.weaponStack());
        } catch (RuntimeException ex) {
            return false;
        }
    }

    private static void pruneExpired(long serverGameTime) {
        if (CUSTOM_SOUND_SHOTS.size() < 64) {
            return;
        }
        Iterator<Map.Entry<GunFireContext, Long>> iterator = CUSTOM_SOUND_SHOTS.entrySet().iterator();
        while (iterator.hasNext()) {
            if (serverGameTime - iterator.next().getValue() > MAX_TRACK_AGE_TICKS) {
                iterator.remove();
            }
        }
    }
}
