package com.pifu.placement;

import com.habitrain.lottery.api.skin.HabiSkinApi;
import com.habitrain.lottery.api.skin.SkinItems;
import com.habitrain.lottery.api.skin.client.CustomSkinRenderPipeline;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/** Resolve the same item and model as the wardrobe, including explicitly overridden model paths. */
public final class SkinStacks {
    private SkinStacks() {}
    public static String entryOf(ItemStack stack) {
        return stack == null || stack.isEmpty() ? null : SkinItems.entryOf(stack);
    }
    public static ItemStack preview(String entry) {
        return entry == null || entry.isEmpty() ? ItemStack.EMPTY : SkinItems.preview(entry);
    }
    public static ResourceLocation modelId(String entry) {
        return entry == null ? null : HabiSkinApi.fromEntry(entry).map(def -> def.model(false)).orElse(null);
    }
    public static BakedModel bakedModel(ResourceLocation id) {
        return id == null ? null : CustomSkinRenderPipeline.client().bakedModel(id);
    }
}
