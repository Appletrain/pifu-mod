package com.pifu.laowu;

import com.habitrain.lottery.api.player.HabiSkinPlayerApi;
import com.pifu.common.registry.PifuSounds;
import io.wifi.starrailexpress.contract.combat.PlayerEliminationEvents;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.PlayerLookup;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.protocol.game.ClientboundSoundEntityPacket;
import net.minecraft.network.protocol.game.ClientboundSoundPacket;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import org.jetbrains.annotations.Nullable;

import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 老吴围巾（hat/pifu_laowu_scarf，金色品质帽子）专属交互与音效事件：
 * <ul>
 *     <li>原版受击（受到原版伤害，不含游戏内击杀/破盾；内置 5 秒冷却）：随机播放持续跟随佩戴者的
 *         「哈气1 / 哈气2」，并同步触发围巾橘猫哈气动画；</li>
 *     <li>游戏内死亡（{@link PlayerEliminationEvents#AFTER_KILL}，不含原版死亡）：向佩戴者本人与附近旁观者播放「老吴」（活着的玩家听不到）；</li>
 *     <li>游戏内击杀（{@link PlayerEliminationEvents#AFTER_KILL}，不含原版击杀）：向被击杀者本人与附近旁观者播放「老吴」（活着的玩家听不到）。</li>
 * </ul>
 */
public final class LaowuScarfEvents {
    public static final String HAT_ID = "pifu_laowu_scarf";
    public static final ResourceLocation HAT_ITEM_ID = ResourceLocation.fromNamespaceAndPath("hats", HAT_ID);

    /** 原版受击哈气内置冷却（5 秒 = 100 tick） */
    private static final long HISS_COOLDOWN_TICKS = 100L;

    private static final Map<UUID, Long> LAST_HISS_TICK = new ConcurrentHashMap<>();

    private LaowuScarfEvents() {
    }

    public static void register() {
        // 1. 原版受击（游戏内击杀与破盾不走 LivingEntity.hurt，不会触发）：
        //    随机播放持续跟随佩戴者的哈气1/哈气2 + 触发围巾猫哈气动画（内置 5s 冷却）
        ServerLivingEntityEvents.AFTER_DAMAGE.register((entity, source, baseDamageTaken, damageTaken, blocked) -> {
            if (!(entity instanceof ServerPlayer victim) || victim.isSpectator()) {
                return;
            }
            if (blocked || (damageTaken <= 0.0F && baseDamageTaken <= 0.0F)) {
                return;
            }
            if (!isWearingLaowuScarf(victim)) {
                return;
            }

            long now = victim.level().getGameTime();
            Long last = LAST_HISS_TICK.get(victim.getUUID());
            if (last != null && now - last < HISS_COOLDOWN_TICKS) {
                return;
            }
            LAST_HISS_TICK.put(victim.getUUID(), now);

            SoundEvent hissSound = victim.getRandom().nextBoolean()
                    ? PifuSounds.LAOWU_SCARF_HISS_1
                    : PifuSounds.LAOWU_SCARF_HISS_2;
            ServerLevel serverLevel = victim.serverLevel();
            // 实体绑定音效包（ClientboundSoundEntityPacket -> EntityBoundSoundInstance），持续跟随佩戴者移动
            serverLevel.playSound(
                    null,
                    victim,
                    hissSound,
                    SoundSource.PLAYERS,
                    1.0F,
                    1.0F
            );

            // 广播哈气动画包给佩戴者与所有追踪客户端
            Set<ServerPlayer> receivers = new HashSet<>();
            receivers.add(victim);
            receivers.addAll(PlayerLookup.tracking(victim));
            for (ServerPlayer receiver : receivers) {
                LaowuScarfHissNet.send(receiver, victim.getId());
            }
        });

        // 2. 仅监听游戏内淘汰/击杀事件（PlayerEliminationEvents.AFTER_KILL，不含原版死亡与破盾）
        PlayerEliminationEvents.AFTER_KILL.register(result -> {
            if (result != null) {
                handleGameDeathOrKill(result.victim(), result.killer());
            }
        });

        // 3. 玩家离线清理冷却表
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) ->
                LAST_HISS_TICK.remove(handler.getPlayer().getUUID()));
    }

    public static void resetForServerStop() {
        LAST_HISS_TICK.clear();
    }

    private static void handleGameDeathOrKill(@Nullable Player victim, @Nullable Player killer) {
        if (!(victim instanceof ServerPlayer serverVictim)) {
            return;
        }
        boolean victimWearing = isWearingLaowuScarf(serverVictim);
        boolean killerWearing = killer != null && killer != serverVictim && isWearingLaowuScarf(killer);
        if (!victimWearing && !killerWearing) {
            return;
        }

        long seed = serverVictim.getRandom().nextLong();
        var soundHolder = BuiltInRegistries.SOUND_EVENT.wrapAsHolder(PifuSounds.LAOWU_SCARF_HURT);
        ClientboundSoundEntityPacket entityPacket = new ClientboundSoundEntityPacket(
                soundHolder,
                SoundSource.PLAYERS,
                serverVictim,
                1.0F,
                1.0F,
                seed
        );
        // 1. 发给目标本人（佩戴者死亡时为佩戴者；佩戴者击杀他人时为被击杀者），跟随其移动
        serverVictim.connection.send(entityPacket);

        // 2. 发给附近范围内的旁观者（活着的玩家完全听不到）
        double range = PifuSounds.LAOWU_SCARF_HURT.getRange(1.0F);
        double rangeSq = range * range;
        Set<ServerPlayer> tracking = new HashSet<>(PlayerLookup.tracking(serverVictim));
        ClientboundSoundPacket posPacket = null;
        for (ServerPlayer other : serverVictim.serverLevel().players()) {
            if (other == serverVictim || !other.isSpectator()) {
                continue;
            }
            if (other.distanceToSqr(serverVictim) > rangeSq) {
                continue;
            }
            if (tracking.contains(other)) {
                other.connection.send(entityPacket);
            } else {
                if (posPacket == null) {
                    posPacket = new ClientboundSoundPacket(
                            soundHolder,
                            SoundSource.PLAYERS,
                            serverVictim.getX(),
                            serverVictim.getY(),
                            serverVictim.getZ(),
                            1.0F,
                            1.0F,
                            seed
                    );
                }
                other.connection.send(posPacket);
            }
        }
    }

    public static boolean isWearingLaowuScarf(@Nullable Player player) {
        if (player == null) {
            return false;
        }
        try {
            String equipped = HabiSkinPlayerApi.equipped(player.getUUID(), "hat");
            if (HAT_ID.equals(equipped)) {
                return true;
            }
        } catch (Throwable ignored) {
            // 宿主 API 未就绪时回退头盔槽判定
        }
        ItemStack head = player.getItemBySlot(EquipmentSlot.HEAD);
        return !head.isEmpty() && HAT_ITEM_ID.equals(BuiltInRegistries.ITEM.getKey(head.getItem()));
    }
}
