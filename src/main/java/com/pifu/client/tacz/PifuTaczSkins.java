package com.pifu.client.tacz;

import com.habitrain.lottery.api.skin.SkinItems;
import java.util.List;
import net.minecraft.world.item.ItemStack;

/**
 * tacz 分类（骨骼/动画模型）的皮肤清单。
 * 以后新加 tacz 版皮肤：把 id 加进 {@link #IDS}，数据放 assets/pifu/tacz/knife/&lt;id&gt;.json，
 * 模型仍走 starrailexpress:item/skins/knife/&lt;id&gt;。
 */
public final class PifuTaczSkins {
    public static final List<String> IDS = List.of(
        "pifu_mcs_e7m5v3d",
        "pifu_mcs_k3f7d2q",
        "pifu_mcs_l2q9j4",
        "pifu_mcs_o2d7h5l",
        "pifu_mcs_q4t8y1b",
        "pifu_mcs_q7s1t4",
        "pifu_mcs_r4t2b8j",
        "pifu_mcs_r6s2k9c",
        "pifu_mcs_u1b4n8f",
        "pifu_mcs_v5g8j1m",
        "pifu_mcs_w2h6n4r",
        "pifu_mcs_x8q0p5r",
        "pifu_mcs_y3c6x9p",
        "pifu_mcs_z9p3l7x"
    );

    private PifuTaczSkins() {
    }

    public static String id(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String entry = SkinItems.entryOf(stack);
        for (String id : IDS) {
            if (("knife/" + id).equals(entry)) {
                return id;
            }
        }
        return null;
    }
}
