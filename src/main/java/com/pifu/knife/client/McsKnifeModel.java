package com.pifu.knife.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.mojang.math.Axis;
import com.pifu.knife.api.client.animation.ObjectAnimation;
import com.pifu.knife.client.model.BedrockAnimatedModel;
import com.pifu.knife.client.model.IFunctionalRenderer;
import com.pifu.knife.client.model.bedrock.BedrockPart;
import com.pifu.knife.client.resource.pojo.model.BedrockModelPOJO;
import com.pifu.knife.client.resource.pojo.model.BedrockVersion;
import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.entity.player.PlayerRenderer;
import net.minecraft.world.entity.HumanoidArm;
import net.minecraft.world.item.ItemDisplayContext;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Quaternionf;

/**
 * MCS2 刀皮模型（bedrock 骨模型 + 原版 TaCZ 姿势节点）。
 *
 * <p>坐标系与 TaCZ 完全一致：节点存 {@code pivot}（根节点 y 为 {@code 24 - pivot.y}），
 * 骨骼旋转存弧度。姿势节点名与 TaCZ 的枪一致：
 * {@code thirdperson_hand} / {@code fixed} / {@code ground} / {@code idle_view}，
 * 手部占位骨 {@code righthand_pos} / {@code lefthand_pos} 由本类接管。</p>
 */
public class McsKnifeModel extends BedrockAnimatedModel {
    public static final String NODE_THIRD_PERSON = "thirdperson_hand";
    public static final String NODE_FIXED = "fixed";
    public static final String NODE_GROUND = "ground";
    public static final String NODE_IDLE_VIEW = "idle_view";
    public static final String NODE_RIGHT_HAND = "righthand_pos";
    public static final String NODE_LEFT_HAND = "lefthand_pos";

    private final List<BedrockPart> thirdPersonPath;
    private final List<BedrockPart> fixedPath;
    private final List<BedrockPart> groundPath;
    private final List<BedrockPart> idleViewPath;
    private final Matrix4f idleViewInverse;
    private final HandRenderer rightHandRenderer;
    private final HandRenderer leftHandRenderer;
    private final BedrockPart[] thirdPersonHiddenParts;
    private final boolean[] thirdPersonSavedVisible;
    private final BedrockPart[] thirdPersonRootResetParts;
    private final BedrockPart speedloaderPart;
    private final BedrockPart shellCasingPart;
    private final BedrockPart additionalMagPart;
    private boolean thirdPersonHiddenActive;
    private final Quaternionf blendScratch = new Quaternionf();

    private boolean renderHand;

    /** 全骨扁平表（前序，稳定顺序）：静态方块已预烘焙，只包含真实骨骼节点。 */
    private List<BedrockPart> allParts;

    private List<BedrockPart> allParts() {
        if (this.allParts == null) {
            List<BedrockPart> parts = new java.util.ArrayList<>();
            for (BedrockPart root : this.getShouldRender()) {
                collectParts(root, parts);
            }
            this.allParts = List.copyOf(parts);
        }
        return this.allParts;
    }

    private static void collectParts(BedrockPart part, List<BedrockPart> out) {
        out.add(part);
        for (BedrockPart child : part.children) {
            collectParts(child, out);
        }
    }

    public McsKnifeModel(BedrockModelPOJO pojo) {
        super(pojo, BedrockVersion.isNewVersion(pojo) ? BedrockVersion.NEW : BedrockVersion.LEGACY);
        this.thirdPersonPath = this.getPath(this.modelMap.get(NODE_THIRD_PERSON));
        this.fixedPath = this.getPath(this.modelMap.get(NODE_FIXED));
        this.groundPath = this.getPath(this.modelMap.get(NODE_GROUND));
        this.idleViewPath = this.getPath(this.modelMap.get(NODE_IDLE_VIEW));
        this.idleViewInverse = computeInversePathMatrix(this.idleViewPath);
        this.rightHandRenderer = new HandRenderer(this, HumanoidArm.RIGHT);
        this.leftHandRenderer = new HandRenderer(this, HumanoidArm.LEFT);
        this.setFunctionalRenderer(NODE_RIGHT_HAND, part -> this.rightHandRenderer);
        this.setFunctionalRenderer(NODE_LEFT_HAND, part -> this.leftHandRenderer);

        List<BedrockPart> hidden = new java.util.ArrayList<>(THIRD_PERSON_HIDDEN_NODES.size());
        for (String name : THIRD_PERSON_HIDDEN_NODES) {
            BedrockPart part = this.getNode(name);
            if (part != null) {
                hidden.add(part);
            }
        }
        this.thirdPersonHiddenParts = hidden.toArray(new BedrockPart[0]);
        this.thirdPersonSavedVisible = new boolean[this.thirdPersonHiddenParts.length];

        List<BedrockPart> rootReset = new java.util.ArrayList<>(THIRD_PERSON_ROOT_RESET_NODES.size());
        for (String name : THIRD_PERSON_ROOT_RESET_NODES) {
            BedrockPart part = this.getNode(name);
            if (part != null) {
                rootReset.add(part);
            }
        }
        this.thirdPersonRootResetParts = rootReset.toArray(new BedrockPart[0]);
        this.speedloaderPart = this.getNode("loader_and_round");
        this.shellCasingPart = this.getNode("shell_casing");
        this.additionalMagPart = this.getNode("additional_mag");
    }

    /** 构造期预计算的 {@code idle_view} 路径逆矩阵（常量，零每帧矩阵与四元数分配）。 */
    public Matrix4f idleViewInverse() {
        return this.idleViewInverse;
    }

    private static Matrix4f computeInversePathMatrix(List<BedrockPart> nodePath) {
        Matrix4f matrix = new Matrix4f();
        if (nodePath == null) {
            return matrix;
        }
        for (int i = nodePath.size() - 1; i >= 0; --i) {
            BedrockPart part = nodePath.get(i);
            if (part.xRot != 0.0f) {
                matrix.rotateX(part.xRot);
            }
            if (part.yRot != 0.0f) {
                matrix.rotateY(part.yRot);
            }
            if (part.zRot != 0.0f) {
                matrix.rotateZ(part.zRot);
            }
            if (part.getParent() != null) {
                matrix.translate(-part.x * 0.0625f, -part.y * 0.0625f, -part.z * 0.0625f);
            } else {
                matrix.translate(-part.x * 0.0625f, 1.5f - part.y * 0.0625f, -part.z * 0.0625f);
            }
        }
        return matrix;
    }

    public List<BedrockPart> pathFor(ItemDisplayContext context) {
        if (context == ItemDisplayContext.FIXED) {
            return this.fixedPath;
        }
        if (context == ItemDisplayContext.GROUND) {
            return this.groundPath;
        }
        if (context.firstPerson()) {
            return this.idleViewPath;
        }
        return this.thirdPersonPath;
    }

    public void setRenderHand(boolean renderHand) {
        this.renderHand = renderHand;
    }

    public boolean isRenderHand() {
        return this.renderHand;
    }

    /**
     * 第三人称要藏掉的骨：特效面片 + 模型自带的第一人称手臂 + 镜头骨。
     *
     * <p>作者是用动画把它们压成 0 的（{@code static_idle} 里 {@code hdg_illuminated.scale = 0}），
     * 而我们在第三人称一帧动画都不播（否则刀会横过来，见 2026-11-09 的定位修正），
     * 于是这些骨停在绑定尺寸 → 画面上就是"浮空的长条 / 一大片面片"。
     * 名字取自 {@code heavy_sabre} 的实测。</p>
     *
     * <p><b>注意 {@code sw} 不是特效</b>：它是剑身本体（79 个方块、30×21 格），藏了会只剩刀柄，
     * 看起来就像"一个刀鞘"（2026-11-10 踩过）。真正该藏的只有下面这些。</p>
     */
    public static final List<String> THIRD_PERSON_HIDDEN_NODES = List.of(
            "hdg_illuminated", "sw_lite_illuminated", "sparks", "right", "left", "camera",
            "loader_and_round", "shell_casing", "additional_mag");

    /** 第三人称播机械动画时必须锁回原点的根骨/手臂/镜头骨，防止枪身飘离手掌。 */
    private static final List<String> THIRD_PERSON_ROOT_RESET_NODES = List.of(
            "root", "righthand_and_gun", "gun_and_righthand", "gun_and_right", "gun_main", "bone4",
            "CR", "Deagle", "righthand", "lefthand",
            "righthand_pos", "lefthand_pos", "camera", "constraint");

    public void resetRootAndHandTransforms() {
        for (BedrockPart part : this.thirdPersonRootResetParts) {
            part.offsetX = 0.0f;
            part.offsetY = 0.0f;
            part.offsetZ = 0.0f;
            part.additionalQuaternion.identity();
            part.xScale = 1.0f;
            part.yScale = 1.0f;
            part.zScale = 1.0f;
        }
    }

    public void hideBonesForThirdPerson() {
        hideBonesForThirdPerson(false, false);
    }

    public void hideBonesForThirdPerson(boolean keepReloadExtras) {
        hideBonesForThirdPerson(false, keepReloadExtras);
    }

    public void hideBonesForThirdPerson(boolean keepRecoilExtras, boolean keepReloadExtras) {
        if (this.thirdPersonHiddenActive || this.thirdPersonHiddenParts.length == 0) {
            return;
        }
        this.thirdPersonHiddenActive = true;
        for (int i = 0; i < this.thirdPersonHiddenParts.length; i++) {
            BedrockPart part = this.thirdPersonHiddenParts[i];
            this.thirdPersonSavedVisible[i] = part.visible;
            if (keepRecoilExtras && (part == this.shellCasingPart || part == this.additionalMagPart)) {
                continue;
            }
            if (keepReloadExtras && (part == this.speedloaderPart || part == this.additionalMagPart)) {
                continue;
            }
            part.visible = false;
        }
    }

    public void restoreThirdPersonBones() {
        if (!this.thirdPersonHiddenActive) {
            return;
        }
        this.thirdPersonHiddenActive = false;
        for (int i = 0; i < this.thirdPersonHiddenParts.length; i++) {
            this.thirdPersonHiddenParts[i].visible = this.thirdPersonSavedVisible[i];
        }
    }

    /**
     * 把某个 clip 采样到指定时间点（秒）。渲染前调用，模型姿态每帧重算，不做持久状态。
     */
    public void applyClip(ObjectAnimation clip, float seconds) {
        this.cleanAnimationTransform();
        if (clip == null) {
            return;
        }
        clip.update(false, clipTime(clip, seconds) * 1.0E9f);
    }

    /**
     * 按作者的<b>三条轨道行</b>合成一次姿态（对应 {@code mcs2k/scripts/*.lua} 里的状态机）：
     *
     * <ol>
     *   <li><b>基础层</b> {@code static_idle}（绝对）：握刀手位、刀在手里的相对位置——这是"待机姿势"的主体；</li>
     *   <li><b>移动层</b> {@code idle / walk_* / run}（叠加 {@code blend=true}）：身体走动带来的微幅摆动；</li>
     *   <li><b>主轨层</b> {@code draw / melee_1..3 / inspect}（绝对，后写覆盖）：一次性动作。</li>
     * </ol>
     *
     * <p>作者状态机里 {@code static_idle} 在 {@code BASE_TRACK} 常驻循环、{@code idle} 在混合轨道叠加，
     * 一次性动作跑在 {@code MAIN_TRACK}。之前只播 {@code idle}，等于<b>丢了基础姿势</b>，
     * 于是刀停在 geo 的静止姿态上——这就是"待机状态不对"的原因。</p>
     */
    public void applyLayers(ObjectAnimation base, float baseSeconds, ObjectAnimation move, float moveSeconds,
            ObjectAnimation main, float mainSeconds) {
        this.cleanAnimationTransform();
        if (base != null) {
            base.update(false, clipTime(base, baseSeconds) * 1.0E9f);
        }
        if (move != null) {
            move.update(true, clipTime(move, moveSeconds) * 1.0E9f);
        }
        if (main != null) {
            main.update(false, clipTime(main, mainSeconds) * 1.0E9f);
        }
    }

    /** 循环 clip 取模、一次性 clip 钳在末帧（与作者状态机 {@code PLAY_ONCE_STOP} 的观感一致）。 */
    public static float clipTime(ObjectAnimation clip, float seconds) {
        float end = clip.getMaxEndTimeS();
        if (end <= 0.0f) {
            return seconds;
        }
        if (clip.playType == ObjectAnimation.PlayType.LOOP) {
            return seconds % end;
        }
        return Math.min(seconds, end);
    }

    /**
     * 快照当前所有骨骼姿态（每个骨 10 个 float：offset xyz、四元数 xyzw、缩放 xyz）。
     * 跨 clip 过渡时用来插值，等价于 TaCZ 的 0.1s transition。
     */
    public float[] capturePose() {
        List<BedrockPart> parts = this.allParts();
        float[] pose = new float[parts.size() * 10];
        for (int i = 0; i < parts.size(); i++) {
            BedrockPart part = parts.get(i);
            int o = i * 10;
            pose[o] = part.offsetX;
            pose[o + 1] = part.offsetY;
            pose[o + 2] = part.offsetZ;
            pose[o + 3] = part.additionalQuaternion.x;
            pose[o + 4] = part.additionalQuaternion.y;
            pose[o + 5] = part.additionalQuaternion.z;
            pose[o + 6] = part.additionalQuaternion.w;
            pose[o + 7] = part.xScale;
            pose[o + 8] = part.yScale;
            pose[o + 9] = part.zScale;
        }
        return pose;
    }

    /**
     * 把当前姿态朝 {@code from} 回插 {@code alpha}：0 = 完全是 from，1 = 保持当前姿态。
     * 必须在 {@link #applyClip} 之后调用。
     */
    public void blendFrom(float[] from, float alpha) {
        if (from == null) {
            return;
        }
        List<BedrockPart> parts = this.allParts();
        if (from.length < parts.size() * 10) {
            return;
        }
        float t = net.minecraft.util.Mth.clamp(alpha, 0.0f, 1.0f);
        if (t >= 1.0f) {
            return;
        }
        Quaternionf blended = this.blendScratch;
        for (int i = 0; i < parts.size(); i++) {
            BedrockPart part = parts.get(i);
            int o = i * 10;
            part.offsetX = from[o] + (part.offsetX - from[o]) * t;
            part.offsetY = from[o + 1] + (part.offsetY - from[o + 1]) * t;
            part.offsetZ = from[o + 2] + (part.offsetZ - from[o + 2]) * t;
            blended.set(from[o + 3], from[o + 4], from[o + 5], from[o + 6]);
            blended.slerp(part.additionalQuaternion, t);
            part.additionalQuaternion.set(blended);
            part.xScale = from[o + 7] + (part.xScale - from[o + 7]) * t;
            part.yScale = from[o + 8] + (part.yScale - from[o + 8]) * t;
            part.zScale = from[o + 9] + (part.zScale - from[o + 9]) * t;
        }
    }

    /** 第一人称时按手部占位骨的位置画玩家自己的手臂（零每帧对象分配，且不再触发全局无参 endBatch）。 */
    private static final class HandRenderer implements IFunctionalRenderer {
        private static final Quaternionf ZP_180 = Axis.ZP.rotationDegrees(180.0f);
        private final McsKnifeModel model;
        private final HumanoidArm arm;
        private final Matrix3f savedNormal = new Matrix3f();
        private final Matrix4f savedPose = new Matrix4f();
        private final PoseStack armPose = new PoseStack();
        private final IFunctionalRenderer deferred;

        private HandRenderer(McsKnifeModel model, HumanoidArm arm) {
            this.model = model;
            this.arm = arm;
            this.deferred = this::renderDeferred;
        }

        @Override
        public void render(PoseStack poseStack, VertexConsumer consumer, ItemDisplayContext context, int light, int overlay) {
            if (!context.firstPerson() || !this.model.renderHand) {
                return;
            }
            poseStack.mulPose(ZP_180);
            this.savedNormal.set(poseStack.last().normal());
            this.savedPose.set(poseStack.last().pose());
            this.model.delegateRender(this.deferred);
        }

        private void renderDeferred(PoseStack ignored, VertexConsumer ignoredBuffer, ItemDisplayContext ignoredContext,
                                    int armLight, int ignoredOverlay) {
            Minecraft minecraft = Minecraft.getInstance();
            if (minecraft.player == null) {
                return;
            }
            this.armPose.setIdentity();
            this.armPose.last().normal().set(this.savedNormal);
            this.armPose.last().pose().set(this.savedPose);
            if (minecraft.getEntityRenderDispatcher().getRenderer(minecraft.player) instanceof PlayerRenderer renderer) {
                net.minecraft.client.renderer.MultiBufferSource targetBuffers = this.model.activeBufferSource();
                if (targetBuffers == null) {
                    targetBuffers = minecraft.renderBuffers().bufferSource();
                }
                FirstPersonArmsBridge.suspend();
                try {
                    if (this.arm == HumanoidArm.RIGHT) {
                        renderer.renderRightHand(this.armPose, targetBuffers, armLight, minecraft.player);
                    } else {
                        renderer.renderLeftHand(this.armPose, targetBuffers, armLight, minecraft.player);
                    }
                } finally {
                    FirstPersonArmsBridge.resume();
                }
            }
        }
    }

    private static final class FirstPersonArmsBridge {
        static void suspend() {
            com.pifu.client.tacz.FirstPersonArms.suspend();
        }

        static void resume() {
            com.pifu.client.tacz.FirstPersonArms.resume();
        }
    }
}
