package com.pifu.client;

import com.pifu.client.gui.PlacementScreen;
import com.pifu.placement.PlacementRenderer;
import com.pifu.placement.PlacementRules;
import com.pifu.placement.PlacementStore;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.keybinding.v1.KeyBindingHelper;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.client.KeyMapping;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import org.lwjgl.glfw.GLFW;

/**
 * 「自定义摆放」的客户端入口：一个快捷键 + 资源重载时清缓存。
 *
 * <p>快捷键默认 {@code F7}（在「控制 → 按键绑定 → pifu」里可改）。主 mod 的衣柜界面里
 * 也会加一个同样的按钮（那条走 mixin，见 {@code mixin.mainmod.WardrobePlacementButtonMixin}），
 * 万一主 mod 改版把按钮挤没了，这个快捷键仍然可用。</p>
 */
public final class PlacementClient {

    public static KeyMapping openKey;

    private PlacementClient() {
    }

    public static void register() {
        PlacementStore.load();
        openKey = KeyBindingHelper.registerKeyBinding(new KeyMapping(
                "key.pifu.placement", GLFW.GLFW_KEY_F7, "key.categories.pifu"));

        ClientTickEvents.END_CLIENT_TICK.register(client -> {
            while (openKey.consumeClick()) {
                if (client.screen == null) {
                    client.setScreen(new PlacementScreen(null));
                }
            }
        });

        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public ResourceLocation getFabricId() {
                        return ResourceLocation.fromNamespaceAndPath("pifu", "placement_cache");
                    }

                    @Override
                    public void onResourceManagerReload(ResourceManager manager) {
                        PlacementRules.invalidate();
                        PlacementRenderer.invalidate();
                        com.pifu.placement.SkinDefaults.invalidate();
                        com.pifu.client.render.helper.HatAnchorHelper.invalidate();
                    }
                });
    }

    /** 供衣柜按钮复用。 */
    public static void open() {
        Minecraft minecraft = Minecraft.getInstance();
        minecraft.setScreen(new PlacementScreen(minecraft.screen));
    }
}
