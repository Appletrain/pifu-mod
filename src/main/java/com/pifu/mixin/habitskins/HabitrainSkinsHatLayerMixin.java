package com.pifu.mixin.habitskins;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.compat.BackAccessoryHeadGuard;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.world.item.ItemStack;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * <b>软 mixin</b>（{@code required: false}，未装目标模组时整类跳过）：
 * 取消 {@code habitrain_skins} 对<b>本模组帽子</b>的那一次头部绘制。
 *
 * <h2>为什么需要它</h2>
 * 该模组的 {@code client/hat/HatPlayerLayer.render(PoseStack, MultiBufferSource, int,
 * AbstractClientPlayer, float×6)} 会：
 * <pre>
 * String entry = HatAppearanceResolver.virtualEntry(player);
 * ItemStack stack = HatClientState.renderStack(entry);
 * if (stack.isEmpty()) return;
 * ... humanoid.head.translateAndRotate(poseStack); renderItemModel(player, stack, ...);
 * </pre>
 * 对本模组的帽子来说 {@code stack} 就是 {@code hats:<id>}，于是它把我们的模型也画一遍在头上。
 * 对普通头饰两份位置完全重合（看不出来），但：
 * <ul>
 *   <li>{@code "hats:anchor": "body"} 的背饰变成「头上一把、身体上一把」；</li>
 *   <li>逐帧动画帽子（本模组按实体 tick 换模型，对方画静态基础模型）会露出两份造型。</li>
 * </ul>
 *
 * <p>这里在方法入口直接取消：只对「当前显示的是<b>本模组帽子</b>」的实体生效
 * （见 {@link BackAccessoryHeadGuard#isDrawnByThisMod}），别人的帽子（包括该模组自己的
 * 弹簧帽/路障帽）一律放行——那些帽子本模组不画，必须留给它自己画。</p>
 *
 * <h2>安全性</h2>
 * <ul>
 *   <li>目标类名写死在 {@code targets} 里，模组不在时 mixin 直接跳过，不产生任何影响；</li>
 *   <li>{@code method = "render"} 只按名字匹配：该类里只有它自己这一个 {@code render}
 *       （重写 {@code RenderLayer#render} 的那个方法在发布 jar 里是 {@code method_4199}）；</li>
 *   <li>注入失败（对方改版）只会在日志里留一条 mixin 警告，游戏照常启动——
 *       最坏结果就是回到"两份副本"的旧表现，而不是崩客户端。</li>
 * </ul>
 */
@Mixin(targets = "com.mike.habitrainskins.client.hat.HatPlayerLayer")
public abstract class HabitrainSkinsHatLayerMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void pifu$hideBackAccessoryOnHead(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            AbstractClientPlayer player,
            float limbSwing,
            float limbSwingAmount,
            float partialTick,
            float ageInTicks,
            float netHeadYaw,
            float headPitch,
            CallbackInfo ci) {
        if (com.pifu.client.compat.MainModPreview.isPreviewing(player)) {
            return;
        }
        ItemStack hostStack = com.pifu.client.compat.HostHatClientStack.resolve(player);
        boolean isPifuHat = !hostStack.isEmpty() && "hats".equals(net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getKey(hostStack.getItem()).getNamespace());
        net.minecraft.world.entity.player.Player localViewer = net.minecraft.client.Minecraft.getInstance().player;
        boolean invisibleToViewer = localViewer != null && player.isInvisibleTo(localViewer);
        // 旁观或对当前观察者不可见时隐藏；本模组 hats: 帽子隐身即隐藏，
        // habitrain_skins 自己的帽子对队友/旁观可见时放行由对方绘制 15% 半透明效果。
        if (player.isSpectator() || invisibleToViewer || (isPifuHat && player.isInvisible())) {
            ci.cancel();
            return;
        }
        // 本能透视（Alt）期间不画皮肤帽子/背饰：省掉重模型的面数（开关 hideCosmeticsInInstinct）
        if (com.pifu.compat.OfficialInstinctBridge.shouldSkipCosmetics()) {
            ci.cancel();
            return;
        }
        // 官方「隐藏帽子 / 仅显示自己」（服主 2026-12-01）：皮肤包这条虚拟帽子层也停。
        if (com.pifu.compat.OfficialHatsConfig.hiddenFor(player)) {
            ci.cancel();
            return;
        }
        // 方案 A：头部有游戏实物道具 → 不画帽子，保证道具可见
        if (com.pifu.compat.HatFade.hideForHeadItem(player)) {
            ci.cancel();
            return;
        }
        // 2026-10-07 架构收敛（真机纠正）：只为背饰取消，头饰放行。
        boolean bodyAccessory = BackAccessoryHeadGuard.isBodyAccessoryEntity(player)
                || BackAccessoryHeadGuard.isBodyAccessory(hostStack);
        if (bodyAccessory) {
            ci.cancel();
            return;
        }
        // 「隐藏原装备」开关（服主 2026-11-15）：这条线画的是皮肤包/SRE 的虚拟帽子，
        // 开关打开时一并停掉，否则原装备帽子会从这条线漏出来。
        if (com.pifu.client.PlacementView.hidesEquipped(player)) {
            ci.cancel();
        }
    }

}
