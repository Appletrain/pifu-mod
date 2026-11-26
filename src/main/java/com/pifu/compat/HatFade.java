package com.pifu.compat;

import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.item.ItemStack;

/**
 * 方案 A：头部戴着<b>游戏实物道具</b>（夜视仪 / 头盔 / 南瓜 / 方块……）时，
 * 直接<b>不渲染皮肤帽子</b>，保证游戏道具永远可见。
 *
 * <p>判断依据：头部槽位（{@code EquipmentSlot.HEAD}）有物品，且该物品
 * <b>不是皮肤帽子本身</b>（命名空间 {@code hats} 的都是皮肤帽）。
 * 不做任何模型尺寸检测 —— 简单、快速、可预期。</p>
 */
public final class HatFade {

    private HatFade() {
    }

    /** 是否应该隐藏皮肤帽子（方案 A）。 */
    public static boolean hideForHeadItem(AbstractClientPlayer player) {
        if (player == null) {
            return false;
        }
        ItemStack head = player.getItemBySlot(EquipmentSlot.HEAD);
        if (head.isEmpty()) {
            return false;                       // 没戴头部实物 → 正常显示
        }
        var key = BuiltInRegistries.ITEM.getKey(head.getItem());
        if (key != null && "hats".equals(key.getNamespace())) {
            return false;                       // 头部物品本身就是皮肤帽 → 正常显示
        }
        return true;                            // 有实物道具 → 隐藏皮肤帽子
    }
}
