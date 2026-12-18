package com.pifu.client.compat;

import com.habitrain.lottery.api.skin.SkinItems;
import com.habitrain.lottery.api.skin.client.SkinPreviewContext;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

/** Only the player rendered inside the host's preview session is a preview. */
public final class MainModPreview {
    private MainModPreview() {}

    public static boolean isPreviewing(LivingEntity entity) {
        return entity != null && SkinPreviewContext.currentFor(entity) != null;
    }

    public static String previewEntry(LivingEntity entity) {
        var current = SkinPreviewContext.currentFor(entity);
        return current == null ? null : current.entry();
    }

    public static boolean isOpen() {
        Screen screen = Minecraft.getInstance().screen;
        return screen != null && switch (screen.getClass().getName()) {
            case "com.habitrain.lottery.client.gui.SkinWardrobeScreen",
                    "com.habitrain.lottery.client.gui.WarehouseScreen" -> true;
            default -> false;
        };
    }

    /** Match the host's real base item and skin component, including the default appearance. */
    public static ItemStack previewedStack(LivingEntity entity) {
        String entry = previewEntry(entity);
        if (entry == null) return ItemStack.EMPTY;
        int split = entry.indexOf('/');
        if (split <= 0 || split == entry.length() - 1) return ItemStack.EMPTY;
        String type = entry.substring(0, split);
        String id = entry.substring(split + 1);
        return "default".equals(id) ? SkinItems.defaultStack(type) : SkinItems.styled(type, id);
    }
}
