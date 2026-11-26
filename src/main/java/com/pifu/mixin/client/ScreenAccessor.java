package com.pifu.mixin.client;

import net.minecraft.client.gui.components.Renderable;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.narration.NarratableEntry;
import net.minecraft.client.gui.screens.Screen;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.gen.Invoker;

/**
 * 拿到 {@code Screen#addRenderableWidget} 的句柄，供 {@link ScreenPlacementButtonMixin} 从外部加按钮。
 *
 * <p>签名照 1.21.1 原样（泛型擦除后就是 {@code Object}），只加不减，不影响任何原版行为。</p>
 */
@Mixin(Screen.class)
public interface ScreenAccessor {

    @Invoker("addRenderableWidget")
    <T extends GuiEventListener & Renderable & NarratableEntry> T pifu$addRenderableWidget(T widget);
}
