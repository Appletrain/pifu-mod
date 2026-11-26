package com.pifu.client.gui;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.network.chat.Component;

/**
 * 照抄主 mod 衣柜里 {@code SkinWardrobeScreen.ActionButton} 的观感（2026-11-14 服主要求"按钮风格统一"）。
 *
 * <p>数值逐字取自反编译的 {@code ActionButton#method_48579}：</p>
 * <pre>
 * border = chosen || focused ? -1458826 : (hovered &amp;&amp; active ? -7678020 : -12494229)
 * fill(x, y, x+w, y+h, chosen ? -12891054 : -14534583)
 * fillGradient(x, y, w, h, border)
 * chosen 时在底边画一条 -1458826 的线
 * 文字画在 (x+3, y+(h-8)/2)，颜色 active ? -1510930 : -5982013
 * </pre>
 *
 * <p>只换皮，不换行为：点击、禁用、键盘导航全部还是原版 {@link Button} 那一套。</p>
 */
public class PifuStyleButton extends Button {

    private static final int FILL = -14534583;
    private static final int FILL_CHOSEN = -12891054;
    private static final int BORDER_IDLE = -12494229;
    private static final int BORDER_HOVER = -7678020;
    private static final int BORDER_ACTIVE = -1458826;
    private static final int TEXT_ACTIVE = -1510930;
    private static final int TEXT_DISABLED = -5982013;

    private final boolean chosen;

    public PifuStyleButton(int x, int y, int width, int height, Component label, OnPress onPress) {
        this(x, y, width, height, label, onPress, false);
    }

    public PifuStyleButton(int x, int y, int width, int height, Component label, OnPress onPress, boolean chosen) {
        super(x, y, width, height, label, onPress, DEFAULT_NARRATION);
        this.chosen = chosen;
    }

    public PifuStyleButton withTooltip(Component tooltip) {
        this.setTooltip(net.minecraft.client.gui.components.Tooltip.create(tooltip));
        return this;
    }

    @Override
    protected void renderWidget(GuiGraphics graphics, int mouseX, int mouseY, float partialTick) {
        int x = this.getX();
        int y = this.getY();
        int w = this.getWidth();
        int h = this.getHeight();
        int border = (this.chosen || this.isFocused())
                ? BORDER_ACTIVE
                : (this.isHovered() && this.active ? BORDER_HOVER : BORDER_IDLE);
        graphics.fill(x, y, x + w, y + h, this.chosen ? FILL_CHOSEN : FILL);
        graphics.fillGradient(x, y, x + w, y + h, border, border);
        if (this.chosen) {
            graphics.fill(x + 3, y + h - 2, x + w - 3, y + h - 1, BORDER_ACTIVE);
        }
        graphics.drawString(Minecraft.getInstance().font, this.getMessage(),
                x + 3, y + (h - 8) / 2, this.active ? TEXT_ACTIVE : TEXT_DISABLED, false);
    }
}
