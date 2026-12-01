package com.pifu.client;

import com.pifu.placement.PlacementSnapshot;
import com.pifu.placement.PlacementStore;
import com.pifu.placement.SkinStacks;
import net.minecraft.client.Minecraft;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemStack;
import java.util.UUID;

/**
 * 「这个玩家现在该显示哪一份自定义摆放」的唯一入口（2026-11-15）。
 *
 * <ul>
 *   <li>自己 → 本机 {@link PlacementStore}（编辑中的实时状态）；</li>
 *   <li>别人 → 服务端广播下来的 {@link PlacementNetClient#remote}。</li>
 * </ul>
 *
 * <p>渲染（{@code PlacementRenderer}）与「隐藏原装备」的拦截（三个 mixin + {@code HatRenderLayer}）
 * 都只问这个类，保证「你看到的自己」和「别人看到的你」用的是同一套判定。</p>
 */
public final class PlacementView {

    private PlacementView() {
    }

    public static PlacementSnapshot snapshotFor(Player player) {
        if (player == null) {
            return null;
        }
        // 2026-12-01 服主定「和主 mod 一致」：显示谁的数据由宿主的 DisguiseIdentityBridge 决定
        //（jeb 洗牌 / 伪装 / 疯魔 / 大厅 / 固定皮肤遮蔽都在那一个入口里算完）。
        UUID owner = player.getUUID();
        com.pifu.compat.HostIdentityBridge.Identity identity =
                com.pifu.compat.HostIdentityBridge.of(player);
        if (identity != null) {
            owner = identity.owner(player.getUUID());
            if (owner == null) {
                return null;   // 宿主说这个身份不该显示任何外观
            }
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player != null && minecraft.player.getUUID().equals(owner)) {
            return PlacementStore.snapshot();
        }
        return PlacementNetClient.remote(owner);
    }

    /** 这个玩家打开了「隐藏原装备」吗。非玩家实体恒 false。 */
    public static boolean hidesEquipped(LivingEntity entity) {
        if (!(entity instanceof Player player)) {
            return false;
        }
        PlacementSnapshot snapshot = snapshotFor(player);
        return snapshot != null && snapshot.hideEquipped();
    }

    /**
     * 头部槽位里那件东西是不是「皮肤帽子」（原版靠 {@code CustomHeadLayer} 画的那种）。
     *
     * <p>只认本模组 {@code hats:} 命名空间与主 mod 的 {@code hat/}、{@code back/} 皮肤条目 ——
     * 南瓜、头颅、普通盔甲不算，避免「打开开关连南瓜头都没了」。</p>
     */
    public static boolean isEquippedSkinHat(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return false;
        }
        ResourceLocation key = BuiltInRegistries.ITEM.getKey(stack.getItem());
        if (key != null && "hats".equals(key.getNamespace())) {
            return true;
        }
        String entry = SkinStacks.entryOf(stack);
        return entry != null && (entry.startsWith("hat/") || entry.startsWith("back/"));
    }
}
