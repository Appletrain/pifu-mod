package com.pifu.placement;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelResourceLocation;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.util.HashMap;
import java.util.Map;

/**
 * 把「自定义摆放」里最多 {@value PlacementSnapshot#SLOT_COUNT} 件帽子/背饰画到玩家身上。
 *
 * <p>调用点：{@link com.pifu.client.render.HatRenderLayer}（它对每个玩家每帧都跑一遍，
 * 并且已经在做隐身/旁观/本能透视的过滤）。这里只负责「锚点 + 偏移 + 渲染」。</p>
 *
 * <p>数据来源统一走 {@code com.pifu.client.PlacementView#snapshotFor}：自己用本机草稿，
 * 别人用服务端广播下来的那份 —— 所以 2026-11-15 之后别人也能看到你的摆件。</p>
 *
 * <p>锚点规则与现有渲染线一致：
 * <ul>
 *   <li>背饰 → 躯干（{@code humanoid.body}），沿用我们背饰那套 {@code XP180/YP180 + 缩放}；</li>
 *   <li>帽子 → 头部（{@code humanoid.head}），物品自己的 {@code display.head} 负责剩余部分。</li>
 * </ul>
 */
public final class PlacementRenderer {

    private static final int CACHE_LIMIT = 64;
    private static final Map<String, ItemStack> STACK_CACHE = new HashMap<>();
    private static final Map<String, Integer> FAILED = new HashMap<>();
    private static final Map<String, BakedModel> MODEL_CACHE = new HashMap<>();

    private PlacementRenderer() {
    }

    public static void render(PoseStack poseStack, MultiBufferSource buffer, int light, Player player, EntityModel<?> model) {
        // 与正常帽子/背饰同一套隐藏条件：隐身、旁观、本能、渡鸦、伪装、官方 hideAllHats（2026-11-30）
        if (com.pifu.client.PlacementVisibility.hidden(player)) {
            return;
        }
        // 自己 → 本机草稿；别人 → 服务端广播下来的那份（2026-11-15 全服同步）
        PlacementSnapshot snapshot = com.pifu.client.PlacementView.snapshotFor(player);
        if (snapshot == null || snapshot.isEmpty()) {
            return;
        }
        if (!(model instanceof HumanoidModel<?> humanoid)) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        boolean inPlacementPreview = player == mc.player
                && mc.screen instanceof com.pifu.client.gui.PlacementScreen;
        for (int i = 0; i < PlacementSnapshot.SLOT_COUNT; i++) {
            PlacementSlot slot = snapshot.slot(i);
            if (slot.isEmpty()) {
                continue;
            }
            ItemStack stack = stackFor(slot);
            if (stack.isEmpty()) {
                continue;
            }
            BakedModel skinModel = modelFor(slot, stack);
            if (skinModel == null) {
                continue;                               // 查不到模型就不画，绝不露出"纸"
            }
            ModelPart anchor = slot.isBack() ? humanoid.body : humanoid.head;
            poseStack.pushPose();
            try {
                anchor.translateAndRotate(poseStack);
                if (slot.isBack()) {
                    applyBackBasePose(poseStack);
                } else {
                    // 帽子的基底必须和真正的帽子层逐字一致，否则会「变大 + 上下不对」：
                    // habitrain_skins 的 HatPlayerLayer 是 head.translateAndRotate(pose)
                    // → CustomHeadLayer.translateToHead(pose, false) → renderStatic(HEAD)。
                    // 原版 translateToHead = translate(0,-0.25,0) + YP180 + scale(0.625,-0.625,-0.625)。
                    net.minecraft.client.renderer.entity.layers.CustomHeadLayer.translateToHead(poseStack, false);
                }
                applyDelta(poseStack, slot);
                // 背饰用 FIXED 上下文（主 mod BackSkinLayer 就是这么画的，位置写在 display.fixed 里）；
                // 帽子用 HEAD（原版帽子层 / habitrain_skins 都是 HEAD）。
                ItemDisplayContext displayContext = slot.isBack() ? ItemDisplayContext.FIXED : ItemDisplayContext.HEAD;
                // 显式把皮肤自己的模型传进去（与主 mod BackSkinLayer 一致）：纸只当载体，
                // 这样宿主换模型失败时也不会画出一张纸（2026-11-30）。
                // 世界渲染时通过 CustomSkinRenderPipeline.HOLDER 传入目标玩家，
                // 让「成长小鸡」等按拥有者动态切换模型的皮肤按目标玩家（或伪装目标）解析阶段；
                // 在自定义摆放编辑界面预览自己时保持无 HOLDER，避免开启 hideAllHats 时被隐藏策略回退到阶段 1。
                Runnable draw = () -> mc.getItemRenderer().render(
                        stack, displayContext, false, poseStack, buffer, light,
                        OverlayTexture.NO_OVERLAY, skinModel);
                if (inPlacementPreview) {
                    draw.run();
                } else {
                    com.habitrain.lottery.api.skin.client.CustomSkinRenderPipeline.HOLDER.invoker()
                            .around(player, stack, draw);
                }
            } finally {
                poseStack.popPose();
            }
        }
    }

    /**
     * 只应用「界面上的数值 − 这身皮肤自己的默认值」。
     *
     * <p>默认值来自模型 {@code display}（{@link SkinDefaults}），而物品是用
     * {@link ItemDisplayContext#HEAD} 画的 —— 也就是说 display 那一套渲染时已经生效了。
     * 若再把界面上的绝对值叠一遍就会双倍位移，所以这里取差值：数值等于默认值时增量为 0，
     * 画面上就是「原本长什么样就什么样」。</p>
     */
    private static void applyDelta(PoseStack poseStack, PlacementSlot slot) {
        // peek：渲染热路径不复制数组（每帧每个摆件一次）；这里只读，不改。
        float[] base = SkinDefaults.peek(slot.kind(), slot.skinId());
        poseStack.translate(slot.offsetX() - base[0], slot.offsetY() - base[1], slot.offsetZ() - base[2]);
        poseStack.mulPose(Axis.ZP.rotationDegrees(slot.rotationZ() - base[5]));
        poseStack.mulPose(Axis.YP.rotationDegrees(slot.rotationY() - base[4]));
        poseStack.mulPose(Axis.XP.rotationDegrees(slot.rotationX() - base[3]));
        float baseScale = PlacementLimits.saneCap(base[6]);
        // 渲染侧兜底夹紧（2026-11-20）：不管界面/存档/网络送来多大的值，
        // 画的时候都不超过这件皮肤自己的默认缩放（服务端开了 placementUncapped 才放到 8 倍）。
        float effective = PlacementLimits.clampScale(slot.scale(), baseScale,
                com.pifu.client.PlacementNetClient.uncapped());
        float ratio = effective / baseScale;
        if (Math.abs(ratio - 1.0F) > 1.0E-4F) {
            poseStack.scale(ratio, ratio, ratio);
        }
    }

    /**
     * 背饰基底：与主 mod {@code BackSkinLayer} 逐字一致 ——
     * {@code body.translateAndRotate} → {@code translate(0, 0.375, 0.1875)} → {@code scale(1,-1,-1)}
     * → {@code renderStatic(FIXED)}。
     *
     * <p>（2026-11-14 服主反馈"背饰位置还是不匹配"：之前我用的是我们自己 {@code HatRenderLayer}
     * 那套 HEAD 基底 {@code XP180/YP180 + 0.62 + y0.42}，而摆放层选到的多半是主 mod 的官方
     * {@code back/<id>} 皮肤，它们的位置数据写在 {@code display.fixed} 里，两套基底对不上。）</p>
     */
    private static void applyBackBasePose(PoseStack poseStack) {
        poseStack.translate(0.0F, 0.375F, 0.1875F);
        poseStack.scale(1.0F, -1.0F, -1.0F);
    }

    private static ItemStack stackFor(PlacementSlot slot) {
        String key = slot.entry();
        ItemStack cached = STACK_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        Integer fails = FAILED.get(key);
        if (fails != null && fails >= 3) {
            return ItemStack.EMPTY;
        }
        ItemStack stack = SkinStacks.preview(key);
        if (stack == null) {
            stack = ItemStack.EMPTY;
        }
        if (stack.isEmpty()) {
            FAILED.merge(key, 1, Integer::sum);
            return ItemStack.EMPTY;
        }
        if (STACK_CACHE.size() > CACHE_LIMIT) {
            STACK_CACHE.clear();
        }
        STACK_CACHE.put(key, stack);
        return stack;
    }

    /** 资源重载 / 切换皮肤后清缓存。 */
    public static void invalidate() {
        STACK_CACHE.clear();
        FAILED.clear();
        MODEL_CACHE.clear();
    }

    /**
     * 这件皮肤自己的模型（{@code SkinDefinition#model(false)} → {@code ModelManager} 查表）。
     *
     * <p>2026-11-30 服主反馈「jeb / 渡鸦时摆件变成一张纸」：摆件以前拿的是主 mod 的预览纸栈、
     * 并不传模型，全靠宿主在 {@code ItemRenderer} 里换成皮肤模型；一旦那次替换失败
     * （查表拿到 missing、或模型被别的模组包了一层），屏幕上留下的就是纸。
     * 这里显式取模型并传给它，查不到就跳过 —— 与主 mod {@code BackSkinLayer} 一致。</p>
     *
     * <p>查表会经过我们的 {@code ModelManagerMeshMixin}，所以自建几何（以及头饰的
     * {@code hats:<name>} 别名）都能命中。</p>
     */
    private static BakedModel modelFor(PlacementSlot slot, ItemStack stack) {
        String key = slot.entry();
        BakedModel cached = MODEL_CACHE.get(key);
        if (cached != null) {
            return cached;
        }
        // 优先走主 mod 皮肤模型解析（兼容按需流式代理 LazySkinBakedModel 与自定义网格代理）
        BakedModel model = null;
        try {
            model = com.habitrain.lottery.api.skin.client.CustomSkinRenderPipeline.client().model(stack, false, null);
        } catch (RuntimeException ignored) {
            model = null;
        }
        var modelManager = Minecraft.getInstance().getModelManager();
        BakedModel missing = modelManager.getMissingModel();
        if (model == null || model == missing) {
            ResourceLocation id = SkinStacks.modelId(key);
            if (id == null) {
                return null;
            }
            // 兼容回退：宿主 SkinClient.bakedModel(id)（既有物品 hats:<name>#inventory，也覆盖独立模型）
            model = SkinStacks.bakedModel(id);
            if (model == null || model == missing) {
                model = modelManager.getModel(id);
            }
            if (model == null || model == missing) {
                String path = id.getPath();
                if (path.startsWith("item/")) {
                    ResourceLocation itemId = ResourceLocation.fromNamespaceAndPath(
                            id.getNamespace(), path.substring("item/".length()));
                    model = modelManager.getModel(new ModelResourceLocation(itemId, "inventory"));
                }
            }
        }
        if (model == null || model == missing) {
            return null;                                  // missing 不画，绝不露出纸模型
        }
        if (MODEL_CACHE.size() > CACHE_LIMIT) {
            MODEL_CACHE.clear();
        }
        MODEL_CACHE.put(key, model);
        return model;
    }
}
