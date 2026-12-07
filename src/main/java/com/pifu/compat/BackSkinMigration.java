package com.pifu.compat;

import com.habitrain.lottery.api.player.HabiSkinPlayerApi;
import com.pifu.Hats;
import net.minecraft.server.level.ServerPlayer;

import java.util.Set;
import java.util.UUID;
import java.util.concurrent.ConcurrentHashMap;

/**
 * 玩家存档迁移：把老玩家的背饰状态从 {@code hat/<id>} 搬到官方 {@code back/<id>}。
 *
 * <h2>为什么必须有它</h2>
 * 这 11 顶背饰在很长一段时间里是注册成 {@code hat/<id>} 的（那时主 mod 还没有 {@code back} 类型），
 * 玩家的<b>解锁</b>与<b>装备</b>记录因此都存在 {@code hat/<id>} 名下。主 mod 升到 1.1.51 后，
 * 本模组按版本门控改成注册 {@code back/<id>} —— 那是一个<b>新的 id</b>，
 * 于是老玩家会看到：背饰变回<b>未解锁</b>、身上的背饰被<b>收回</b>（主 mod 按新类型重新断言装备状态）。
 *
 * <h2>做法</h2>
 * 每个玩家在服务器上出现时跑一次（{@link #MIGRATED} 记住已处理的玩家，避免每 tick 重复查询）：
 * <ul>
 *   <li>{@code hat/<id>} 已解锁 → 补一个 {@code back/<id>} 解锁（{@code back} 已解锁就不重复写）；</li>
 *   <li>当前装备的是 {@code hat/<id>} → 改成装备 {@code back/<id>}，并清掉 {@code hat} 那边的装备，
 *       避免两套状态并存导致"戴了两顶"；</li>
 * </ul>
 * 全部是<b>只增不改</b>：已经是 {@code back/<id>} 的解锁/装备一律原样保留，重复运行也不会破坏任何东西。
 *
 * <p>主 mod 低于 1.1.51 时（{@link PifuSkinRegistrar#backTypeSupported()} 为假）这 11 顶仍以
 * {@code hat} 注册，此时<b>不做任何迁移</b>，行为与更新前完全一致。</p>
 */
public final class BackSkinMigration {

    /** 已处理过的玩家（一次服务器会话内有效；迁移本身幂等，重启再跑也无害）。 */
    private static final Set<UUID> MIGRATED = ConcurrentHashMap.newKeySet();

    private BackSkinMigration() {
    }

    /** 由服务端 tick 调用；每个玩家只处理一次。 */
    public static void tick(net.minecraft.server.MinecraftServer server) {
        if (!PifuSkinRegistrar.backTypeSupported()) {
            return;
        }
        for (ServerPlayer player : server.getPlayerList().getPlayers()) {
            UUID uuid = player.getUUID();
            if (!MIGRATED.add(uuid)) {
                continue;
            }
            migrate(player);
        }
    }

    private static void migrate(ServerPlayer player) {
        UUID uuid = player.getUUID();
        String equippedHat = HabiSkinPlayerApi.equipped(uuid, "hat");
        int unlocked = 0;
        int reEquipped = 0;
        for (String id : PifuSkinRegistrar.BACK_SKIN_IDS) {
            try {
                if (HabiSkinPlayerApi.isUnlocked(uuid, "hat", id)
                        && !HabiSkinPlayerApi.isUnlocked(uuid, "back", id)) {
                    HabiSkinPlayerApi.unlock(player, "back", id);
                    unlocked++;
                }
                if (id.equals(equippedHat)) {
                    HabiSkinPlayerApi.equip(player, "back", id);
                    HabiSkinPlayerApi.clearEquipped(uuid, "hat");
                    reEquipped++;
                }
            } catch (RuntimeException error) {
                Hats.LOGGER.warn("[pifu] 背饰存档迁移失败：玩家 {} 皮肤 hat/{} → back/{}：{}",
                        player.getGameProfile().getName(), id, id, error.toString());
            }
        }
        if (unlocked > 0 || reEquipped > 0) {
            Hats.LOGGER.info("[pifu] 背饰存档迁移：玩家 {} 解锁 {} 顶（hat→back），重新装备 {} 顶",
                    player.getGameProfile().getName(), unlocked, reEquipped);
        }
    }

    /** 玩家登出后允许下次进来再检查一遍（用于跨服务器切换/重连的情形）。 */
    public static void forget(UUID uuid) {
        MIGRATED.remove(uuid);
    }

    /** 服务端停止时清空已迁移集合，避免单人/局域网切存档后跳过迁移。 */
    public static void clear() {
        MIGRATED.clear();
    }
}
