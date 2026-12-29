package com.pifu.knife.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pifu.knife.api.client.animation.ObjectAnimation;
import com.pifu.knife.client.model.bedrock.BedrockPart;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.util.Mth;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 用 TaCZ 的姿势节点算法渲染 MCS2 / DeltaForce 刀皮。
 *
 * <p>第三人称/固定/地面的定位逐字照抄 TaCZ
 * {@code GunItemRenderer#applyPositioningNodeTransform} 与 {@code #applyScaleTransform}；
 * 第一人称照抄 {@code FirstPersonRenderGunEvent}（{@code idle_view} 路径）。</p>
 */
public final class McsKnifeRenderer {
    /** 当前正在被渲染的持有者（第三人称由 `ItemInHandRenderer#renderItem` 设置，第一人称设为本机玩家）。 */
    private static LivingEntity animator;

    /** 每个持有者各自的蓄力状态：id → 状态。 */
    private static final java.util.Map<Integer, ChargeTrack> TRACKS = new java.util.HashMap<>();

    /** 跨 clip 过渡时长，与作者状态机里 melee 的 transition 一致（TaCZ 默认 0.1s）。 */
    private static final float CLIP_BLEND_SECONDS = 0.1f;
    /** 服主 2026-11-07 14:37：不做事时每 10s 自动播一次检视（inspect），可被任何动作打断。 */
    private static final double INSPECT_IDLE_SECONDS = 10.0;
    /**
     * 打完一刀（左键挥砍结束 / 右键松手动作结束）之后多久来一次检视。
     * 服主 2026-11-07 19:20 要求：每次左键或右键松手后 0.5s 触发一次 inspect，
     * 原来的 10s 检视仍然保留（{@link #INSPECT_IDLE_SECONDS}）。
     */
    private static final double INSPECT_AFTER_ACTION_SECONDS = 0.5;

    private McsKnifeRenderer() {
    }

    /** 渲染入口在包围住一次物品渲染时设置；null 表示"不知道谁拿着"（展示框/掉落物），只播 idle。 */
    public static void setAnimator(LivingEntity entity) {
        animator = entity;
    }

    public static LivingEntity animator() {
        return animator;
    }

    /** 断线或切换世界时清空每个持有者的动画状态，避免新实体 tickCount 归零后时间戳倒退。 */
    public static void clearTracks() {
        TRACKS.clear();
        RevolverThirdPersonPose.clear();
        animator = null;
    }

    /**
     * 世界内（第三人称 / 展示框 / 地面）渲染。成功接管返回 true，调用方应取消原版渲染。
     *
     * <p><b>2026-11-09 服主选「方案 1」：逐字照抄 LR Tactical 的近战第三人称链</b>，
     * 也就是这些近战包（MCS2 / DeltaForce / FMIC）本来被设计成怎么显示。
     * 出处：{@code me.xjqsh.lrtactical.client.renderer.item.MeleeItemRenderer#renderByItem}。</p>
     *
     * <p>为什么不是 TaCZ 枪那套：TaCZ 1.1.4 的 {@code GunDisplay} 里<b>没有</b> {@code transforms}（复数）
     * 字段，只读 {@code transform}（单数）→ {@code GunTransform}；这些刀的 {@code transforms.thirdperson_*}
     * 是给 LR Tactical 用的，所以按 TaCZ 枪的 {@code thirdperson_hand} 节点 + 0.6 缩放去渲染，
     * 位置就"不是包里的数值"。LR 的链是：以物品原点为中心套包里那一组
     * {@code rotation/translation/scale}，再抬到 {@code (0.5,1.5,0.5)} 并绕 Z 转 180°。</p>
     */
    public static boolean renderWorld(ItemStack stack, ItemDisplayContext context, PoseStack poseStack, int light,
            int overlay) {
        return renderWorld(stack, context, poseStack, null, light, overlay);
    }

    public static boolean renderWorld(ItemStack stack, ItemDisplayContext context, PoseStack poseStack,
            MultiBufferSource bufferSource, int light, int overlay) {
        if (context.firstPerson() || context == ItemDisplayContext.GUI || context == ItemDisplayContext.HEAD) {
            return false;
        }
        McsKnifeAssets.Entry entry = McsKnifeAssets.entryOf(stack);
        if (entry == null) {
            return false;
        }
        McsKnifeModel model = entry.model();
        model.setRenderHand(false);
        poseStack.pushPose();
        try {
            // 2026-11-10 服主：「只要第三人称位置准确，不要动作」→ 用包里 geo 自带的
            // thirdperson_hand 节点（TaCZ 枪的定位机制，作者就是按这个节点摆的模型）。
            // 判定只看"包里有没有 author transforms"：
            //   · baseball_bat（pifu_hs_bat）有 transforms → 走 LR 链（服主确认过这个位置是对的）；
            //   · heavy_sabre（pifu_hs_sabre）是枪卡、没有 transforms → 走节点链。
            // 2026-11-10 19:30 回归修复：之前按 id 前缀强制 pifu_hs_* 走节点，把球棒的位置改坏了。
            boolean nodePose = entry.thirdPersonNode() || !entry.hasItemTransforms();
            if (nodePose) {
                applyNodeWorldPose(poseStack, model, context, entry.taczScale(context));
            } else {
                applyWorldPose(poseStack, entry.itemTransform(context), entry.displayOffset());
            }
            // 服主 2026-11-07 16:44：第三人称不要动作。
            // 2026-11-09 19:30 决定：第三人称连 static_idle 也不叠，直接画模型的绑定姿势。
            // 原因（离线实测，见 _knife_test/TpPoseTest）：static_idle 是第一人称的姿势层，它把
            // righthand 骨转 [90.41,-370.25,-87.97] 度，等于把刀横过来并整体甩到 -x 侧 0.46 格；
            // 每把刀的 static_idle 旋转都不同，于是「每把偏得还不一样」。绑定姿势下 25 把刀的
            // 握持中心都落在手锚点上（|中心| < 0.16 格），与包里 transforms 的预期一致。
            boolean thirdPersonHand = context == ItemDisplayContext.THIRD_PERSON_RIGHT_HAND
                    || context == ItemDisplayContext.THIRD_PERSON_LEFT_HAND;
            RevolverThirdPersonPose.WorldAnim tpAnim = (thirdPersonHand && animator != null
                    && "revolver".equals(entry.type())
                    && ("pifu_rsh12".equals(entry.id()) || "pifu_ayy_deagle".equals(entry.id())
                            || entry.id().startsWith("pifu_mcs_violet_silver")))
                    ? RevolverThirdPersonPose.worldAnim(animator, entry)
                    : null;
            if (tpAnim != null && tpAnim.clip() != null && !tpAnim.isDraw()) {
                model.applyClip(tpAnim.clip(), tpAnim.seconds());
                model.resetRootAndHandTransforms();
                model.hideBonesForThirdPerson(tpAnim.isRecoil(), tpAnim.isReload());
            } else {
                model.cleanAnimationTransform();
                model.hideBonesForThirdPerson();
            }
            // 皮肤自带的位移（display 卡的 display_offset）：节点链以前忽略它，导致
            // "作者摆好的位置"只能靠玩家本机 config 补。2026-11-11 起节点链也吃这个值，
            // 这样皮肤本身带着位置，发给别人也一致。
            if (nodePose && entry.displayOffset() != null) {
                poseStack.translate(entry.displayOffset().x, entry.displayOffset().y, entry.displayOffset().z);
            }
            // 第三人称开火瞬间叠加克制的额外枪口上抬倾角（绕各自握把支点原地转动，-X = 枪口朝上）
            if (tpAnim != null && tpAnim.isRecoil() && tpAnim.recoilKick() != 0.0f) {
                poseStack.translate(tpAnim.pivotX(), tpAnim.pivotY(), tpAnim.pivotZ());
                poseStack.mulPose(Axis.XP.rotationDegrees(-tpAnim.recoilKick() * 7.0f));
                poseStack.translate(-tpAnim.pivotX(), -tpAnim.pivotY(), -tpAnim.pivotZ());
            }
            // 第三人称切枪动作：RSH12 原地转枪 360°，A-Y 沿抛物线向上抛起（模型空间 -Y = 向上）并凌空翻满 360° 后落回掌心
            if (tpAnim != null && tpAnim.isDraw() && (tpAnim.drawSpinDeg() != 0.0f || tpAnim.drawLiftY() != 0.0f)) {
                if (tpAnim.drawLiftY() != 0.0f) {
                    poseStack.translate(0.0f, -tpAnim.drawLiftY(), 0.0f);
                }
                if (tpAnim.drawSpinDeg() != 0.0f) {
                    poseStack.translate(tpAnim.pivotX(), tpAnim.pivotY(), tpAnim.pivotZ());
                    poseStack.mulPose(Axis.XP.rotationDegrees(tpAnim.drawSpinDeg()));
                    poseStack.translate(-tpAnim.pivotX(), -tpAnim.pivotY(), -tpAnim.pivotZ());
                }
            }
            // 第三人称 / 多人视角下同步播放换弹/切枪机械音效（受原生枪声开关控制）
            if (tpAnim != null && (tpAnim.isReload() || tpAnim.isDraw()) && tpAnim.clip() != null) {
                RevolverThirdPersonPose.playThirdPersonSounds(animator, entry, tpAnim.clip(), tpAnim.seconds());
            }
            // 按皮肤微调（config/pifu.json → knifeTweak.perSkin.<id>）：直接传分量，零临时数组分配。
            float[] perSkin = com.pifu.Config.knifeTweakPerSkin.get(entry.id());
            if (perSkin != null && perSkin.length >= 7) {
                applyTweak(poseStack, perSkin[0], perSkin[1], perSkin[2],
                        perSkin[3], perSkin[4], perSkin[5], perSkin[6]);
            }
            model.render(poseStack, bufferSource, context, entry.renderType(), light, overlay);
            logTakeover(false, context, entry.id());
        } finally {
            model.restoreThirdPersonBones();
            poseStack.popPose();
        }        return true;
    }

    /**
     * 世界内定位链（LR Tactical 的 {@code MeleeItemRenderer#renderByItem}，逐行对应）：
     * <pre>
     * translate(0.5, 0.5, 0.5)
     * transform.apply(false, poseStack)        // 包里 display.transforms.&lt;槽名&gt;
     * translate(-0.5, -0.5, -0.5)
     * translate(display_offset)                // 包里可选，缺省不动
     * translate(0.5, 1.5, 0.5)
     * mulPose(ZP 180)                          // 等价于 TaCZ 枪的 scale(-1,-1,1)
     * </pre>
     *
     * <p>注意这里<b>不再</b>用 {@code thirdperson_hand} 节点，也<b>不再</b>乘 0.6 —— LR 的公式里没有这两步。</p>
     */
    private static final org.joml.Quaternionf ZP_180 = Axis.ZP.rotationDegrees(180.0f);
    private static final Vector3f SCALE_ONE = new Vector3f(1.0f, 1.0f, 1.0f);

    public static void applyWorldPose(PoseStack poseStack, ItemTransform transform, Vector3f displayOffset) {
        if (transform != null) {
            transform.apply(false, poseStack);
        }
        if (displayOffset != null) {
            poseStack.translate(displayOffset.x, displayOffset.y, displayOffset.z);
        }
        poseStack.translate(0.0f, 1.0f, 0.0f);
        poseStack.mulPose(ZP_180);
        applyTweak(poseStack, com.pifu.Config.knifeThirdPersonOffset, com.pifu.Config.knifeThirdPersonRotation,
                com.pifu.Config.knifeThirdPersonScale);
    }

    public static void applyNodeWorldPose(PoseStack poseStack, McsKnifeModel model, ItemDisplayContext context,
            Vector3f scale) {
        poseStack.translate(0.5f, 1.5f, 0.5f);
        poseStack.scale(-1.0f, -1.0f, 1.0f);
        applyPositioningNodeTransform(model.pathFor(context), poseStack, scale);
        poseStack.translate(0.0f, 1.5f, 0.0f);
        poseStack.scale(scale.x, scale.y, scale.z);
        poseStack.translate(0.0f, -1.5f, 0.0f);
        applyTweak(poseStack, com.pifu.Config.knifeThirdPersonOffset, com.pifu.Config.knifeThirdPersonRotation,
                com.pifu.Config.knifeThirdPersonScale);
    }

    public static void applyFirstPersonPose(PoseStack poseStack, McsKnifeModel model) {
        poseStack.translate(0.0f, 1.5f, 0.0f);
        poseStack.mulPose(ZP_180);
        poseStack.translate(0.0f, 1.5f, 0.0f);
        poseStack.mulPose(model.idleViewInverse());
        poseStack.translate(0.0f, -1.5f, 0.0f);
        applyTweak(poseStack, com.pifu.Config.knifeFirstPersonOffset, com.pifu.Config.knifeFirstPersonRotation,
                com.pifu.Config.knifeFirstPersonScale);
    }

    private static void applyTweak(PoseStack poseStack, float[] offset, float[] rotation, float scale) {
        applyTweak(poseStack, offset[0], offset[1], offset[2], rotation[0], rotation[1], rotation[2], scale);
    }

    private static void applyTweak(PoseStack poseStack, float ox, float oy, float oz,
                                   float rx, float ry, float rz, float scale) {
        if (ox != 0.0f || oy != 0.0f || oz != 0.0f) {
            poseStack.translate(ox, oy, oz);
        }
        if (rx != 0.0f) {
            poseStack.mulPose(Axis.XP.rotationDegrees(rx));
        }
        if (ry != 0.0f) {
            poseStack.mulPose(Axis.YP.rotationDegrees(ry));
        }
        if (rz != 0.0f) {
            poseStack.mulPose(Axis.ZP.rotationDegrees(rz));
        }
        if (scale != 1.0f) {
            poseStack.scale(scale, scale, scale);
        }
    }

    public static boolean renderFirstPerson(ItemStack stack, PoseStack poseStack, int light, float partialTick) {
        return renderFirstPerson(stack, poseStack, null, light, partialTick);
    }

    public static boolean renderFirstPerson(ItemStack stack, PoseStack poseStack, MultiBufferSource bufferSource,
            int light, float partialTick) {
        McsKnifeAssets.Entry entry = McsKnifeAssets.entryOf(stack);
        if (entry == null) {
            return false;
        }
        McsKnifeModel model = entry.model();
        model.setRenderHand(true);
        LivingEntity previous = animator;
        animator = Minecraft.getInstance().player;
        poseStack.pushPose();
        try {
            applyFirstPersonPose(poseStack, model);
            applyPose(model, entry, partialTick);
            model.render(poseStack, bufferSource, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND,
                    entry.renderType(), light, overlay());
            logTakeover(true, ItemDisplayContext.FIRST_PERSON_RIGHT_HAND, entry.id());
        } finally {
            poseStack.popPose();
            animator = previous;
        }
        return true;
    }

    /** 位掩码去重，消除每帧字符串拼接与 ConcurrentHashMap 哈希查找。 */
    private static int loggedWorldMask;
    private static boolean loggedFirstPerson;

    private static void logTakeover(boolean firstPerson, ItemDisplayContext context, String skinId) {
        if (firstPerson) {
            if (!loggedFirstPerson) {
                loggedFirstPerson = true;
                com.pifu.knife.KnifeLog.LOGGER.info("mcs knife: first-person rendered ({}, skin {})", context.name(), skinId);
            }
            return;
        }
        int bit = 1 << context.ordinal();
        if ((loggedWorldMask & bit) == 0) {
            loggedWorldMask |= bit;
            com.pifu.knife.KnifeLog.LOGGER.info("mcs knife: world rendered ({}, skin {})", context.name(), skinId);
        }
    }

    /** TaCZ：叶子→根，先旋转后沿该骨 pivot 反向平移（零分配短路）。 */
    private static void applyPositioningNodeTransform(List<BedrockPart> nodePath, PoseStack poseStack, Vector3f scale) {
        if (nodePath == null) {
            return;
        }
        Vector3f factor = scale == null ? SCALE_ONE : scale;
        poseStack.translate(0.0f, 1.5f, 0.0f);
        for (int i = nodePath.size() - 1; i >= 0; --i) {
            BedrockPart part = nodePath.get(i);
            if (part.xRot != 0.0f) {
                poseStack.mulPose(Axis.XP.rotation(part.xRot));
            }
            if (part.yRot != 0.0f) {
                poseStack.mulPose(Axis.YP.rotation(part.yRot));
            }
            if (part.zRot != 0.0f) {
                poseStack.mulPose(Axis.ZP.rotation(part.zRot));
            }
            if (part.getParent() != null) {
                poseStack.translate(-part.x * factor.x * 0.0625f, -part.y * factor.y * 0.0625f,
                        -part.z * factor.z * 0.0625f);
            } else {
                poseStack.translate(-part.x * factor.x * 0.0625f, (1.5f - part.y * 0.0625f) * factor.y,
                        -part.z * factor.z * 0.0625f);
            }
        }
        poseStack.translate(0.0f, -1.5f, 0.0f);
    }

    /** 每个持有者自己的蓄力/过渡状态（用实体 id 分账，多人时不互相串）。 */
    private static final class ChargeTrack {
        private boolean charging;
        private double releaseStart = Double.NEGATIVE_INFINITY;
        /** 当前这一刀（左键挥砍）是否还在进行，以及这一刀选中的 melee_1/melee_2 与起手时刻。 */
        private boolean swinging;
        private ObjectAnimation swingClip;
        /** 左键挥砍的序号：FMIC 枪格式武器按 attack_1 → attack_2 → attack_3 依次轮播。 */
        private int swingIndex;
        private double swingStart;
        private float lastAttack;
        /**
         * 这一刀刚打完（左键挥砍结束 / 右键松手动作结束）时为 true，
         * 表示下一次检视只等 {@link #INSPECT_AFTER_ACTION_SECONDS}，而不是 10s。
         */
        private boolean quickInspect;
        /** 上一次看到的手里那把刀；换刀时重置 draw / 蓄力状态。 */
        private String lastSkin;
        /** 刚换上这把刀的时刻（播 draw 用）。 */
        private double drawStart = Double.NEGATIVE_INFINITY;
        /** 这一次切刀挑中的 draw clip（不同皮肤包的 clip 名不一样，见 {@code Entry#clipDraw}）。 */
        private ObjectAnimation drawClip;
        /** 上一次渲染这把刀的时刻（判断"切回来"用，纳秒）。 */
        private long lastRenderNanos;
        /**
         * 枪械皮肤（type=revolver）的开火后坐：右键按下即播 melee_3。
         * 枪不像刀那样"按住蓄力、松手出招"，wathe 的左轮是右键立刻开火，
         * 所以这里直接跟右键的按下沿，不走 charging/release 那套。
         */
        private boolean lastUseDown;
        private ObjectAnimation recoilClip;
        private double recoilStart = Double.NEGATIVE_INFINITY;
        private ObjectAnimation reloadClip;
        private double reloadStart = Double.NEGATIVE_INFINITY;
        private boolean reloadedThisCooldown;
        /** 切换到其他物品栏时置 true，切回时立即触发 draw 并中止未播完的换弹。 */
        private boolean switchedAway;
        private int lastSelectedSlot = -1;
        private boolean skipNextBlend;
        /** 上一帧真正采样的各层 clip 与时间，用于切换时重建"起点姿态"。 */
        private ObjectAnimation lastClip;
        private float lastSeconds;
        private ObjectAnimation lastMove;
        private float lastMoveTime;
        private float lastMainTime;
        private McsKnifeModel lastModel;
        /** 过渡起点姿态快照 + 起始时刻。 */
        private float[] blendFrom;
        private long blendStartNanos;
        /** 当前移动层 clip 名与它开始的时刻（作者 {@code UspAnimation.State.movement/movementAt}）。 */
        private String moveClip = "";
        /** 上一帧播到的音效时间点（秒）与当前挂着的 clip，用来只播"新跨过"的关键帧。 */
        private ObjectAnimation soundClip;
        private float soundTime;
        private long moveStartNanos;
        private boolean sprinting;
        /** 检视（inspect）：上一次"有动作"的时刻，以及这一遍检视的起手时刻（0 = 没在播）。 */
        private long lastActivityNanos = System.nanoTime();
        private long inspectStart;
        /** 这一遍检视挑中的 clip（5t9m2k 那组是三选一，播到一半不能再换）。 */
        private ObjectAnimation inspectClip;
        /**
         * 双形态皮肤（DF 的 {@code annihil}）这一次抽出的是不是天使形态。
         * 作者 lua 是在状态机 {@code initialize} 里 {@code math.random(0,1)} 抽一次，
         * 也就是"每次把刀拿出来时随机"，这里跟着"换刀/切回来"在同一步里抽。
         */
        private boolean angelForm;
    }

    /**
     * 玩家主手切换到非骨骼武器（含空手或其他物品栏）时调用：
     * 立即中止正在播放的换弹/后坐动画，并标记已切换离开；
     * 切回时若仍处于同一轮冷却中，不会继续或重播换弹动画。
     */
    public static void notifySwitchedAway(LivingEntity holder) {
        if (holder == null) {
            return;
        }
        RevolverThirdPersonPose.notifySwitchedAway(holder);
        ChargeTrack track = TRACKS.get(holder.getId());
        if (track == null) {
            return;
        }
        track.switchedAway = true;
        track.reloadClip = null;
        track.reloadStart = Double.NEGATIVE_INFINITY;
        track.recoilClip = null;
        track.recoilStart = Double.NEGATIVE_INFINITY;
        track.soundClip = null;
        track.blendFrom = null;
        track.lastClip = null;
        track.lastUseDown = false;
    }

    private static ChargeTrack track(LivingEntity holder) {
        // 防泄漏：实体 id 会被复用，表也不该无限长（超过 256 个持有者时直接清空重来）。
        if (TRACKS.size() > 256) {
            TRACKS.clear();
        }
        return TRACKS.computeIfAbsent(holder.getId(), id -> new ChargeTrack());
    }

    /**
     * 采样 clip，并在<b>切换 clip 的那一小段时间</b>里把两段姿态插值。
     *
     * <p>作者的三段 melee 都从"战斗姿态"起手、结束时停在同一"战斗姿态"，而 idle 是静止姿态；
     * 硬切会让第一帧突然跳到离画面 2.4 格的起手位、打完又"抖回"。
     * TaCZ 用 {@code runAnimation(..., transitionTime)} 抹平这段，这里用同样的 0.1s 线性/slerp 过渡。</p>
     *
     * <p>只对"同一把刀（同一模型实例）"做过渡：换刀时模型不同，clip 里的骨名可能不存在，
     * 绝不能拿旧 clip 去驱动新模型。</p>
     */
    private static void applyPose(McsKnifeModel model, McsKnifeAssets.Entry entry, float partialTick) {
        LivingEntity holder = animator;
        if (holder == null) {
            model.applyLayers(entry.clip("static_idle"), 0.0f, entry.clip("idle"), 0.0f, null, 0.0f);
            return;
        }
        ChargeTrack track = track(holder);
        // 先算主轨：它决定双形态（angelForm）以及移动轨要不要让位（见 pickMoveClip）。
        Clipboard main = pickMainClip(entry, holder, partialTick);
        ObjectAnimation mainClip = main == null ? null : main.animation();
        ObjectAnimation base = entry.clipForm("static_idle", track.angelForm);
        float baseSeconds = baseTime(holder, partialTick, base);
        ObjectAnimation move = pickMoveClip(entry, holder, partialTick, mainClip != null);
        float moveTime = moveTime(holder, partialTick, move);
        if (track.lastModel != model) {
            track.lastModel = model;
            track.lastClip = null;
            track.blendFrom = null;
        }
        if (track.skipNextBlend) {
            track.skipNextBlend = false;
            track.blendFrom = null;
            track.lastClip = mainClip;
        } else if (track.lastClip != mainClip || (mainClip == null && track.lastMove != move)) {
            // 换主轨动作或移动状态切换：用"上一帧的合成结果"当过渡起点（基础层 + 移动层 + 旧主轨）。
            model.applyLayers(base, baseSeconds, track.lastMove, track.lastMoveTime, track.lastClip, track.lastMainTime);
            track.blendFrom = model.capturePose();
            track.blendStartNanos = System.nanoTime();
            track.lastClip = mainClip;
        }
        model.applyLayers(base, baseSeconds, move, moveTime, mainClip, main == null ? 0.0f : main.seconds());
        track.lastMove = move;
        track.lastMoveTime = moveTime;
        track.lastMainTime = main == null ? 0.0f : main.seconds();
        if (track.blendFrom != null) {
            float alpha = (System.nanoTime() - track.blendStartNanos) / 1.0E9f / CLIP_BLEND_SECONDS;
            if (alpha >= 1.0f) {
                track.blendFrom = null;
            } else {
                model.blendFrom(track.blendFrom, alpha);
            }
        }
        playClipSounds(holder, track, entry, mainClip, main == null ? 0.0f : main.seconds());
    }

    /**
     * 第一人称基础层 {@code static_idle} 的播放时间。
     *
     * <p>r42 起作者把待机呼吸摆动放进了 6.6 秒循环的 {@code static_idle}（此前各皮肤的该轨
     * 都是恒定姿态，固定采样 0 秒看不出区别）。按玩家 tick + partialTick 推进，并在
     * double 精度下先对时长取模，避免长时间游玩后 float 秒数过大导致循环抖动；非循环轨
     * 仍交给 {@link McsKnifeModel#clipTime} 钳制末帧。</p>
     */
    private static float baseTime(LivingEntity holder, float partialTick, ObjectAnimation base) {
        if (holder == null || base == null) {
            return 0.0f;
        }
        double seconds = (holder.tickCount + (double) partialTick) / 20.0;
        float length = base.getMaxEndTimeS();
        if (length > 0.0f && base.playType == ObjectAnimation.PlayType.LOOP) {
            return (float)(seconds % length);
        }
        return (float)seconds;
    }

    /** 音效播放距离（格）。和 TaCZ 的 {@code DEFAULT_GUN_OTHER_SOUND_DISTANCE} 同一个量级。 */
    private static final int SOUND_DISTANCE = 8;

    /**
     * 播放当前主轨 clip 里"这一帧新跨过"的音效关键帧。
     *
     * <p>TaCZ 用 {@code ObjectAnimationRunner} 驱动音效；我们是按帧直接采样 clip，所以自己记住
     * 上一次播到的时间点，只播 {@code (上次, 现在]} 这一段。clip 一变就归零重来。</p>
     */
    private static void playClipSounds(LivingEntity holder, ChargeTrack track, McsKnifeAssets.Entry entry,
                                       ObjectAnimation clip, float seconds) {
        if (holder == null || clip == null || clip.getSoundChannel() == null) {
            return;
        }
        if (track.soundClip != clip) {
            track.soundClip = clip;
            track.soundTime = -0.001f;
        }
        float now = McsKnifeModel.clipTime(clip, seconds);
        float from = track.soundTime;
        if (now <= from) {
            track.soundTime = now;
            return;
        }
        if (soundAllowed(entry, clip.name)) {
            clip.getSoundChannel().playSound(from, now, holder, SOUND_DISTANCE, 1.0f, 1.0f);
        }
        track.soundTime = now;
    }

    /**
     * 音效分类（对应 {@code config/pifu.json → knifeSounds.*} 及主 mod 原生 {@code SkinSounds} 开关）。
     *
     * <p>枪械皮肤（{@code revolver}）优先读取主 mod 皮肤背包原生「枪声：开/关」按钮
     * （{@link com.habitrain.lottery.api.skin.client.SkinSoundPreferences}），与沙漠之鹰 / USP-S 保持完全一致；
     * 刀/球棒皮肤保持原有分类开关。</p>
     */
    private static boolean soundAllowed(McsKnifeAssets.Entry entry, String clipName) {
        if (clipName == null) {
            return false;
        }
        boolean isAction = clipName.startsWith("melee") || clipName.startsWith("attack")
                || clipName.startsWith("shoot") || clipName.startsWith("reload")
                || clipName.startsWith("inspect") || clipName.startsWith("draw") || clipName.startsWith("put_away");
        if (!isAction) {
            return false;
        }
        if (entry != null && "revolver".equals(entry.type())) {
            // Rsh12 / A-Y / 紫晶银纹·玩家右手 R46 的开火声由服务端确认枪击后统一广播
            // （或由广播下发的枪声事件播放），避免客户端按键预测、第一人称动画音轨与服务端拦截重复发声。
            if (("pifu_rsh12".equals(entry.id()) || "pifu_ayy_deagle".equals(entry.id())
                    || "pifu_mcs_violet_silver_r46".equals(entry.id()))
                    && (clipName.startsWith("melee") || clipName.startsWith("shoot"))) {
                return false;
            }
            return revolverSoundEnabled(entry.id());
        }
        if (clipName.startsWith("melee") || clipName.startsWith("attack") || clipName.startsWith("shoot")) {
            return com.pifu.Config.knifeSoundSwing;
        }
        if (clipName.startsWith("inspect")) {
            return com.pifu.Config.knifeSoundInspect;
        }
        if (clipName.startsWith("draw") || clipName.startsWith("put_away") || clipName.startsWith("reload")) {
            return com.pifu.Config.knifeSoundDraw;
        }
        return false;
    }

    private static boolean revolverSoundEnabled(String skinId) {
        if ("pifu_rsh12".equals(skinId) && com.pifu.Config.rsh12SoundMode == 0) {
            return false;
        }
        try {
            if (skinId != null && com.habitrain.lottery.api.skin.SkinSounds.supports("revolver", skinId)) {
                return com.habitrain.lottery.api.skin.client.SkinSoundPreferences.isEnabled("revolver", skinId);
            }
        } catch (Throwable ignored) {
        }
        return com.pifu.Config.gunSounds;
    }

    public static boolean isRevolverSoundEnabled(ItemStack stack, String skinId) {
        if ("pifu_rsh12".equals(skinId) && com.pifu.Config.rsh12SoundMode == 0) {
            return false;
        }
        try {
            if (skinId != null && com.habitrain.lottery.api.skin.SkinSounds.supports("revolver", skinId)) {
                return stack != null && !stack.isEmpty()
                        ? com.habitrain.lottery.api.skin.SkinSounds.isEnabled(stack)
                        : com.habitrain.lottery.api.skin.client.SkinSoundPreferences.isEnabled("revolver", skinId);
            }
        } catch (Throwable ignored) {
        }
        return com.pifu.Config.gunSounds;
    }

    /**
     * 主轨（一次性动作）选择，对齐服主 2026-11-07 14:08 的要求（m01932）：
     * <ul>
     *   <li>左键挥砍 → {@code melee_1} / {@code melee_2} 里随机一段（作者 state machine 的 {@code attack_left}）；</li>
     *   <li>右键<b>按住蓄力期间不放任何主轨动作</b>（原版刀按右键只是端着），
     *       <b>松手</b>那一刻才播 {@code melee_3}（作者的 {@code attack_right} 动作）；</li>
     *   <li>换刀 → 播一次 {@code draw}；其余时间主轨为空（只留基础层 + 移动层）。</li>
     * </ul>
     *
     * <p>{@code melee_3} 没有官方入口（原版刀只有蓄力状态），所以在渲染侧按持有者记住
     * "上一帧在蓄力、这一帧不在了"，从那一刻起按经过的时间播一段 release。</p>
     *
     * <p>动画跟随的是<b>当前被渲染的持有者</b>（`ItemInHandRenderer#renderItem` 设置），
     * 所以别人手里的刀播的是他自己的动作；展示框/掉落物没有持有者，只播 idle。</p>
     */
    private static Clipboard pickMainClip(McsKnifeAssets.Entry entry, LivingEntity holder, float partialTick) {
        double now = (holder.tickCount + partialTick) / 20.0;
        ChargeTrack track = track(holder);
        // 换刀 = 换皮肤，或者"这把刀刚从别处切回来"（上一帧没渲染它 → 中间有 >0.25s 的空档），
        // 或者重生/切维导致 holder.tickCount 归零（now 倒退小于上次起点时刻）。
        long nowNanos = System.nanoTime();
        boolean reappeared = track.lastRenderNanos != 0L && nowNanos - track.lastRenderNanos > 250_000_000L;
        boolean clockReset = (track.drawStart > Double.NEGATIVE_INFINITY && now < track.drawStart)
                || (track.swinging && now < track.swingStart)
                || (track.releaseStart > Double.NEGATIVE_INFINITY && now < track.releaseStart)
                || (track.recoilStart > Double.NEGATIVE_INFINITY && now < track.recoilStart)
                || (track.reloadStart > Double.NEGATIVE_INFINITY && now < track.reloadStart);
        int selectedSlot = holder instanceof net.minecraft.world.entity.player.Player p ? p.getInventory().selected : -1;
        boolean slotChanged = selectedSlot >= 0 && track.lastSelectedSlot >= 0 && selectedSlot != track.lastSelectedSlot;
        boolean switched = !entry.id().equals(track.lastSkin) || reappeared || clockReset || track.switchedAway || slotChanged;
        track.lastRenderNanos = nowNanos;
        track.switchedAway = false;
        track.lastSelectedSlot = selectedSlot;
        if (switched) {
            track.lastSkin = entry.id();
            track.drawStart = now;
            // 双形态皮肤：作者状态机在 initialize 里 math.random(0,1) 抽一次形态，这里同样"拿出来时抽"。
            track.angelForm = entry.hasAngelForm() && holder.getRandom().nextBoolean();
            track.drawClip = entry.clipDraw(holder.getRandom(), track.angelForm);
            track.inspectStart = 0L;
            track.inspectClip = null;
            track.charging = false;
            track.releaseStart = Double.NEGATIVE_INFINITY;
            track.swinging = false;
            track.recoilClip = null;
            track.recoilStart = Double.NEGATIVE_INFINITY;
            track.reloadClip = null;
            track.reloadStart = Double.NEGATIVE_INFINITY;
            // 枪械皮肤切到别的物品栏再切回来时，若仍处于本轮冷却期，不再继续或重播换弹动画；
            // 只有等本次冷却彻底结束后，下一次开火进入冷却才会重新播放一次换弹。
            boolean revolverOnCooldown = "revolver".equals(entry.type())
                    && holder instanceof net.minecraft.world.entity.player.Player p
                    && !holder.getMainHandItem().isEmpty()
                    && p.getCooldowns().isOnCooldown(holder.getMainHandItem().getItem());
            track.reloadedThisCooldown = revolverOnCooldown;
            track.soundClip = null;
            track.lastUseDown = false;
            track.skipNextBlend = true;
        }
        // 枪械皮肤：右键按下沿（且不在冷却期）= 开火，立刻播 melee_3（无前摇射击后坐）；
        // 进入冷却后自动衔接播放 reload（换弹动画）。
        if ("revolver".equals(entry.type())) {
            ItemStack held = holder.getMainHandItem();
            boolean onCooldown = holder instanceof net.minecraft.world.entity.player.Player player
                    && !held.isEmpty()
                    && player.getCooldowns().isOnCooldown(held.getItem());
            boolean useDown = net.minecraft.client.Minecraft.getInstance().options.keyUse.isDown();
            if (useDown && !track.lastUseDown && !onCooldown) {
                track.recoilClip = entry.clipHeavy(track.angelForm);
                track.recoilStart = now;
                track.reloadClip = null;
                track.reloadStart = Double.NEGATIVE_INFINITY;
                track.soundClip = null;
                markBusy(track, nowNanos);
            }
            track.lastUseDown = useDown;
            if (!onCooldown) {
                track.reloadedThisCooldown = false;
                track.reloadClip = null;
                track.reloadStart = Double.NEGATIVE_INFINITY;
            }
            if (track.recoilClip != null) {
                double elapsed = now - track.recoilStart;
                if (elapsed >= 0.0 && elapsed < track.recoilClip.getMaxEndTimeS()) {
                    markBusy(track, nowNanos);
                    return new Clipboard(track.recoilClip, (float) elapsed);
                }
                track.recoilClip = null;
                // 枪械皮肤不走 0.5s 快速检视，严格等人物站着不动满 10s 才触发检视。
                if (!onCooldown) {
                    markBusy(track, nowNanos);
                }
            }
            if (onCooldown) {
                if (track.reloadClip == null && !track.reloadedThisCooldown) {
                    ObjectAnimation reload = entry.clipReload(track.angelForm);
                    if (reload != null) {
                        track.reloadClip = reload;
                        track.reloadStart = now;
                        track.reloadedThisCooldown = true;
                        track.soundClip = null;
                    }
                }
                if (track.reloadClip != null) {
                    double elapsed = now - track.reloadStart;
                    if (elapsed >= 0.0 && elapsed < track.reloadClip.getMaxEndTimeS()) {
                        markBusy(track, nowNanos);
                        return new Clipboard(track.reloadClip, (float) elapsed);
                    }
                    track.reloadClip = null;
                }
                markBusy(track, nowNanos);
            }
        }
        // 用"手里正被使用的物品是不是 MCS2 刀皮"判断，而不是 ItemStack 同一个实例：
        // 渲染时拿到的 stack 常常是副本，用 == 会永远不成立。
        boolean using = !"revolver".equals(entry.type())
                && holder.isUsingItem() && McsKnifeAssets.skinIdOf(holder.getUseItem()) != null;
        if (using) {
            track.charging = true;
        } else if (track.charging) {
            track.charging = false;
            track.releaseStart = now;
        }
        // 原版皮的右键是"蓄力→松手才出手"：按住期间不放心主轨动作（只留基础层 + 移动层），
        // 松手那一刻才播作者的右键攻击动作 melee_3。
        //
        // 松手瞬间游戏自己可能会触发一次 swing（attackAnim>0）；那一次属于"这次右键"，必须让位给
        // melee_3，所以 release 刚起手的前 0.2s 里压过挥砍；之后玩家再左键，正常按挥砍播。
        boolean releasing = track.releaseStart > Double.NEGATIVE_INFINITY;
        float attack = holder.getAttackAnim(partialTick);
        if (releasing) {
            ObjectAnimation release = entry.clipHeavy(track.angelForm);
            double elapsed = now - track.releaseStart;
            if (release != null && elapsed >= 0.0 && elapsed < release.getMaxEndTimeS()) {
                if (attack <= 0.0f || elapsed < 0.2) {
                    markBusy(track, nowNanos);
                    return new Clipboard(release, (float) elapsed);
                }
            } else {
                track.releaseStart = Double.NEGATIVE_INFINITY;
                track.quickInspect = true;
                releasing = false;
            }
        }
        if (attack > 0.0f) {
            // 作者状态机：attack_left 时在 melee_1 / melee_2 里随机挑一段。
            // newSwing 只在"上一帧还没挥、这一帧开始挥"时成立（同 McsKnifeTimeline 的 wasSwinging）。
            if (track.lastAttack <= 0.0f) {
                track.swinging = true;
                track.swingStart = now;
                // 作者状态机：attack_left 时挑一段。MCS2/DF 是 melee_1/melee_2（DF 交替、MCS2 随机），
                // FMIC 枪格式武器（球棒）是 attack_1 → attack_2 → attack_3 **依次轮播**。
                // 注意先取本次要用的下标再自增，否则第一刀会从 index 1 开始（第二段）。
                track.swingClip = entry.clipSwing(holder.getRandom(), track.angelForm, track.swingIndex);
                track.swingIndex++;
            }
        }
        track.lastAttack = attack;
        // 挥砍按 clip 自己的时长自然播放（作者 McsKnifeTimeline 也是"begin 起算 + 到时长为止"），
        // 不再压缩进原版 swing 的 ~0.3s（那样是 3 倍速，服主 14:27 反馈"速度有点快"）。
        if (track.swinging && track.swingClip != null) {
            double elapsed = now - track.swingStart;
            if (elapsed < track.swingClip.getMaxEndTimeS()) {
                markBusy(track, nowNanos);
                return new Clipboard(track.swingClip, (float) Math.max(0.0, elapsed));
            }
            track.swinging = false;
            track.quickInspect = true;
        }
        ObjectAnimation draw = track.drawClip;
        double drawElapsed = now - track.drawStart;
        if (draw != null && drawElapsed >= 0.0 && drawElapsed < draw.getMaxEndTimeS()) {
            markBusy(track, nowNanos);
            return new Clipboard(draw, (float) drawElapsed);
        }
        // 检视：服主 2026-11-07 14:37 定 —— "不做动作时每 10s 播一次 inspect，能被其他动作打断"。
        // 服主明确"不包括走的动作"：走路是移动层（BLENDING），检视是主轨，两者本来就并存，
        // 所以走/跑既不算"在做事"、也不会打断检视；左键、右键蓄力/松手、切刀才会打断并重置计时。
        if (using || releasing || attack > 0.0f || track.swinging) {
            markBusy(track, nowNanos);
            return null;
        }
        // 枪械皮肤：必须人物站着不动满 10s 才触发检视；走路/奔跑/跳跃立即重置计时并打断检视。
        if ("revolver".equals(entry.type())) {
            double dx = holder.getX() - holder.xo;
            double dy = holder.getY() - holder.yo;
            double dz = holder.getZ() - holder.zo;
            boolean moved = dx * dx + dz * dz > 1.0E-4 || Math.abs(dy) > 1.0E-3 || !holder.onGround();
            if (moved) {
                markBusy(track, nowNanos);
                return null;
            }
            track.quickInspect = false;
        }
        if (track.inspectStart == 0L) {
            // 刚打完一刀 → 只等 0.5s 就检视；否则走原来的 10s 空闲检视。
            double idleSeconds = track.quickInspect ? INSPECT_AFTER_ACTION_SECONDS : INSPECT_IDLE_SECONDS;
            if (nowNanos - track.lastActivityNanos < (long) (idleSeconds * 1.0E9)) {
                return null;
            }
            track.quickInspect = false;
            track.inspectStart = nowNanos;
            track.inspectClip = entry.clipInspect(holder.getRandom(), track.angelForm);
        }
        ObjectAnimation inspect = track.inspectClip;
        if (inspect == null) {
            track.inspectStart = 0L;
            return null;
        }
        double inspectElapsed = (nowNanos - track.inspectStart) / 1.0E9;
        if (inspectElapsed >= inspect.getMaxEndTimeS()) {
            // 一遍播完，重新开始数 10s。
            track.inspectStart = 0L;
            track.inspectClip = null;
            track.lastActivityNanos = nowNanos;
            return null;
        }
        return new Clipboard(inspect, (float) Math.max(0.0, inspectElapsed));
    }

    /** 有任何动作在发生：立即打断检视并重置空闲计时。 */
    private static void markBusy(ChargeTrack track, long nowNanos) {
        track.inspectStart = 0L;
        track.inspectClip = null;
        track.lastActivityNanos = nowNanos;
    }

    /**
     * 移动层（混合轨道行）选段，逐字复刻作者 {@code UspAnimation.tick} 的判定：
     * 静止 → 无移动层；走 → {@code walk_forward} / {@code walk_backward} / {@code walk_sideway}
     * （按"位移方向 vs 身体朝向"分，横向优先，与原版 {@code |side| > |forward|} 一致）；
     * 疾跑 → {@code run_start}（一次性）→ {@code run}；停下 → {@code run_end}（一次性）→ 走/静止。
     */
    private static ObjectAnimation pickMoveClip(McsKnifeAssets.Entry entry, LivingEntity holder, float partialTick,
                                                boolean mainActive) {
        if (holder == null) {
            return entry.clip("idle");
        }
        ChargeTrack track = track(holder);
        // 作者在 tick 里用"上一位置差"判移动：dx*dx+dz*dz > 1e-4
        double dx = holder.getX() - holder.xo;
        double dz = holder.getZ() - holder.zo;
        boolean moving = dx * dx + dz * dz > 1.0E-4;
        double yaw = Math.toRadians(holder.yBodyRot);
        double forward = -dx * Math.sin(yaw) + dz * Math.cos(yaw);
        double side = dx * Math.cos(yaw) + dz * Math.sin(yaw);
        String walking = !moving ? "" : (Math.abs(side) > Math.abs(forward)
                ? "walk_sideway"
                : (forward < 0.0 ? "walk_backward" : "walk_forward"));
        boolean running = holder.isSprinting() && moving;
        long now = System.nanoTime();
        if (mainActive && hasPackMovementGate(entry)) {
            // DF 包的 default_melee_state_machine.lua（第 129-140 行、第 193 行）规定：
            // 主轨 MAIN_TRACK 在播动作时，移动轨只允许进 walk 分支，永远不进 run；
            // 而 DF 包里没有 walk_* / idle，所以实际效果 = 主轨动作期间移动层为空。
            // 只对 DF 这一批皮肤生效，MCS2 保持原来的并行叠加（服主 2026-11-08 决定）。
            track.sprinting = running;
            if (!walking.equals(track.moveClip)) {
                track.moveClip = walking;
                track.moveStartNanos = now;
            }
            if (walking.isEmpty()) {
                return null;
            }
            ObjectAnimation walkClip = entry.clipForm(walking, track.angelForm);
            return walkClip != null ? walkClip : entry.clipForm("idle", track.angelForm);
        }
        String movement;
        if (running && !track.sprinting) {
            movement = "run_start";
        } else if (!running && track.sprinting) {
            movement = "run_end";
        } else if (running) {
            movement = track.moveClip.equals("run_start") && elapsedSeconds(track, now) < duration(entry, "run_start")
                    ? "run_start" : "run";
        } else {
            movement = track.moveClip.equals("run_end") && elapsedSeconds(track, now) < duration(entry, "run_end")
                    ? "run_end" : walking;
        }
        track.sprinting = running;
        if (!movement.equals(track.moveClip)) {
            track.moveClip = movement;
            track.moveStartNanos = now;
        }
        if (movement.isEmpty()) {
            return "revolver".equals(entry.type()) ? entry.clipForm("idle", track.angelForm) : null;
        }
        ObjectAnimation clip = entry.clipForm(movement, track.angelForm);
        return clip != null ? clip : entry.clipForm("idle", track.angelForm);
    }

    /**
     * 包自带状态机里"主轨动作期间禁止进入 run"的那一类皮肤（DF 包与枪械皮肤）。
     * 判据用皮肤 id 前缀/类型，与 {@code McsKnifeAssets.ENTRY_PREFIXES} 里的写法保持一致。
     */
    private static boolean hasPackMovementGate(McsKnifeAssets.Entry entry) {
        return entry != null && ((entry.id() != null && entry.id().startsWith("pifu_df_"))
                || "revolver".equals(entry.type()));
    }

    private static float duration(McsKnifeAssets.Entry entry, String name) {
        ObjectAnimation clip = entry.clip(name);
        return clip == null ? 0.0f : clip.getMaxEndTimeS();
    }

    private static float elapsedSeconds(ChargeTrack track, long now) {
        return (now - track.moveStartNanos) / 1.0E9f;
    }

    /**
     * 移动层时间：作者 {@code UspAnimation.frame} 里是
     * {@code movementSeconds = (now - state.movementAt)/1000}，循环段再 {@code %= duration}，
     * {@code run_start}/{@code run_end} 这类一次性段用 {@code min(seconds, duration)}。
     * 也就是<b>按 clip 自己的时长自然播放</b>，不做任何速度改写。
     */
    private static float moveTime(LivingEntity holder, float partialTick, ObjectAnimation clip) {
        if (clip == null || holder == null) {
            return 0.0f;
        }
        ChargeTrack track = track(holder);
        float elapsed = Math.max(0.0f, elapsedSeconds(track, System.nanoTime()));
        float length = Math.max(clip.getMaxEndTimeS(), 1.0E-4f);
        String name = clip.name;
        boolean once = name.equals("run_start") || name.equals("run_end");
        return once ? Math.min(elapsed, length) : elapsed % length;
    }

    private static float partialTick() {
        return Minecraft.getInstance().getTimer().getGameTimeDeltaPartialTick(true);
    }

    private static int overlay() {
        return net.minecraft.client.renderer.texture.OverlayTexture.NO_OVERLAY;
    }

    private record Clipboard(ObjectAnimation animation, float seconds) {
    }
}
