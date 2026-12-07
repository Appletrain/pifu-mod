package com.pifu.compat;

import com.pifu.Config;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;

/**
 * 背饰（{@code "hats:anchor": "body"}）的头部拦截判定。
 *
 * <h2>2026-10-07 架构收敛后的职责（大幅收窄）</h2>
 * 收敛后世界渲染的归属是：
 * <ul>
 *   <li><b>头饰 / 武器</b>：主 mod 装备（{@code bridge/InventorySkinApplier} 写背包槽位 +
 *       {@code SkinStateCoordinator} 每服务端 tick 断言），由上游那条线画（皮肤包
 *       {@code HatPlayerLayer} / 原版 {@code CustomHeadLayer}，主 mod 只换模型）。
 *       <b>本模组一律放行、绝不取消</b> —— 早期版本在这里取消"自家会画的那一顶"，
 *       收敛后我们不再画头饰，再取消就变成"没人画"（服主实测：头饰装备后世界里不显示）；</li>
 *   <li><b>背饰（8 顶）</b>：主 mod 没有躯干锚点这个概念，所以由本模组
 *       {@code HatRenderLayer} 画在 {@code humanoid.body} 上。为避免"头上一份 + 身上一份"，
 *       这里把它们的头部渲染（原版头部层、皮肤包帽子层、物品渲染入口）全部取消。</li>
 * </ul>
 *
 * <p>判定只依据<b>模型 json 里的固有事实</b>（{@code hats:anchor}）与物品命名空间，
 * 不依赖任何"我们自己的渲染状态"（那套状态已随收敛删除）。异常一律退回 {@code false}
 * （= 不取消），最坏情况是背饰多出头上那一份，而不是让帽子消失或崩客户端。</p>
 */
public final class BackAccessoryHeadGuard {

    private static final String HAT_NAMESPACE = "hats";
    private static boolean failureLogged;

    private BackAccessoryHeadGuard() {
    }

    /**
     * 该实体<b>头部槽位</b>里的物品是不是"要隐去头部那一份"的本模组背饰。
     *
     * <p>用于原版 {@code CustomHeadLayer}：头饰放行（上游那条线要画），背饰取消
     * （由 {@code HatRenderLayer} 画在躯干上）。</p>
     */
    public static boolean isOwnHatInHeadSlot(LivingEntity entity) {
        if (!Config.hideBackAccessoriesOnHead || entity == null) {
            return false;
        }
        try {
            ItemStack stack = entity.getItemBySlot(EquipmentSlot.HEAD);
            if (!isOurHat(stack)) {
                return false;
            }
            // 2026-10-07 真机纠正：世界里画头饰的是上游那条线（含原版头部层），本模组的层只管背饰，
            // 所以这里【只】为背饰取消 —— 头饰放行，否则"头饰装备了但世界里看不见"。
            return isBodyAccessory(stack);
        } catch (Throwable t) {
            logOnce(t);
            return false;
        }
    }

    /** 是否是本模组命名空间的物品（别人的帽子一律不碰）。 */
    private static boolean isOurHat(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ResourceLocation id = BuiltInRegistries.ITEM.getKey(stack.getItem());
        return id != null && HAT_NAMESPACE.equals(id.getNamespace());
    }

    /**
     * 这件物品是不是<b>挂身体</b>的背饰（{@code "hats:anchor": "body"} 的 {@code hats:<id>}）。
     *
     * <p>用途：任何渲染线都不许把背饰画在头上（原版头部层、皮肤包帽子层、物品渲染入口）。
     * 判定只看模型 json 的锚点，与装备状态无关。</p>
     */
    public static boolean isBodyAccessory(ItemStack stack) {
        if (!Config.hideBackAccessoriesOnHead || stack == null || stack.isEmpty()) {
            return false;
        }
        try {
            return isOurHat(stack)
                    && com.pifu.client.render.helper.HatAnchorHelper.BODY
                            .equals(com.pifu.client.render.helper.HatAnchorHelper.anchorFor(stack));
        } catch (Throwable t) {
            logOnce(t);
            return false;
        }
    }

    /**
     * 这个实体<b>当前显示</b>的是不是本模组的背饰（供皮肤包那条帽子层用）。
     *
     * <p>读的就是上游那条线自己用的来源：{@code HostHatClientStack}（宿主客户端状态
     * {@code HatAppearanceResolver.virtualEntry + HatClientState.renderStack}），
     * 读不到再退回头部槽位。不依赖我们自己的任何状态。</p>
     */
    public static boolean isBodyAccessoryEntity(LivingEntity entity) {
        if (!Config.hideBackAccessoriesOnHead || entity == null) {
            return false;
        }
        try {
            if (Config.playerOnlyHats && !(entity instanceof Player)) {
                return false;
            }
            if (entity instanceof net.minecraft.client.player.AbstractClientPlayer client) {
                ItemStack fromHost = com.pifu.client.compat.HostHatClientStack.resolve(client);
                if (!fromHost.isEmpty()) {
                    return isBodyAccessory(fromHost);
                }
            }
            return isBodyAccessory(entity.getItemBySlot(EquipmentSlot.HEAD));
        } catch (Throwable t) {
            logOnce(t);
            return false;
        }
    }

    /**
     * 本模组正在自己画背饰（{@code HatRenderLayer} 画在躯干上时用的也是 {@code HEAD} 上下文）。
     *
     * <p>物品渲染入口的拦截必须让开这一段，否则会把自己那份正确的躯干渲染也取消掉。</p>
     */
    private static int renderDepth;

    public static void setRenderingOurselves(boolean value) {
        if (value) {
            renderDepth++;
        } else if (renderDepth > 0) {
            renderDepth--;
        }
    }

    public static boolean isRenderingOurselves() {
        return renderDepth > 0;
    }

    private static void logOnce(Throwable t) {
        if (!failureLogged) {
            failureLogged = true;
            com.pifu.Hats.LOGGER.warn("[pifu] 背饰头部拦截判定异常，本次按不取消处理", t);
        }
    }
}
