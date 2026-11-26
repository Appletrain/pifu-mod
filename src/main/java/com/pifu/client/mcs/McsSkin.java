package com.pifu.client.mcs;

import java.util.List;
import java.util.Map;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/**
 * 一把 MCS 刀皮肤：几何 + 动画 + 贴图精灵 + "现在该播哪段"的时间轴。
 *
 * <p>节拍按官方刀 {@code KnifeChargeableItem}（右键蓄力 {@code getMaxChargeTime()} = 8 tick，
 * 有「二维相机」时 4 tick）来对：</p>
 * <ul>
 *   <li>按住右键 → 蓄力段（{@code charge} 动画），进度 0→1 映射到该段长度的 0→末帧；</li>
 *   <li>松手挥砍（{@code LivingEntity#swinging}）→ 挥砍段，播放到末帧；</li>
 *   <li>其余时间 → 待机段循环。</li>
 * </ul>
 */
public final class McsSkin {

    /** 官方刀的蓄力窗口（tick）：`KnifeChargeableItem#getMaxChargeTime()`。 */
    static final float CHARGE_TICKS = 8.0F;

    private final String id;
    private final McsRig rig;
    private final TextureAtlasSprite sprite;
    private final String idleClip;
    private final String chargeClip;
    private final String swingClip;
    /** 蓄力只播攻击段的这一比例（前半段是抬手/蓄势），松手后接着播剩下的部分。 */
    private static final float CHARGE_SHARE = 0.45F;

    /** 单帧四边形缓存：键是"段名 + 采样时间"，只留最近几帧，避免每帧重建几百个四边形。 */
    private final Map<String, List<BakedQuad>> cache = new java.util.LinkedHashMap<>(16, 0.75F, true) {
        @Override
        protected boolean removeEldestEntry(Map.Entry<String, List<BakedQuad>> eldest) {
            return size() > 12;
        }
    };

    McsSkin(String id, McsRig rig, TextureAtlasSprite sprite, String idle, String charge, String swing) {
        this.id = id;
        this.rig = rig;
        this.sprite = sprite;
        this.idleClip = pick(idle, "idle", "static_idle");
        this.swingClip = pick(swing, "melee_1", "melee_2", "melee_3", "attack");
        // 蓄力也走攻击段的前半段：包里那几个 hash 名段（uvlx/qtek/briv…）语义不明，
        // 拿它们当蓄力要么看不出动作、要么整段乱晃；用真攻击段的前 45% 当"抬手蓄势"最稳。
        this.chargeClip = this.swingClip;
    }

    private String pick(String wanted, String... fallbacks) {
        if (wanted != null && this.rig.clip(wanted) != null) {
            return wanted;
        }
        for (String candidate : fallbacks) {
            if (this.rig.clip(candidate) != null) {
                return candidate;
            }
        }
        return this.rig.clipNames().isEmpty() ? null : this.rig.clipNames().iterator().next();
    }

    public String id() {
        return this.id;
    }

    public McsRig rig() {
        return this.rig;
    }

    public float texWidth() {
        return this.rig.geo().texWidth();
    }

    public float texHeight() {
        return this.rig.geo().texHeight();
    }

    /** 当前这一帧要播的段。 */
    public String currentClip(float partialTick) {
        Minecraft minecraft = Minecraft.getInstance();
        AbstractClientPlayer player = minecraft.player;
        if (player == null) {
            return this.idleClip;
        }
        if (isCharging(player)) {
            return this.chargeClip;
        }
        if (player.swinging || player.getAttackAnim(partialTick) > 0.0F) {
            return this.swingClip;
        }
        return this.idleClip;
    }

    /** 当前这一帧在段内的采样时间（秒）。 */
    public float currentTime(float partialTick) {
        Minecraft minecraft = Minecraft.getInstance();
        AbstractClientPlayer player = minecraft.player;
        if (player == null) {
            return 0.0F;
        }
        String clip = currentClip(partialTick);
        McsAnim.Clip animation = this.rig.clip(clip);
        float length = animation == null ? 0.0F : animation.length();
        if (clip != null && clip.equals(this.swingClip)) {
            if (isCharging(player)) {
                // 蓄力：0→45% 的"抬手蓄势"
                float progress = Math.min(1.0F, chargeElapsed(player, partialTick) / CHARGE_TICKS);
                return length * CHARGE_SHARE * progress;
            }
            // 挥砍：45%→100%，按原版挥砍进度走
            float swing = Math.max(0.0F, Math.min(1.0F, player.getAttackAnim(partialTick)));
            return length * (CHARGE_SHARE + (1.0F - CHARGE_SHARE) * swing);
        }
        float seconds = (player.tickCount + partialTick) * 0.05F;
        return animation != null && animation.loop() ? seconds % Math.max(0.05F, length) : seconds;
    }

    /** 这一帧的四边形（同一段同一时刻复用缓存）。 */
    public List<BakedQuad> quads(float partialTick) {
        String clip = currentClip(partialTick);
        float time = currentTime(partialTick);
        String key = clip + "@" + Math.round(time * 1000.0F);
        List<BakedQuad> cached = this.cache.get(key);
        if (cached != null) {
            return cached;
        }
        List<BakedQuad> built = this.rig.quads(this.rig.pose(clip, time), this.sprite);
        this.cache.put(key, built);
        return built;
    }

    /** 是否正在右键蓄力（用官方刀的物品判定，避免把别的物品的"使用中"当成蓄力）。 */
    private static boolean isCharging(AbstractClientPlayer player) {
        if (!player.isUsingItem()) {
            return false;
        }
        ItemStack stack = player.getUseItem();
        return !stack.isEmpty() && stack.getItem() instanceof net.minecraft.world.item.SwordItem;
    }

    private static float chargeElapsed(AbstractClientPlayer player, float partialTick) {
        ItemStack stack = player.getUseItem();
        if (stack.isEmpty()) {
            return 0.0F;
        }
        int duration = stack.getUseDuration(player);
        int remaining = player.getUseItemRemainingTicks();
        return Math.max(0.0F, duration - remaining + partialTick);
    }

    /** 供诊断：刀身骨骼数量 / 四边形数量（静止姿势）。 */
    public String describe() {
        McsRig.Pose pose = this.rig.pose(this.idleClip, 0.0F);
        return this.id + " 骨骼 " + this.rig.geo().drawn().size() + "/" + this.rig.geo().bones().size()
                + "，待机帧四边形 " + this.rig.quads(pose, this.sprite).size()
                + "，动画段 " + String.join(",", this.rig.clipNames());
    }

    static LivingEntity unusedLiving() {
        return null;
    }
}
