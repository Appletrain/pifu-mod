package com.pifu.client.entity;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.common.entity.SakuraBloomEntity;
import com.pifu.knife.api.client.animation.Animations;
import com.pifu.knife.api.client.animation.ObjectAnimation;
import com.pifu.knife.api.client.animation.ObjectAnimationRunner;
import com.pifu.knife.client.model.BedrockAnimatedModel;
import com.pifu.knife.client.resource.pojo.animation.bedrock.AnimationKeyframes;
import com.pifu.knife.client.resource.pojo.animation.bedrock.BedrockAnimationFile;
import com.pifu.knife.client.resource.pojo.model.BedrockModelPOJO;
import com.pifu.knife.client.resource.pojo.model.BedrockVersion;
import com.pifu.knife.client.resource.pojo.model.CubesItem;
import com.pifu.knife.client.resource.serialize.AnimationKeyframesSerializer;
import java.io.Reader;
import java.util.Map;
import java.util.WeakHashMap;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.EntityRenderer;
import net.minecraft.client.renderer.entity.EntityRendererProvider;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemDisplayContext;

/**
 * 樱花手雷特效实体渲染器。
 *
 * <p>复用 pifu 现有的 Bedrock 管线（geo + animation 资源直接读 {@code assets/pifu/bedrock}），
 * 不另外写模型加载器；每帧按实体年龄把动画进度钉到 {@code tickCount * 50ms}，
 * 所以服务端 spawn 出来的 bloom 在客户端看到的进度和存活时间一致。</p>
 */
public final class SakuraBloomRenderer extends EntityRenderer<SakuraBloomEntity> {

    private static final ResourceLocation TEXTURE =
            ResourceLocation.parse("pifu:textures/entity/sakura_bloom.png");
    private static final ResourceLocation GEO =
            ResourceLocation.parse("pifu:bedrock/geo/sakura_bloom.json");
    private static final ResourceLocation ANIM =
            ResourceLocation.parse("pifu:bedrock/anim/sakura_bloom.animation.json");

    /** Defeat_Bloom 动画 1.86 秒；进度超过这个值就停在最后一帧。 */
    private static final long ANIMATION_LENGTH_NS = 1_860_000_000L;
    /** 模型 bounds 约 28.8 单位 ≈ 1.8 格，缩到 1.5 格对齐 Mike 黑洞手雷的 BASE_SIZE。 */
    private static final float DEFAULT_SCALE = 1.0F;
    /** 人工微调量（格）：实机看花底相对爆点的高低，按 0.5 步进加减。 */
    private static final float DEFAULT_EXTRA_LIFT = 1.5F;
    /** 运行时可调（{@code /pifusakura} 指令改这两个值，方便在游戏里对位置，不用重建重进）。 */
    private static volatile float scale = DEFAULT_SCALE;
    private static volatile float extraLift = DEFAULT_EXTRA_LIFT;

    /**
     * 必须和 {@code McsKnifeAssets} 用同一套适配器：作者导出的 geo 是逐面 UV
     * （{@code "uv": {"north": {...}}}），默认反射解析会在 {@code cubes[].uv} 抛
     * {@code Expected BEGIN_ARRAY but was BEGIN_OBJECT}，整份模型加载失败、屏幕上什么都没有。
     */
    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(CubesItem.class, new CubesItem.Deserializer())
            .registerTypeAdapter(AnimationKeyframes.class, new AnimationKeyframesSerializer())
            .create();
    private static volatile SakuraBloomRenderer activeInstance;
    private final Map<SakuraBloomEntity, ObjectAnimationRunner> runners = new WeakHashMap<>();

    private Rig rig;

    public SakuraBloomRenderer(EntityRendererProvider.Context context) {
        super(context);
        this.shadowRadius = 0.0F;
        this.shadowStrength = 0.0F;
        activeInstance = this;
    }

    /** 断线时释放特效动画状态与已缓存的 Bedrock 骨骼。 */
    public static void clearSessionCaches() {
        SakuraBloomRenderer instance = activeInstance;
        if (instance != null) {
            instance.runners.clear();
            instance.rig = null;
        }
    }

    @Override
    public ResourceLocation getTextureLocation(SakuraBloomEntity entity) {
        return TEXTURE;
    }

    @Override
    public void render(SakuraBloomEntity entity, float entityYaw, float partialTick,
                       PoseStack poseStack, MultiBufferSource bufferSource, int packedLight) {
        Rig model = this.rig();
        if (model == null || model.clip == null) {
            return;
        }
        long progressNs = Math.min(
                (long) ((entity.tickCount + partialTick) * 50_000_000L), ANIMATION_LENGTH_NS);
        ObjectAnimationRunner runner = runners.computeIfAbsent(entity, ignored -> {
            ObjectAnimationRunner created = new ObjectAnimationRunner(model.clip);
            created.run();
            return created;
        });
        runner.setProgressNs(progressNs);
        runner.update(false);

        poseStack.pushPose();
        // pifu 的 BedrockModel 按「床岩 Y 向下」解释 pivot/origin（见 BedrockModel.convertOrigin 的
        // pivot - origin - size），而作者的 bbmodel 是 Y 向上导出的，直接渲染会花朵朝下。
        // 以实体原点（= 爆点）为中心翻 Y：既摆正，又让花正好开在爆点上方。
        // 注意顺序：translate 必须放在 scale 之前。Y 缩放是负数，写在 scale 之后的 translate
        // 会被负缩放翻转方向，抬升变成下压（第一版就是这么白抬的）。
        float currentScale = scale;
        poseStack.translate(0.0F, model.topUnits * currentScale / 16.0F + extraLift, 0.0F);
        poseStack.scale(currentScale, -currentScale, currentScale);
        model.model.render(poseStack, bufferSource, ItemDisplayContext.GROUND,
                RenderType.entityTranslucent(TEXTURE), packedLight, OverlayTexture.NO_OVERLAY,
                1.0F, 1.0F, 1.0F, 1.0F);
        poseStack.popPose();
    }

    /** 首次渲染时惰性加载几何与动画；资源缺失只记录一次，不影响后续。 */
    private Rig rig() {
        if (this.rig != null) {
            return this.rig;
        }
        Minecraft minecraft = Minecraft.getInstance();
        try (Reader geoReader = minecraft.getResourceManager().openAsReader(GEO)) {
            BedrockModelPOJO pojo = GSON.fromJson(geoReader, BedrockModelPOJO.class);
            BedrockAnimatedModel model = new BedrockAnimatedModel(pojo, BedrockVersion.NEW);
            ObjectAnimation clip = null;
            try (Reader animReader = minecraft.getResourceManager().openAsReader(ANIM)) {
                BedrockAnimationFile file = GSON.fromJson(animReader, BedrockAnimationFile.class);
                for (ObjectAnimation candidate : Animations.createAnimationFromBedrock(file)) {
                    candidate.applyAnimationListeners(model);
                    if (clip == null) {
                        clip = candidate;
                    }
                }
            }
            if (clip == null) {
                com.pifu.Hats.LOGGER.warn("樱花手雷动画 {} 解析为空，本次只渲染静止几何", ANIM);
            }
            this.rig = new Rig(model, clip, topUnits(pojo));
        } catch (Exception exception) {
            com.pifu.Hats.LOGGER.warn("樱花手雷特效资源加载失败，跳过渲染", exception);
            this.rig = new Rig(null, null, 0.0F);
        }
        return this.rig;
    }

    /** 模型在 Y 方向占的高度（床岩单位），渲染时按当前缩放换算成格，用来把翻 Y 后的花从地下抬到爆点上方。 */
    private static float topUnits(BedrockModelPOJO pojo) {
        float top = 0.0F;
        try {
            var geometry = pojo.getGeometryModelNew();
            if (geometry != null && geometry.getBones() != null) {
                for (var bone : geometry.getBones()) {
                    if (bone.getCubes() == null) {
                        continue;
                    }
                    for (var cube : bone.getCubes()) {
                        top = Math.max(top, cube.getOrigin().get(1) + cube.getSize().get(1));
                    }
                }
            }
        } catch (RuntimeException ignored) {
            top = 0.0F;
        }
        return top;
    }

    public static float scale() {
        return scale;
    }

    public static void setScale(float value) {
        scale = value;
    }

    public static float extraLift() {
        return extraLift;
    }

    public static void setExtraLift(float value) {
        extraLift = value;
    }

    public static void resetTuning() {
        scale = DEFAULT_SCALE;
        extraLift = DEFAULT_EXTRA_LIFT;
    }

    private record Rig(BedrockAnimatedModel model, ObjectAnimation clip, float topUnits) {
    }
}
