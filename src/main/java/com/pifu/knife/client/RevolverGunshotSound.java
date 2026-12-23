package com.pifu.knife.client;

import com.habitrain.lottery.api.skin.SkinSounds;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.client.resources.sounds.SoundInstance;
import net.minecraft.client.sounds.SoundManager;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 拦截原版左轮开火音效（{@code starrailexpress:item.revolver.shoot} 等）：
 * <ul>
 *   <li>无论第一人称、第三人称（F5）还是多人视角，只要开火者手持 Rsh12 等带专属枪声的左轮皮肤，
 *       都会同步触发第三人称枪口上抬 + 冷却换弹动画（{@link RevolverThirdPersonPose#recordShot}）；</li>
 *   <li>若该玩家在皮肤背包开启了「枪声：开」（{@link SkinSounds#isEnabled}），
 *       直接用 {@code pifu:rsh12/rsh12_shoot} 替换原版左轮枪声，彻底消除第三人称播放原版音效或第一人称双声叠加的问题；</li>
 *   <li>若关闭了「枪声：关」，则放行原版音效（与沙漠之鹰 / USP-S 保持完全一致）。</li>
 * </ul>
 */
public final class RevolverGunshotSound {

    private static final Set<ResourceLocation> UPSTREAM_SHOTS = Set.of(
            ResourceLocation.fromNamespaceAndPath("starrailexpress", "item.revolver.shoot"),
            ResourceLocation.fromNamespaceAndPath("trainmurdermystery", "item.revolver.shoot"),
            ResourceLocation.fromNamespaceAndPath("wathe", "item.revolver.shoot")
    );

    private static final ResourceLocation RSH12_SHOT =
            ResourceLocation.fromNamespaceAndPath("pifu", "rsh12/rsh12_shoot");

    private static volatile boolean hookInstalled;

    private RevolverGunshotSound() {
    }

    public static void markHookInstalled() {
        hookInstalled = true;
    }

    public static boolean isHookInstalled() {
        return hookInstalled;
    }

    public static boolean isUpstreamShot(SoundInstance sound) {
        return sound != null && UPSTREAM_SHOTS.contains(sound.getLocation());
    }

    /**
     * 观察原版左轮开火音效并在需要时返回替换后的 {@link SoundInstance}；
     * 返回 {@code null} 表示保留原版音效。
     */
    public static SoundInstance observeAndReplace(SoundInstance sound, SoundManager soundManager) {
        if (!isUpstreamShot(sound)) {
            return null;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc.level == null) {
            return null;
        }
        Player shooter = findNearestShooter(mc, sound.getX(), sound.getY(), sound.getZ());
        if (shooter == null) {
            return null;
        }
        ItemStack held = shooter.getMainHandItem();
        McsKnifeAssets.Entry entry = McsKnifeAssets.entryOf(held);
        if (entry == null || !"revolver".equals(entry.type())) {
            return null;
        }

        // 无论枪声开关是否打开，都通知第三人称动画系统触发枪口上抬 + 换弹！
        RevolverThirdPersonPose.recordShot(shooter);

        // 只替换带有专属开火音效的皮肤（目前为 pifu_rsh12）
        ResourceLocation customShot = customShotFor(entry.id());
        if (customShot == null) {
            return null;
        }
        if (!isSoundEnabled(held, entry.id())) {
            return null;
        }
        if (soundManager == null || sound.resolve(soundManager) == null) {
            return null;
        }
        SimpleSoundInstance replacement = new SimpleSoundInstance(
                customShot,
                sound.getSource(),
                sound.getVolume(),
                sound.getPitch(),
                SoundInstance.createUnseededRandom(),
                sound.isLooping(),
                sound.getDelay(),
                sound.getAttenuation(),
                sound.getX(),
                sound.getY(),
                sound.getZ(),
                sound.isRelative()
        );
        return replacement.resolve(soundManager) != null ? replacement : null;
    }

    private static Player findNearestShooter(Minecraft mc, double sx, double sy, double sz) {
        Player best = null;
        double bestDistSq = 4.0; // 与 habitrain_skins UspGunshotSound 一致（2 格半径内匹配眼位）
        for (Player candidate : mc.level.players()) {
            double distSq = candidate.getEyePosition().distanceToSqr(sx, sy, sz);
            if (distSq < bestDistSq) {
                bestDistSq = distSq;
                best = candidate;
            }
        }
        return best;
    }

    private static ResourceLocation customShotFor(String skinId) {
        if ("pifu_rsh12".equals(skinId)) {
            return RSH12_SHOT;
        }
        return null;
    }

    private static boolean isSoundEnabled(ItemStack stack, String skinId) {
        try {
            if (SkinSounds.supports("revolver", skinId)) {
                return SkinSounds.isEnabled(stack);
            }
        } catch (Throwable ignored) {
        }
        return com.pifu.Config.gunSounds;
    }
}
