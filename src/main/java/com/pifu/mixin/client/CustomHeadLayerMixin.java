package com.pifu.mixin.client;

import com.mojang.blaze3d.vertex.PoseStack;
import com.pifu.compat.BackAccessoryHeadGuard;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.layers.CustomHeadLayer;
import net.minecraft.world.entity.LivingEntity;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 保险：头部槽位里的<b>本模组帽子</b>不要在头上画。
 *
 * <p>原版 {@code CustomHeadLayer} 负责画"戴在头部槽位的非盔甲物品"（头颅、方块等）。
 * 本模组的 {@code HatItem} 不是盔甲物品，玩家正常戴不上头部槽位，所以平时这条不生效；
 * 但只要有人（老版本把帽子塞进盔甲槽、别的模组、命令、生物戴帽玩法）把 {@code hats:} 帽子放进
 * 头部槽位，它就会在头上再画一份——而本模组的 {@code HatRenderLayer} 本来就会虚拟渲染这顶帽子，
 * 于是头上出现两顶（老版本残留的那顶 + 衣柜里那顶）。</p>
 *
 * <p>判定见 {@link BackAccessoryHeadGuard#isOwnHatInHeadSlot}：只对本模组 {@code hats:}
 * 命名空间的物品取消，别人的帽子与头饰一律放行。</p>
 */
@Mixin(CustomHeadLayer.class)
public abstract class CustomHeadLayerMixin {

    @Inject(method = "render", at = @At("HEAD"), cancellable = true)
    private void pifu$hideBackAccessoryOnHead(
            PoseStack poseStack,
            MultiBufferSource buffer,
            int packedLight,
            LivingEntity entity,
            float limbSwing,
            float limbSwingAmount,
            float partialTick,
            float ageInTicks,
            float netHeadYaw,
            float headPitch,
            CallbackInfo ci) {
        net.minecraft.world.item.ItemStack headStack =
                entity.getItemBySlot(net.minecraft.world.entity.EquipmentSlot.HEAD);
        boolean isSkinHat = com.pifu.client.PlacementView.isEquippedSkinHat(headStack);
        // 非皮肤帽子（地图里的隐身装饰盔甲架、南瓜、原版头颅/方块等）本模组一律放行，绝不误伤。
        if (!isSkinHat) {
            return;
        }
        // 衣柜/仓库 3D 预览：头盔槽里放的是当前选中的预览皮肤（非世界内穿戴状态），
        // 只保留挂身体背饰的防双份头部拦截，不套用隐身/本能/隐藏帽子/隐藏原装备等世界过滤规则。
        if (com.pifu.client.compat.MainModPreview.isPreviewing(entity)) {
            if (BackAccessoryHeadGuard.isOwnHatInHeadSlot(entity)) {
                ci.cancel();
            }
            return;
        }
        // 隐身 / 旁观：旁观者一律隐藏；对当前观察者不可见时隐藏；本模组 hats: 命名空间帽子隐身即隐藏，
        // 其余扩展（如 habitrain_skins 支持对队友 15% 半透明渲染）在观察者可见时放行给对方自行处理。
        net.minecraft.world.entity.player.Player localViewer = net.minecraft.client.Minecraft.getInstance().player;
        boolean invisibleToViewer = localViewer != null && entity.isInvisibleTo(localViewer);
        boolean isPifuHat = "hats".equals(net.minecraft.core.registries.BuiltInRegistries.ITEM
                .getKey(headStack.getItem()).getNamespace());
        if (entity.isSpectator() || invisibleToViewer || (isPifuHat && entity.isInvisible())) {
            ci.cancel();
            return;
        }
        // 本能透视（Alt）期间不画皮肤帽子：省掉重模型的面数（开关 hideCosmeticsInInstinct）
        if (com.pifu.compat.OfficialInstinctBridge.shouldSkipCosmetics()) {
            ci.cancel();
            return;
        }
        // 官方「隐藏帽子 / 仅显示自己」（服主 2026-12-01）：原版头部层里的皮肤帽子也不画。
        if (com.pifu.compat.OfficialHatsConfig.hiddenFor(entity)) {
            ci.cancel();
            return;
        }
        if (BackAccessoryHeadGuard.isOwnHatInHeadSlot(entity)) {
            ci.cancel();
            return;
        }
        // 「隐藏原装备」开关（服主 2026-11-15）：打开后头部槽位里的皮肤帽子也不画。
        if (com.pifu.client.PlacementView.hidesEquipped(entity)) {
            ci.cancel();
        }
    }
}
