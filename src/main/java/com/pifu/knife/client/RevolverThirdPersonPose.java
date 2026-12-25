package com.pifu.knife.client;

import com.pifu.knife.api.client.animation.ObjectAnimation;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 骨骼枪械皮肤（如 Rsh12 安魂左轮）的第三人称动画控制器：
 * <ul>
 *   <li>基础待机：对齐沙漠之鹰（{@code deagle}）的双手合握瞄准姿势（主手稳握枪柄、副手斜跨托握）；</li>
 *   <li>开火后坐（{@code 0.00s ~ 0.62s}）：双手连同枪口大幅上抬（最高 ~52°）并向后冲击，随后带重量感阻尼回正；</li>
 *   <li>冷却换弹（{@code 0.00s ~ 3.60s}）：右手侧倾甩开弹巢 → 退壳抖腕 → 左手下探取装弹器并推弹入膛扭转脱扣 → 右手甩腕合拢弹巢，
 *       同时与 3D 枪械本体的弹巢/退壳器/5发子弹/装弹器骨骼动画完全同步；</li>
 *   <li>切槽纪律：换弹途中切到其他物品栏立即中止，同一轮冷却内切回不再续播或重播换弹。</li>
 * </ul>
 */
public final class RevolverThirdPersonPose {

    private static final String AYY_DEAGLE_ID = "pifu_ayy_deagle";

    private static final double DRAW_DURATION_S = 0.88;
    private static final double AYY_DRAW_DURATION_S = 1.22;
    private static final double RECOIL_DURATION_S = 0.62;
    private static final double AYY_RECOIL_DURATION_S = 0.54;
    private static final double RELOAD_DELAY_AFTER_SHOT_S = 0.48;
    private static final double AYY_RELOAD_DELAY_AFTER_SHOT_S = 0.68;
    private static final double DEFAULT_RELOAD_DURATION_S = 3.60;
    private static final double AYY_RELOAD_DURATION_S = 2.8333;
    private static final int SOUND_DISTANCE = 10;

    private static final float RSH12_PIVOT_X = 0.0f;
    private static final float RSH12_PIVOT_Y = 1.025f;
    private static final float RSH12_PIVOT_Z = 0.256f;
    private static final float AYY_GRIP_PIVOT_X = 0.090f;
    private static final float AYY_GRIP_PIVOT_Y = 0.925f;
    private static final float AYY_GRIP_PIVOT_Z = 0.4125f;
    private static final float AYY_SPIN_PIVOT_X = 0.090f;
    private static final float AYY_SPIN_PIVOT_Y = 0.8625f;
    private static final float AYY_SPIN_PIVOT_Z = 0.2625f;

    private static final Map<Integer, TpState> STATES = new ConcurrentHashMap<>();

    private static final class TpState {
        String lastSkin;
        int lastSlot = -1;
        boolean switchedAway;
        long drawStartNanos;
        long shotStartNanos;
        boolean reloadPending;
        long reloadStartNanos;
        boolean reloadedThisCooldown;
        ObjectAnimation soundClip;
        float soundTime = -0.001f;
    }

    public record WorldAnim(ObjectAnimation clip, float seconds, boolean isRecoil, boolean isReload,
                            boolean isDraw, float recoilKick, float drawSpinDeg, float drawLiftY,
                            float pivotX, float pivotY, float pivotZ) {
    }

    private RevolverThirdPersonPose() {
    }

    public static void clear() {
        STATES.clear();
    }

    private static TpState stateOf(LivingEntity entity) {
        if (STATES.size() > 256) {
            STATES.clear();
        }
        return STATES.computeIfAbsent(entity.getId(), id -> new TpState());
    }

    /** 开火事件入口：由 SoundManager 拦截或第一人称开火调用，支持本地玩家（F5）与多人其他玩家。 */
    public static void recordShot(LivingEntity entity) {
        if (entity == null) {
            return;
        }
        TpState s = stateOf(entity);
        long now = System.nanoTime();
        // 防抖：同一帧内若第一人称与音效拦截同时触发，不重复重置起点
        if (s.shotStartNanos != 0L && (now - s.shotStartNanos) < 80_000_000L) {
            return;
        }
        s.drawStartNanos = 0L;
        s.shotStartNanos = now;
        s.reloadPending = true;
        s.reloadStartNanos = 0L;
        s.reloadedThisCooldown = false;
        s.switchedAway = false;
        s.soundClip = null;
        s.soundTime = -0.001f;
    }

    /** 玩家切换到非骨骼武器槽位时调用：立即中止第三人称换弹，切回时同一轮冷却不续播。 */
    public static void notifySwitchedAway(LivingEntity entity) {
        if (entity == null) {
            return;
        }
        TpState s = STATES.get(entity.getId());
        if (s == null) {
            return;
        }
        s.switchedAway = true;
        s.drawStartNanos = 0L;
        s.reloadPending = false;
        s.reloadStartNanos = 0L;
        s.shotStartNanos = 0L;
        s.soundClip = null;
        s.soundTime = -0.001f;
    }

    private static void syncState(LivingEntity entity, McsKnifeAssets.Entry entry, TpState s, long now) {
        ItemStack held = entity.getMainHandItem();
        int slot = entity instanceof Player p ? p.getInventory().selected : -1;
        boolean slotChanged = slot >= 0 && s.lastSlot >= 0 && slot != s.lastSlot;
        boolean switched = !entry.id().equals(s.lastSkin) || s.switchedAway || slotChanged;
        s.lastSkin = entry.id();
        s.lastSlot = slot;
        s.switchedAway = false;

        boolean isLocal = entity instanceof LocalPlayer;
        boolean onCooldown = entity instanceof Player p
                && !held.isEmpty()
                && p.getCooldowns().isOnCooldown(held.getItem());

        if (switched) {
            s.drawStartNanos = now;
            s.shotStartNanos = 0L;
            s.reloadPending = false;
            s.reloadStartNanos = 0L;
            s.reloadedThisCooldown = isLocal && onCooldown;
            s.soundClip = null;
            s.soundTime = -0.001f;
            return;
        }

        if (isLocal && !onCooldown) {
            s.reloadedThisCooldown = false;
            s.reloadStartNanos = 0L;
        }

        if (s.reloadPending && s.shotStartNanos != 0L) {
            double shotElapsed = (now - s.shotStartNanos) / 1.0E9;
            double delay = AYY_DEAGLE_ID.equals(entry.id()) ? AYY_RELOAD_DELAY_AFTER_SHOT_S : RELOAD_DELAY_AFTER_SHOT_S;
            if (shotElapsed >= delay) {
                s.reloadPending = false;
                boolean shouldReload = isLocal ? (onCooldown && !s.reloadedThisCooldown) : true;
                if (shouldReload && entry.clipReload(false) != null) {
                    s.reloadStartNanos = now;
                    s.reloadedThisCooldown = true;
                    s.soundClip = null;
                    s.soundTime = -0.001f;
                }
            }
        }
    }

    /** 供 {@link McsKnifeRenderer#renderWorld} 查询当前第三人称 3D 枪械本体应播放的机械动作。 */
    public static WorldAnim worldAnim(LivingEntity entity, McsKnifeAssets.Entry entry) {
        if (entity == null || entry == null || !"revolver".equals(entry.type())) {
            return null;
        }
        TpState s = stateOf(entity);
        long now = System.nanoTime();
        syncState(entity, entry, s, now);

        boolean isAyyDeagle = AYY_DEAGLE_ID.equals(entry.id());

        if (s.shotStartNanos != 0L) {
            double elapsed = (now - s.shotStartNanos) / 1.0E9;
            ObjectAnimation recoilClip = entry.clipHeavy(false);
            double baseRecoilDur = isAyyDeagle ? AYY_RECOIL_DURATION_S : RECOIL_DURATION_S;
            double dur = recoilClip != null ? Math.max(baseRecoilDur, recoilClip.getMaxEndTimeS()) : baseRecoilDur;
            if (elapsed >= 0.0 && elapsed < dur) {
                float kick = isAyyDeagle ? ayyRecoilCurve((float) elapsed) : recoilCurve((float) elapsed);
                float px = isAyyDeagle ? AYY_GRIP_PIVOT_X : RSH12_PIVOT_X;
                float py = isAyyDeagle ? AYY_GRIP_PIVOT_Y : RSH12_PIVOT_Y;
                float pz = isAyyDeagle ? AYY_GRIP_PIVOT_Z : RSH12_PIVOT_Z;
                return new WorldAnim(recoilClip, (float) elapsed, true, false, false, kick, 0.0f, 0.0f, px, py, pz);
            }
            s.shotStartNanos = 0L;
        }

        if (s.reloadStartNanos != 0L) {
            ObjectAnimation reloadClip = entry.clipReload(false);
            if (reloadClip != null) {
                double elapsed = (now - s.reloadStartNanos) / 1.0E9;
                double fallbackDur = isAyyDeagle ? AYY_RELOAD_DURATION_S : DEFAULT_RELOAD_DURATION_S;
                double dur = reloadClip.getMaxEndTimeS() > 0.0f ? reloadClip.getMaxEndTimeS() : fallbackDur;
                if (elapsed >= 0.0 && elapsed < dur) {
                    float px = isAyyDeagle ? AYY_GRIP_PIVOT_X : RSH12_PIVOT_X;
                    float py = isAyyDeagle ? AYY_GRIP_PIVOT_Y : RSH12_PIVOT_Y;
                    float pz = isAyyDeagle ? AYY_GRIP_PIVOT_Z : RSH12_PIVOT_Z;
                    return new WorldAnim(reloadClip, (float) elapsed, false, true, false, 0.0f, 0.0f, 0.0f, px, py, pz);
                }
            }
            s.reloadStartNanos = 0L;
        }

        if (s.drawStartNanos != 0L) {
            double elapsed = (now - s.drawStartNanos) / 1.0E9;
            double drawDur = isAyyDeagle ? AYY_DRAW_DURATION_S : DRAW_DURATION_S;
            if (elapsed >= 0.0 && elapsed < drawDur) {
                ObjectAnimation drawClip = entry.clipDraw(entity.getRandom(), false);
                if (isAyyDeagle) {
                    return new WorldAnim(drawClip, (float) elapsed, false, false, true, 0.0f,
                            ayyDrawSpinDeg((float) elapsed), ayyDrawLiftY((float) elapsed),
                            AYY_SPIN_PIVOT_X, AYY_SPIN_PIVOT_Y, AYY_SPIN_PIVOT_Z);
                }
                return new WorldAnim(drawClip, (float) elapsed, false, false, true, 0.0f,
                        drawSpinDeg((float) elapsed), 0.0f,
                        RSH12_PIVOT_X, RSH12_PIVOT_Y, RSH12_PIVOT_Z);
            }
            s.drawStartNanos = 0L;
        }
        return null;
    }

    /** 在第三人称（F5）或多人其他玩家换弹时播放机械音效（退壳/入膛/转巢/合拢），受原生「枪声开关」控制。 */
    public static void playThirdPersonSounds(LivingEntity holder, McsKnifeAssets.Entry entry,
                                             ObjectAnimation clip, float seconds) {
        if (holder == null || entry == null || clip == null || clip.getSoundChannel() == null) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        // 第一人称下本地玩家已经由 renderFirstPerson 播过一遍音效，绝不重复播放
        if (holder == mc.player && mc.options.getCameraType().isFirstPerson()) {
            return;
        }
        if (!McsKnifeRenderer.isRevolverSoundEnabled(holder.getMainHandItem(), entry.id())) {
            return;
        }
        TpState s = stateOf(holder);
        if (s.soundClip != clip) {
            s.soundClip = clip;
            s.soundTime = -0.001f;
        }
        float now = McsKnifeModel.clipTime(clip, seconds);
        float from = s.soundTime;
        if (now <= from) {
            s.soundTime = now;
            return;
        }
        clip.getSoundChannel().playSound(from, now, holder, SOUND_DISTANCE, 1.0f, 1.0f);
        s.soundTime = now;
    }

    /** 应用第三人称人物双臂动作（待机双手瞄准 + 开火枪口上抬 + 换弹协同动作）。 */
    public static void apply(HumanoidModel<?> model, LivingEntity entity) {
        if (model == null || entity == null || !entity.isAlive() || entity.isSpectator()
                || entity.isSleeping() || entity.isSwimming() || entity.isFallFlying()) {
            return;
        }
        McsKnifeAssets.Entry entry = McsKnifeAssets.entryOf(entity.getMainHandItem());
        if (entry == null || !"revolver".equals(entry.type())) {
            // 第三人称 / 多人视角下不会走第一人称 renderArmWithItem，所以必须在这里检测切离左轮，
            // 确保切到其他槽位再切回时 100% 触发第三人称切枪转一圈动画（并中止未播完的换弹）。
            notifySwitchedAway(entity);
            return;
        }

        TpState s = stateOf(entity);
        long now = System.nanoTime();
        syncState(entity, entry, s, now);

        boolean rightHanded = entity.getMainArm() == HumanoidArm.RIGHT;
        float sign = rightHanded ? 1.0f : -1.0f;
        ModelPart mainArm = rightHanded ? model.rightArm : model.leftArm;
        ModelPart offArm = rightHanded ? model.leftArm : model.rightArm;
        boolean emptyOffhand = entity.getOffhandItem().isEmpty();

        float pitch = Mth.clamp(model.head.xRot, -1.25f, 1.25f);
        float yaw = Mth.clamp(model.head.yRot, -0.85f, 0.85f);
        float breathe = Mth.sin(entity.tickCount * 0.067f) * 0.02f;

        boolean isAyyDeagle = AYY_DEAGLE_ID.equals(entry.id());

        // 1. 基础双手合握瞄准姿势：
        //    AYY 沙鹰采用更居中的等腰双手合握站姿，让 Alex/Steve 双手在握把处齐平紧贴、枪身居中；
        //    RSH12 保持原版已验证姿势完全不变。
        float mainX = (isAyyDeagle ? -1.56f : -1.58f) + pitch + breathe;
        float mainY = yaw - (isAyyDeagle ? 0.24f : 0.16f) * sign;
        float mainZ = 0.0f;
        float mainPosX = -5.0f * sign;
        float mainPosY = 2.0f;
        float mainPosZ = 0.0f;

        boolean useTwoHandIk = emptyOffhand;
        float offX = 0.0f;
        float offY = 0.0f;
        float offZ = 0.0f;
        float offPosX = 5.0f * sign;
        float offPosZ = 0.0f;

        // 2. 第三人称开火枪口上抬 + 后坐回稳
        if (s.shotStartNanos != 0L) {
            float elapsed = (float) ((now - s.shotStartNanos) / 1.0E9);
            double recoilDur = isAyyDeagle ? AYY_RECOIL_DURATION_S : RECOIL_DURATION_S;
            if (elapsed >= 0.0f && elapsed < recoilDur) {
                if (isAyyDeagle) {
                    float kick = ayyRecoilCurve(elapsed);
                    mainX -= kick * 0.42f;      // .50 AE 沙鹰干脆有力的枪口上跳（与套筒后坐/抛壳同步）
                    mainPosZ += kick * 0.85f;   // 掌心受力向后紧缩
                } else {
                    float kick = recoilCurve(elapsed);
                    mainX -= kick * 0.44f;      // ~25° 干脆笔直上跳（叠加枪身 7° 倾角 = 约 32° 写实重型后坐）
                    mainPosZ += kick * 0.95f;   // 手臂受力向后微缩
                }
            }
        } else if (s.reloadStartNanos != 0L) {
            ObjectAnimation reloadClip = entry.clipReload(false);
            if (isAyyDeagle) {
                // 3A. AYY 沙鹰专属第三人称空仓换弹（与第一人称 Suffuse MK XIX reload_empty_1 2.8333s 1:1 同步）：
                //     0.04~0.34s 右手内倾露弹匣井 → 0.38~0.78s 退旧弹匣（手腕微甩）→
                //     0.08~0.72s 左手下探腰间取新弹匣 → 0.70~1.05s 送新弹匣入井 →
                //     1.16~1.40s 左掌拍击弹匣底（右手受力微震）→
                //     1.50~2.02s 左手上移拉放套筒（1.82~1.95s 套筒复进到位）→ 2.15~2.75s 双手平滑回正瞄准
                float dur = (reloadClip != null && reloadClip.getMaxEndTimeS() > 0.0f)
                        ? reloadClip.getMaxEndTimeS() : (float) AYY_RELOAD_DURATION_S;
                float t = (float) ((now - s.reloadStartNanos) / 1.0E9);
                if (t >= 0.0f && t < dur) {
                    float tilt = smoothRange(t, 0.04f, 0.34f, 2.15f, 2.72f);
                    float ejectFlick = bell(t, 0.36f, 0.46f, 0.64f);
                    float magSlap = bell(t, 1.16f, 1.28f, 1.44f);
                    float slideSnap = bell(t, 1.80f, 1.90f, 2.08f);

                    mainX = Mth.lerp(tilt, mainX, -1.28f + pitch * 0.45f)
                            - ejectFlick * 0.16f - magSlap * 0.14f + slideSnap * 0.12f;
                    mainY = Mth.lerp(tilt, mainY, yaw - 0.36f * sign);
                    mainZ = Mth.lerp(tilt, mainZ, -0.38f * sign) - ejectFlick * 0.14f * sign;
                    mainPosZ += ejectFlick * 0.35f + magSlap * 0.25f - slideSnap * 0.35f;

                    float reachBelt = smoothRange(t, 0.06f, 0.38f, 0.62f, 0.80f);
                    float insertMag = smoothRange(t, 0.66f, 0.92f, 1.38f, 1.56f);
                    float slapThrust = bell(t, 1.12f, 1.26f, 1.42f);
                    float rackSlide = smoothRange(t, 1.48f, 1.72f, 2.02f, 2.38f);
                    float slidePull = bell(t, 1.72f, 1.84f, 1.98f);

                    if ((reachBelt > 0.001f || insertMag > 0.001f || rackSlide > 0.001f) && emptyOffhand) {
                        useTwoHandIk = false;
                        float[] ik = solveSupportArmIk(mainPosX, mainPosY, mainPosZ, mainX, mainY, mainZ, sign, true);
                        offX = ik[0];
                        offY = ik[1];
                        offZ = 0.0f;
                        offPosX = ik[2];
                        offPosZ = ik[3];

                        if (reachBelt > 0.001f) {
                            offX = Mth.lerp(reachBelt, offX, -0.35f);
                            offY = Mth.lerp(reachBelt, offY, yaw + 0.10f * sign);
                            offZ = Mth.lerp(reachBelt, offZ, -0.06f * sign);
                            offPosX = Mth.lerp(reachBelt, offPosX, 5.0f * sign);
                            offPosZ = Mth.lerp(reachBelt, offPosZ, -0.10f);
                        }
                        if (insertMag > 0.001f) {
                            // 左手托新弹匣送入握把底部，随后 1.16~1.40s 向上拍紧弹匣底
                            offX = Mth.lerp(insertMag, offX, -1.20f + pitch * 0.45f) - slapThrust * 0.18f;
                            offY = Mth.lerp(insertMag, offY, yaw + 0.72f * sign);
                            offZ = Mth.lerp(insertMag, offZ, 0.08f * sign);
                            offPosX = Mth.lerp(insertMag, offPosX, 3.90f * sign);
                            offPosZ = Mth.lerp(insertMag, offPosZ, -1.55f) - slapThrust * 0.35f;
                        }
                        if (rackSlide > 0.001f) {
                            // 左手探到套筒上方，1.80~1.95s 向后轻拉释放套筒复进
                            offX = Mth.lerp(rackSlide, offX, -1.62f + pitch * 0.45f) + slidePull * 0.08f;
                            offY = Mth.lerp(rackSlide, offY, yaw + 0.68f * sign);
                            offZ = Mth.lerp(rackSlide, offZ, -0.18f * sign);
                            offPosX = Mth.lerp(rackSlide, offPosX, 3.75f * sign);
                            offPosZ = Mth.lerp(rackSlide, offPosZ, -1.85f) + slidePull * 0.75f;
                        }
                    }
                }
            } else {
                // 3B. RSH12 左轮第三人称双手换弹动作（与 3D 枪械开巢/退壳/装弹器入膛/合拢节拍 1:1 同步）
                float dur = (reloadClip != null && reloadClip.getMaxEndTimeS() > 0.0f)
                        ? reloadClip.getMaxEndTimeS() : (float) DEFAULT_RELOAD_DURATION_S;
                float t = (float) ((now - s.reloadStartNanos) / 1.0E9);
                if (t >= 0.0f && t < dur) {
                    float tilt = smoothRange(t, 0.05f, 0.42f, 2.75f, 3.35f);
                    float ejectFlick = bell(t, 0.78f, 0.88f, 1.04f);
                    float closeSnap = bell(t, 2.62f, 2.78f, 3.02f);

                    mainX = Mth.lerp(tilt, mainX, -1.26f + pitch * 0.45f) - ejectFlick * 0.20f;
                    mainY = Mth.lerp(tilt, mainY, yaw - 0.30f * sign);
                    mainZ = Mth.lerp(tilt, mainZ, -0.42f * sign) + closeSnap * 0.55f * sign;
                    mainPosZ += ejectFlick * 0.50f;

                    float reachBelt = smoothRange(t, 0.12f, 0.52f, 1.08f, 1.42f);
                    float loadInsert = smoothRange(t, 1.18f, 1.52f, 2.02f, 2.48f);
                    float plunge = bell(t, 1.55f, 1.82f, 2.12f);
                    float twist = bell(t, 1.82f, 1.94f, 2.12f);

                    if (reachBelt > 0.001f || loadInsert > 0.001f) {
                        useTwoHandIk = false;
                        // 先算出当前主手对应的自然合握位作为插值基准
                        float[] ik = solveSupportArmIk(mainPosX, mainPosY, mainPosZ, mainX, mainY, mainZ, sign, false);
                        offX = ik[0];
                        offY = ik[1];
                        offZ = 0.0f;
                        offPosX = ik[2];
                        offPosZ = ik[3];

                        if (reachBelt > 0.001f) {
                            offX = Mth.lerp(reachBelt, offX, -0.42f);
                            offY = Mth.lerp(reachBelt, offY, yaw + 0.14f * sign);
                            offZ = Mth.lerp(reachBelt, offZ, -0.08f * sign);
                            offPosX = Mth.lerp(reachBelt, offPosX, 5.0f * sign);
                            offPosZ = Mth.lerp(reachBelt, offPosZ, -0.15f);
                        }
                        if (loadInsert > 0.001f) {
                            offX = Mth.lerp(loadInsert, offX, -1.36f + pitch * 0.45f);
                            offY = Mth.lerp(loadInsert, offY, yaw + 0.74f * sign);
                            offZ = Mth.lerp(loadInsert, offZ, 0.12f * sign) + twist * 0.24f * sign;
                            offPosX = Mth.lerp(loadInsert, offPosX, 4.0f * sign);
                            offPosZ = Mth.lerp(loadInsert, offPosZ, -1.65f) - plunge * 0.65f;
                        }
                    }
                }
            }
        } else if (s.drawStartNanos != 0L) {
            float t = (float) ((now - s.drawStartNanos) / 1.0E9);
            if (isAyyDeagle) {
                // 4A. AYY 沙鹰专属第三人称抛枪接枪切枪动画（0.00s ~ 1.22s，与第一人称高抛空翻 360° 接枪 1:1 同步）：
                //     0.00~0.14s 抬手蓄势 → 0.14~0.24s 猛力上抛 → 0.24~0.64s 掌心虚托目送空翻 →
                //     0.64~0.90s 接枪卸力缓冲 → 0.76~1.16s 左手顺势上抬合握成瞄准姿态
                if (t >= 0.0f && t < AYY_DRAW_DURATION_S) {
                    float raise = smoothstep(t / 0.14f);
                    float windup = bell(t, 0.04f, 0.11f, 0.19f);
                    float tossFlick = bell(t, 0.12f, 0.24f, 0.46f);
                    float hoverCatch = smoothRange(t, 0.22f, 0.34f, 0.58f, 0.70f);
                    float catchDip = bell(t, 0.61f, 0.73f, 0.94f);

                    mainX = Mth.lerp(raise, -0.52f, mainX)
                            + windup * 0.14f
                            - tossFlick * 0.38f
                            - hoverCatch * 0.10f
                            + catchDip * 0.22f;
                    mainY = Mth.lerp(raise, yaw - 0.06f * sign, mainY);
                    mainZ = -tossFlick * 0.08f * sign + catchDip * 0.06f * sign;
                    mainPosZ += catchDip * 0.45f;

                    float leftJoin = smoothstep((t - 0.74f) / 0.40f);
                    if (leftJoin < 0.999f && emptyOffhand) {
                        useTwoHandIk = false;
                        float[] ik = solveSupportArmIk(mainPosX, mainPosY, mainPosZ, mainX, mainY, mainZ, sign, true);
                        offX = Mth.lerp(leftJoin, -0.28f, ik[0]);
                        offY = Mth.lerp(leftJoin, yaw + 0.10f * sign, ik[1]);
                        offZ = 0.0f;
                        offPosX = Mth.lerp(leftJoin, 5.0f * sign, ik[2]);
                        offPosZ = Mth.lerp(leftJoin, 0.0f, ik[3]);
                    }
                } else {
                    s.drawStartNanos = 0L;
                }
            } else {
                // 4B. RSH12 第三人称切枪转一圈动画（0.00s ~ 0.88s：右手腰间抽枪 → 甩腕转满 360° → 掌心接握 + 左手顺势合握）
                if (t >= 0.0f && t < DRAW_DURATION_S) {
                    float raise = smoothstep(t / 0.18f);
                    float whip = bell(t, 0.12f, 0.36f, 0.64f);
                    float catchDip = bell(t, 0.56f, 0.68f, 0.84f);

                    mainX = Mth.lerp(raise, -0.45f, mainX) - whip * 0.22f + catchDip * 0.14f;
                    mainY = Mth.lerp(raise, yaw - 0.04f * sign, mainY);
                    mainZ = -whip * 0.10f * sign;

                    // 副手：转枪期间留在身侧不挡视线，接握瞬间（0.56s ~ 0.82s）自然抬起合握主手
                    float leftJoin = smoothstep((t - 0.54f) / 0.28f);
                    if (leftJoin < 0.999f && emptyOffhand) {
                        useTwoHandIk = false;
                        float[] ik = solveSupportArmIk(mainPosX, mainPosY, mainPosZ, mainX, mainY, mainZ, sign, false);
                        offX = Mth.lerp(leftJoin, -0.32f, ik[0]);
                        offY = Mth.lerp(leftJoin, yaw + 0.12f * sign, ik[1]);
                        offZ = 0.0f;
                        offPosX = Mth.lerp(leftJoin, 5.0f * sign, ik[2]);
                        offPosZ = Mth.lerp(leftJoin, 0.0f, ik[3]);
                    }
                } else {
                    s.drawStartNanos = 0L;
                }
            }
        }

        if (useTwoHandIk) {
            float[] ik = solveSupportArmIk(mainPosX, mainPosY, mainPosZ, mainX, mainY, mainZ, sign, isAyyDeagle);
            offX = ik[0];
            offY = ik[1];
            offZ = 0.0f;
            offPosX = ik[2];
            offPosZ = ik[3];
        }

        mainArm.xRot = mainX;
        mainArm.yRot = mainY;
        mainArm.zRot = mainZ;
        mainArm.x = mainPosX;
        mainArm.z = mainPosZ;

        if (emptyOffhand) {
            offArm.xRot = offX;
            offArm.yRot = offY;
            offArm.zRot = offZ;
            offArm.x = offPosX;
            offArm.z = offPosZ;
        }

        if (model instanceof PlayerModel<?> playerModel) {
            playerModel.rightSleeve.copyFrom(playerModel.rightArm);
            playerModel.leftSleeve.copyFrom(playerModel.leftArm);
        }
    }

    /**
     * 解析 IK：计算主手握把点在模型空间中的精确坐标，并反解出副手的 {@code (xRot, yRot, shoulderX, shoulderZ)}，
     * 使副手在待机、抬头/低头、转头以及开火上抬全程与主手紧密合握、零缝隙且绝不歪斜。
     */
    private static float[] solveSupportArmIk(float mainPosX, float mainPosY, float mainPosZ,
                                             float mainX, float mainY, float mainZ, float sign,
                                             boolean levelDeagleGrip) {
        final float armLen = 9.5f;
        // 计算 Rz(mainZ) * Ry(mainY) * Rx(mainX) * (0, armLen, 0)
        float sx = Mth.sin(mainX);
        float cx = Mth.cos(mainX);
        float sy = Mth.sin(mainY);
        float cy = Mth.cos(mainY);
        float sz = Mth.sin(mainZ);
        float cz = Mth.cos(mainZ);

        float x1 = 0.0f;
        float y1 = armLen * cx;
        float z1 = armLen * sx;

        float x2 = x1 * cy + z1 * sy;
        float y2 = y1;
        float z2 = -x1 * sy + z1 * cy;

        float rx = x2 * cz - y2 * sz;
        float ry = x2 * sz + y2 * cz;
        float rz = z2;

        // AYY 沙鹰采用齐平紧握参数，消除左手略低/微偏的视觉错位；RSH12 保留原偏移。
        float targetX = mainPosX + rx - (levelDeagleGrip ? 0.55f : 0.25f) * sign;
        float targetY = mainPosY + ry + (levelDeagleGrip ? 0.05f : 0.35f);
        float targetZ = mainPosZ + rz + (levelDeagleGrip ? 0.10f : 0.35f);

        // 副手肩枢略微内收前探以便够到主手握把
        float shX = (levelDeagleGrip ? 4.15f : 3.85f) * sign;
        float shY = 2.0f;
        float shZ = mainPosZ - (levelDeagleGrip ? 1.55f : 1.85f);

        float dx = targetX - shX;
        float dy = targetY - shY;
        float dz = targetZ - shZ;
        float dist = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        if (dist > armLen && dist > 1.0E-4f) {
            // 超出手臂长度时，把副手肩部沿目标方向微微前推（最多 1.8 像素），确保双手始终紧贴
            float push = Math.min(1.8f, dist - armLen);
            shX += (dx / dist) * push * 0.35f;
            shZ += (dz / dist) * push * 0.90f;
            dx = targetX - shX;
            dy = targetY - shY;
            dz = targetZ - shZ;
            dist = Mth.sqrt(dx * dx + dy * dy + dz * dz);
        }
        if (dist < 1.0E-4f) {
            return new float[]{-1.55f, 0.72f * sign, shX, shZ};
        }
        float ndy = Mth.clamp(dy / dist, -1.0f, 1.0f);
        float offX = -(float) Math.acos(ndy);
        float offY = (float) Math.atan2(-dx, -dz);
        return new float[]{offX, offY, shX, shZ};
    }

    /** AYY 沙鹰第三人称抛枪空翻角度曲线（0.00~0.14s 蓄势 +14° → 0.14~0.64s 凌空后翻完整 360° → 0.64~0.80s 接握回正）。 */
    private static float ayyDrawSpinDeg(float t) {
        if (t <= 0.0f || t >= AYY_DRAW_DURATION_S) {
            return 0.0f;
        }
        if (t < 0.14f) {
            return Mth.lerp(smoothstep(t / 0.14f), 0.0f, 14.0f);
        }
        if (t < 0.64f) {
            float u = smoothstep((t - 0.14f) / 0.50f);
            return Mth.lerp(u, 14.0f, -366.0f);
        }
        if (t < 0.80f) {
            float u = smoothstep((t - 0.64f) / 0.16f);
            return Mth.lerp(u, -366.0f, -360.0f);
        }
        return 0.0f;
    }

    /** AYY 沙鹰第三人称抛枪抛物线高度（模型局部单位，0.14~0.64s 凌空抛起约 0.40 格后稳落回掌心）。 */
    private static float ayyDrawLiftY(float t) {
        if (t <= 0.14f || t >= 0.65f) {
            return 0.0f;
        }
        float u = (t - 0.14f) / 0.51f;
        return Mth.sin(u * Mth.PI) * 0.62f;
    }

    /** AYY 沙鹰 .50 AE 半自动干脆后坐力曲线（0.00~0.045s 凌厉上跳 → 0.28s 轻微过冲回落 → 0.54s 稳停）。 */
    private static float ayyRecoilCurve(float t) {
        if (t <= 0.0f || t >= AYY_RECOIL_DURATION_S) {
            return 0.0f;
        }
        if (t < 0.045f) {
            float u = t / 0.045f;
            return 1.0f - (1.0f - u) * (1.0f - u);
        }
        if (t < 0.11f) {
            float u = (t - 0.045f) / 0.065f;
            return Mth.lerp(u, 1.0f, 0.82f);
        }
        if (t < 0.29f) {
            float u = smoothstep((t - 0.11f) / 0.18f);
            return Mth.lerp(u, 0.82f, -0.08f);
        }
        float u = smoothstep((t - 0.29f) / 0.25f);
        return Mth.lerp(u, -0.08f, 0.0f);
    }

    /** 第三人称切枪转一圈角度曲线（0.00~0.10s 蓄势 +20° → 0.10~0.62s 凌空后转满一圈至 -368° → 0.62~0.80s 接握回正 -360°）。 */
    private static float drawSpinDeg(float t) {
        if (t <= 0.0f || t >= DRAW_DURATION_S) {
            return 0.0f;
        }
        if (t < 0.10f) {
            return Mth.lerp(smoothstep(t / 0.10f), 0.0f, 20.0f);
        }
        if (t < 0.62f) {
            float u = smoothstep((t - 0.10f) / 0.52f);
            return Mth.lerp(u, 20.0f, -368.0f);
        }
        if (t < 0.78f) {
            float u = smoothstep((t - 0.62f) / 0.16f);
            return Mth.lerp(u, -368.0f, -360.0f);
        }
        return 0.0f;
    }

    /** 重型左轮开火后坐力曲线（0.00s → 0.055s 爆裂上跳至 1.0 → 滞空 → 0.34s 过冲下压 -0.10 → 0.62s 稳停）。 */
    private static float recoilCurve(float t) {
        if (t <= 0.0f || t >= RECOIL_DURATION_S) {
            return 0.0f;
        }
        if (t < 0.055f) {
            float u = t / 0.055f;
            return 1.0f - (1.0f - u) * (1.0f - u);
        }
        if (t < 0.135f) {
            float u = (t - 0.055f) / 0.080f;
            return Mth.lerp(u, 1.0f, 0.86f);
        }
        if (t < 0.34f) {
            float u = smoothstep((t - 0.135f) / 0.205f);
            return Mth.lerp(u, 0.86f, -0.10f);
        }
        float u = smoothstep((t - 0.34f) / 0.28f);
        return Mth.lerp(u, -0.10f, 0.0f);
    }

    private static float smoothstep(float x) {
        float t = Mth.clamp(x, 0.0f, 1.0f);
        return t * t * (3.0f - 2.0f * t);
    }

    private static float smoothRange(float t, float inStart, float inEnd, float outStart, float outEnd) {
        if (t <= inStart || t >= outEnd) {
            return 0.0f;
        }
        if (t < inEnd) {
            return smoothstep((t - inStart) / (inEnd - inStart));
        }
        if (t > outStart) {
            return 1.0f - smoothstep((t - outStart) / (outEnd - outStart));
        }
        return 1.0f;
    }

    private static float bell(float t, float start, float peak, float end) {
        if (t <= start || t >= end) {
            return 0.0f;
        }
        if (t < peak) {
            return smoothstep((t - start) / (peak - start));
        }
        return 1.0f - smoothstep((t - peak) / (end - peak));
    }
}
