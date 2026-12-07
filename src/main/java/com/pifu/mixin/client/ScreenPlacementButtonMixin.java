package com.pifu.mixin.client;

import java.util.List;
import net.minecraft.client.gui.components.AbstractWidget;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.components.events.GuiEventListener;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.network.chat.Component;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 在主 mod 的衣柜界面（{@code N} 键打开）里加一个「自定义摆放」按钮，位置紧贴它的「返回」按钮左侧。
 *
 * <p><b>为什么不直接 mixin 主 mod 的类</b>：那个类的 {@code init()} 在运行时是混淆名
 * （{@code method_25426}），主 mod 一升级就可能改名，按钮会静默消失。这里改成挂<b>原版</b>
 * {@code Screen#init} 的尾巴，再按类名判断"我现在是不是在衣柜界面里" —— 只依赖原版映射。</p>
 *
 * <p><b>为什么不写死坐标</b>：主 mod 的布局随时可能改，所以按钮位置是<b>跟着它的「返回」量出来的</b>
 * —— 按文案找，找不到就退化成"最靠右、最靠下的那个按钮"，再找不到才用左下角兜底。</p>
 *
 * <p>主 mod 没装 / 换了包名时，类名判断永远为假，按钮不出现，其余一切照旧。</p>
 */
@Mixin(Screen.class)
public abstract class ScreenPlacementButtonMixin {

    private static final String WARDROBE_CLASS = "com.habitrain.lottery.client.gui.SkinWardrobeScreen";
    private static final int BUTTON_W = 104;
    private static final int BUTTON_H = 20;
    private static final int GAP = 4;

    @Inject(method = "init", at = @At("TAIL"))
    private void pifu$addPlacementButton(CallbackInfo ci) {
        Screen screen = (Screen) (Object) this;
        if (!WARDROBE_CLASS.equals(screen.getClass().getName())) {
            return;
        }
        try {
            // 外观与主 mod 衣柜里的「返回」按钮完全一致（PifuStyleButton 逐字照抄它的 ActionButton 配色）
            com.pifu.client.gui.PifuStyleButton button = new com.pifu.client.gui.PifuStyleButton(
                    0, 0, BUTTON_W, BUTTON_H, Component.literal("自定义摆放"),
                    b -> com.pifu.client.PlacementClient.open());
            button.withTooltip(Component.literal("最多 " + com.pifu.placement.PlacementSnapshot.SLOT_COUNT
                    + " 个附加栏位：放帽子或背饰，并调整它们的位置（F7 也能打开）"));

            AbstractWidget anchor = findBackButton(screen);
            int x;
            int y;
            if (anchor != null) {
                x = anchor.getX() - GAP - BUTTON_W;
                y = anchor.getY() + (anchor.getHeight() - BUTTON_H) / 2;
                if (x < 2) { // 衣柜太窄时不要跑到屏幕外
                    x = 2;
                }
            } else {
                x = 10;
                y = screen.height - 30;
            }
            button.setX(x);
            button.setY(y);
            ((ScreenAccessor) screen).pifu$addRenderableWidget(button);
        } catch (RuntimeException ex) {
            com.pifu.Hats.LOGGER.warn("[pifu] 衣柜里加「自定义摆放」按钮失败：{}", ex.toString());
        }
    }

    /** 先按文案找「返回」，找不到就取最靠右下角的按钮。 */
    private static AbstractWidget findBackButton(Screen screen) {
        java.util.List<? extends GuiEventListener> children = screen.children();
        AbstractWidget byLabel = null;
        AbstractWidget bottomRight = null;
        for (GuiEventListener child : children) {
            if (!(child instanceof AbstractWidget widget) || !(widget instanceof Button)) {
                continue;
            }
            String label = widget.getMessage().getString().trim();
            if (byLabel == null && ("返回".equals(label) || "Back".equalsIgnoreCase(label) || "关闭".equals(label))) {
                byLabel = widget;
            }
            if (bottomRight == null
                    || widget.getY() > bottomRight.getY()
                    || (widget.getY() == bottomRight.getY() && widget.getX() > bottomRight.getX())) {
                bottomRight = widget;
            }
        }
        // 只认贴着底边的那一排，避免把"最后一个卡片"当成锚点
        if (bottomRight != null && bottomRight.getY() < screen.height / 2) {
            bottomRight = null;
        }
        return byLabel != null ? byLabel : bottomRight;
    }
}
