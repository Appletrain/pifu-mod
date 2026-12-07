package com.pifu.client.tacz;

import com.pifu.knife.KnifeLog;
import com.pifu.knife.client.McsKnifeAssets;
import java.util.HashMap;
import java.util.Map;
import javax.imageio.ImageIO;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.rendering.v1.HudRenderCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

/**
 * 枪皮自带的准星（TaCZ 那边是 GUI 层的 2D 贴图，不是模型里的面）。
 *
 * <p>作者在 {@code camera} 骨里塞了一个零厚度方块用来对齐准星，那个方块模型里是不渲染的；
 * 真正的准星在 TaCZ 里是 {@code textures/crosshair/*.png} 画在屏幕中心。我们这里等价实现：
 * 清单写 {@code reticle} 的皮肤，主/副手持有时把那张图按原始像素叠在屏幕中心，
 * 同时把原版准星关掉（见 {@code mixin.client.CrosshairMixin}）。</p>
 */
@Environment(EnvType.CLIENT)
public final class GunReticleHud {

    private static final Map<ResourceLocation, int[]> SIZES = new HashMap<>();
    private static boolean crosshairSuppressed;

    private GunReticleHud() {
    }

    public static void register() {
        HudRenderCallback.EVENT.register((graphics, tickDelta) -> {
            ResourceLocation reticle = activeReticle();
            if (reticle == null) {
                return;
            }
            draw(graphics, reticle);
        });
    }

    /** 原版准星要不要让位（实时判定，消除切枪首帧延迟）。 */
    public static boolean suppressesVanillaCrosshair() {
        return activeReticle() != null;
    }

    private static ResourceLocation activeReticle() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.player == null || minecraft.options.hideGui
                || minecraft.player.isSpectator() || minecraft.screen != null) {
            return null;
        }
        // 第三人称/旁观者视角不画准星（服主 2026-11-14 反馈：F5 之后准星还在屏幕上）。
        if (!minecraft.options.getCameraType().isFirstPerson()) {
            return null;
        }
        ResourceLocation main = reticleOf(minecraft.player.getMainHandItem());
        if (main != null) {
            return main;
        }
        return reticleOf(minecraft.player.getOffhandItem());
    }

    private static ResourceLocation reticleOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        McsKnifeAssets.Entry entry = McsKnifeAssets.entryOf(stack);
        return entry == null ? null : entry.reticle();
    }

    private static void draw(GuiGraphics graphics, ResourceLocation reticle) {
        Minecraft minecraft = Minecraft.getInstance();
        int[] size = sizeOf(reticle);
        int width = size[0];
        int height = size[1];
        int screenWidth = minecraft.getWindow().getGuiScaledWidth();
        int screenHeight = minecraft.getWindow().getGuiScaledHeight();
        int x = (screenWidth - width) / 2;
        int y = (screenHeight - height) / 2;
        com.mojang.blaze3d.systems.RenderSystem.enableBlend();
        graphics.blit(reticle, x, y, 0.0f, 0.0f, width, height, width, height);
    }

    /** 贴图原始像素尺寸（作者就是按 1:1 做的，缩放会糊）。读一次缓存起来。 */
    private static int[] sizeOf(ResourceLocation reticle) {
        int[] cached = SIZES.get(reticle);
        if (cached != null) {
            return cached;
        }
        int[] size = {75, 36};
        try {
            var resource = Minecraft.getInstance().getResourceManager().getResource(reticle);
            if (resource.isPresent()) {
                try (var stream = resource.get().open()) {
                    var image = ImageIO.read(stream);
                    if (image != null) {
                        size[0] = image.getWidth();
                        size[1] = image.getHeight();
                    }
                }
            }
        } catch (Throwable throwable) {
            KnifeLog.LOGGER.warn("pifu gun reticle size unreadable: {} ({})", reticle, throwable.toString());
        }
        SIZES.put(reticle, size);
        return size;
    }
}
