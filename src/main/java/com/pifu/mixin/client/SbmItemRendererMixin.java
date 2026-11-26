package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.client.sbm.SbmKnifeGeoRenderer;
import com.pifu.client.sbm.SbmKnifeModels;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.ItemRenderer;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 把 MCS2 刀的第三人称 / fixed / ground 绘制交给 SimpleBedrockModel 的 bedrock 模型。
 *
 * <p>只拦 {@code assets/pifu/bedrock} 链路上 {@link SbmKnifeModels#SBM_IDS} 里的那几把，
 * 其它刀皮肤（含原版、作者渲染器那批）照旧走原版烘焙模型 —— 所以这里必须逐个 id 判定，
 * 不能按"物品是刀"来拦。</p>
 *
 * <p>{@code ItemRenderer#render} 在 1.21.1 是 <b>8 参</b>，最后一个是 {@code BakedModel}。
 * 漏掉它 mixin 会在 "Initializing game" 阶段整类变换失败（报错却是
 * {@code Could not initialize class net.minecraft.class_1921}）。</p>
 */
@Mixin(ItemRenderer.class)
public abstract class SbmItemRendererMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void pifu$renderSbmKnife(ItemStack stack, ItemDisplayContext context, boolean leftHand,
                                     PoseStack poseStack, MultiBufferSource bufferSource,
                                     int light, int overlay, BakedModel baseModel, CallbackInfo ci) {
        if (!SbmKnifeModels.isSbmStack(stack)) {
            return;
        }
        try {
            if (SbmKnifeGeoRenderer.render(stack, context, poseStack, bufferSource, light, overlay)) {
                ci.cancel();
            }
        } catch (Throwable ignored) {
            // SBM 缺席/geo 损坏时绝不能把异常漏进渲染或烘焙链路（历史上就是这么把资源重载搞崩的）。
        }
    }
}
