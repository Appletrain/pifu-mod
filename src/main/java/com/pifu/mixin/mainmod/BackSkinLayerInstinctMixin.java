package com.pifu.mixin.mainmod;

import com.mojang.blaze3d.vertex.PoseStack;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 本能透视（杀手 / 多数中立的 Alt）期间，<b>主 mod 那条背饰渲染线也要停</b>。
 *
 * <h2>为什么需要它（2026-10-29 服主反馈）</h2>
 * 背饰有<b>两条</b>渲染线：
 * <ol>
 *   <li><b>本模组</b> {@code HatRenderLayer}：画 {@code "hats:anchor": "body"} 的头部挂件 ——
 *       已经由 {@code OfficialInstinctBridge.shouldSkipCosmetics()} 拦住 ✓；</li>
 *   <li><b>主 mod</b> {@code com.habitrain.lottery.client.render.BackSkinLayer}：画官方
 *       {@code back/<id>} 背饰（{@code ItemDisplayContext.FIXED}，位置在 {@code display.fixed}）——
 *       <b>我们从来没有拦过</b> ✗。主 mod ≥1.1.51 之后我们的 16 顶背饰就走这条线，
 *       所以"本能透视时帽子没了、背饰还在"（服主实测）。</li>
 * </ol>
 *
 * <p>这里只在 HEAD 取消调用，正常情况（本能没开 / 配置关了开关）行为完全不变；
 * 主 mod 自己的 {@code isInvisible() || isSpectator()} 判定仍在它内部，不受影响。</p>
 */
@Mixin(targets = "com.habitrain.lottery.client.render.BackSkinLayer")
public abstract class BackSkinLayerInstinctMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void pifu$skipInInstinct(PoseStack pose, MultiBufferSource buffers, int light,
            AbstractClientPlayer player, float limbSwing, float limbSwingAmount, float partialTick,
            float ageInTicks, float netHeadYaw, float headPitch, CallbackInfo ci) {
        // 衣柜/仓库正在预览背部皮肤时必须始终放行，保证开启「隐藏帽子」或「隐藏原装备」时仍可正常预览背饰。
        if (com.pifu.client.compat.MainModPreview.isPreviewing(player)) {
            String previewEntry = com.pifu.client.compat.MainModPreview.previewEntry(player);
            if (previewEntry == null || previewEntry.startsWith("back/")) {
                return;
            }
        }
        if (com.pifu.compat.OfficialInstinctBridge.shouldSkipCosmetics()) {
            ci.cancel();
            return;
        }
        // 官方「隐藏帽子 / 仅显示自己」（服主 2026-12-01）：主 mod 的 back/<id> 这条线也停。
        if (com.pifu.compat.OfficialHatsConfig.hiddenFor(player)) {
            ci.cancel();
            return;
        }
        // 「隐藏原装备」开关（服主 2026-11-15）：这是官方 back/<id> 背饰那条渲染线，
        // 开关打开时必须停掉，否则原装备背饰会从主 mod 这里漏出来。
        if (com.pifu.client.PlacementView.hidesEquipped(player)) {
            ci.cancel();
        }
    }
}
