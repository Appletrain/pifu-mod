package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.compat.BackAccessoryHeadGuard;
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
 * 兜底：<b>挂身体的背饰，任何渲染线都不许画在头上</b>。
 *
 * <h2>为什么需要它</h2>
 * 背饰（{@code "hats:anchor": "body"}）本该挂在躯干上、不随头转。我们自己的
 * {@code HatRenderLayer} 画躯干那一份；而"头部那一份"来源不止一处：
 * <ul>
 *   <li>原版 {@code CustomHeadLayer}（头部槽位里的物品）—— 已有 {@code CustomHeadLayerMixin} 拦；</li>
 *   <li>{@code habitrain_skins} 的虚拟帽子层 —— 已有 {@code HabitrainSkinsHatLayerMixin} 拦；</li>
 *   <li><b>别人模组</b>：例如 Talking Heads 会把头部槽位里的物品转向看人，
 *       于是那件残留的 {@code hats:<id>} 会跟着视角转（2026-10-06 服主反馈的症状）。</li>
 * </ul>
 * 前两条是我们能逐个取消的；第三条没法预测，所以在<b>物品渲染入口</b>统一拦：只要
 * 上下文是 {@link ItemDisplayContext#HEAD}、物品又是本模组的背饰，就直接不画。
 *
 * <p>我们自己画背饰时用的也是 {@code HEAD} 上下文（拿的是头部那套 display 变换），
 * 所以要用 {@link BackAccessoryHeadGuard#isRenderingOurselves()} 让开那一段，
 * 否则会把自己正确的躯干渲染一起取消掉。</p>
 */
@Mixin(ItemRenderer.class)
public abstract class BodyAccessoryHeadContextMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void pifu$noBodyAccessoryInHeadContext(
            ItemStack stack,
            ItemDisplayContext context,
            boolean leftHand,
            PoseStack poseStack,
            MultiBufferSource buffer,
            int combinedLight,
            int combinedOverlay,
            BakedModel model,
            CallbackInfo ci) {
        if (context != ItemDisplayContext.HEAD) {
            // 主模组的衣柜/仓库预览用 headStack/previewStack 画"正在预览的那一件"；
            // 万一它用的不是 HEAD 上下文（例如 FIXED），也要拦掉 —— 但【不拦 GUI】：
            // 衣柜列表里那些物品图标是 GUI 上下文，拦掉会让图标变空。
            if (context == ItemDisplayContext.GUI || !com.pifu.client.compat.MainModPreview.isOpen()) {
                return;
            }
        }
        // 性能：这是 ItemRenderer.render 的入口，一帧要过几十上百件物品；
        // 开关关掉、或这件物品根本不是我们的（不是 hats: 命名空间）时立刻返回，不做后续判定。
        if (!com.pifu.Config.hideBackAccessoriesOnHead) {
            return;
        }
        if (stack == null || stack.isEmpty()) {
            return;
        }
        if (!"hats".equals(net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getKey(stack.getItem()).getNamespace())) {
            return;
        }
        if (BackAccessoryHeadGuard.isRenderingOurselves()) {
            return;
        }
        if (BackAccessoryHeadGuard.isBodyAccessory(stack)) {
            ci.cancel();
        }
    }
}
