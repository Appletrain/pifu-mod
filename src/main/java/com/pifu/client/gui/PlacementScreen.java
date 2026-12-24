package com.pifu.client.gui;

import com.habitrain.lottery.api.skin.client.asset.AssetScopeKind;
import com.habitrain.lottery.api.skin.client.asset.ScopeToken;
import com.habitrain.lottery.api.skin.client.asset.SkinAssetApi;
import com.pifu.placement.PlacementRules;
import com.pifu.placement.PlacementSlot;
import com.pifu.placement.PlacementStore;
import com.pifu.placement.SkinCatalog;
import com.pifu.placement.SkinStacks;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.EditBox;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 「自定义摆放」界面：最多 {@value com.pifu.placement.PlacementSnapshot#SLOT_COUNT} 个附加栏位，
 * 每格放一件帽子或背饰并单独调整位置（2026-11-15 服主定稿：3 个改成 2 个）。
 *
 * <p>底部还有「隐藏原装备」开关：打开后正常装备的帽子/背饰不再显示，只显示栏位里的摆件。
 * 保存会同时把状态上传给服务器（服务器装了同版 pifu 时），于是别的玩家也能看到。</p>
 *
 * <p>视觉风格照主 mod 的衣柜（{@code com.habitrain.lottery.client.gui.SkinWardrobeScreen}）：
 * 不画原版那种「模糊 + 压暗」的背景（那正是之前预览人物发虚的原因），改成它用的那组
 * 深色渐变 + 左侧竖条 + 顶栏标题；颜色常量与它一致。</p>
 *
 * <p>缩放规则（2026-11-20 服主定稿）：<b>最大只能到这件皮肤自己的默认值</b>，可以往下缩；
 * 界面「＋」加过头会直接落到默认值（例如默认 1.55，1.5 再点一下就变 1.55）。上限会在数值列
 * 下方提示，渲染侧也做了同样的兜底夹紧（{@code PlacementRenderer#applyDelta}）。
 * 服务端 {@code config/pifu-server.json} 里 {@code placementUncapped=true} 可临时解除。</p>
 *
 * <p>布局：左列 = 2 个栏位 + 皮肤列表（带物品图标）；中间 = 3D 预览；右侧 = 7 行数值
 * （标签 / − / 输入框 / ＋，彼此留 4px 间距）；左下 = 保存 / 恢复默认 / 清空 / 隐藏原装备 / 关闭。</p>
 */
public class PlacementScreen extends Screen {

    // 与主 mod 衣柜一致的配色
    private static final int BG_TOP = -15721174;
    private static final int BG_BOTTOM = -16116963;
    private static final int PANEL = -14996163;
    private static final int PANEL_GRADIENT = -12494229;
    private static final int ACCENT = -1458826;
    private static final int ACCENT_TEXT = -1458826;
    private static final int TITLE_COLOR = -1510930;
    private static final int TEXT_COLOR = -5982013;
    private static final int TEXT_DIM = -7960954;
    private static final int TEXT_BAD = -35072;

    private static final String[] LABELS = {"X", "Y", "Z", "RX", "RY", "RZ", "缩放"};
    private static final float[] STEP = {0.1F, 0.1F, 0.1F, 5.0F, 5.0F, 5.0F, 0.1F};
    private static final int LIST_ROWS = 6;
    private static final int ROW_H = 18;

    private final Screen parent;
    private int selectedSlot;
    private int page;
    private List<String> entries = new ArrayList<>();
    private final EditBox[] boxes = new EditBox[7];
    private String status = "";
    private boolean statusIsError;
    /** 3D 预览当前朝向（弧度）。拖动累积，不再跟随鼠标。 */
    private float previewYaw;
    private float previewPitch;
    private boolean draggingPreview;
    private double dragLastX;
    private double dragLastY;

    private final int[] slotX = new int[3], slotY = new int[3], slotW = new int[3];
    private final int[] rowX = new int[LIST_ROWS], rowY = new int[LIST_ROWS], rowW = new int[LIST_ROWS];
    private ScopeToken uiIconScope;
    private ScopeToken ui3dScope;

    public PlacementScreen(Screen parent) {
        super(Component.literal("自定义摆放"));
        this.parent = parent;
        PlacementStore.load();
        this.clampStoredScales();
    }

    /**
     * 打开界面时把存档里超过「该皮肤默认大小」的缩放收拢回来（2026-11-20 服主定稿）。
     *
     * <p>上限 = 这件皮肤自己的默认值，所以换皮肤、或以前手动改过 {@code pifu-placement.json}
     * 的旧数据，只要超过默认值就在开界面这一刻被夹回默认值 —— 与「按 + 加到头」结果一致。</p>
     */
    private void clampStoredScales() {
        int fixed = 0;
        for (int i = 0; i < PlacementStore.SLOT_COUNT; i++) {
            PlacementSlot slot = PlacementStore.get(i);
            if (slot.isEmpty()) {
                continue;
            }
            float clamped = com.pifu.client.PlacementCaps.clamp(slot.scale(), slot);
            if (Math.abs(clamped - slot.scale()) > 1.0E-5F) {
                PlacementStore.set(i, slot.withField(6, clamped));
                fixed++;
            }
        }
        if (fixed > 0) {
            PlacementStore.save();
            this.setStatus("有 " + fixed + " 个栏位的缩放超过该皮肤默认大小，已收拢到默认值", false);
        }
    }

    // ---------------------------------------------------------------- layout

    private int panelX() {
        return 8;
    }

    private int panelY() {
        return 8;
    }

    private int panelW() {
        return this.width - 16;
    }

    private int panelH() {
        return this.height - 16;
    }

    private int numX() {
        return this.width - 176;
    }

    @Override
    protected void init() {
        this.entries = SkinCatalog.placeableEntries();
        this.clearWidgets();

        int left = panelX() + 10;
        int top = panelY() + 34;
        int cardW = 156;
        for (int i = 0; i < PlacementStore.SLOT_COUNT; i++) {
            this.slotX[i] = left;
            this.slotY[i] = top + i * 22;
            this.slotW[i] = cardW;
        }

        int listTop = top + PlacementStore.SLOT_COUNT * 22 + 14;
        for (int r = 0; r < LIST_ROWS; r++) {
            this.rowX[r] = left;
            this.rowY[r] = listTop + r * ROW_H;
            this.rowW[r] = cardW;
        }

        int pagerY = listTop + LIST_ROWS * ROW_H + 4;
        this.addRenderableWidget(new com.pifu.client.gui.PifuStyleButton(left, pagerY, 22, 18,
                Component.literal("<"), b -> {
            if (this.page > 0) {
                this.page--;
                this.refresh();
            }
        }));
        this.addRenderableWidget(new com.pifu.client.gui.PifuStyleButton(left + 26, pagerY, 22, 18,
                Component.literal(">"), b -> {
            if ((this.page + 1) * LIST_ROWS < this.entries.size()) {
                this.page++;
                this.refresh();
            }
        }));

        int nx = this.numX();
        int ny = panelY() + 34;
        PlacementSlot slot = PlacementStore.get(this.selectedSlot);
        for (int f = 0; f < 7; f++) {
            final int field = f;
            int y = ny + f * 24;
            this.addRenderableWidget(new com.pifu.client.gui.PifuStyleButton(nx + 36, y, 16, 16,
                    Component.literal("−"), b -> this.nudge(field, -1)));
            EditBox box = new EditBox(this.font, nx + 56, y, 56, 16, Component.literal(LABELS[f]));
            box.setValue(fmt(slot.field(field)));
            box.setMaxLength(10);
            box.setResponder(text -> this.onTyped(field, text));
            this.boxes[f] = box;
            this.addRenderableWidget(box);
            this.addRenderableWidget(new com.pifu.client.gui.PifuStyleButton(nx + 116, y, 16, 16,
                    Component.literal("+"), b -> this.nudge(field, 1)));
        }

        int bottom = this.height - 26;
        int bx = panelX() + 10;
        this.addRenderableWidget(new com.pifu.client.gui.PifuStyleButton(bx, bottom, 54, 20,
                Component.literal("保存"), b -> {
            PlacementStore.save();
            com.pifu.client.PlacementNetClient.sendOwn();
            this.setStatus(com.pifu.client.PlacementNetClient.canSync()
                    ? "已保存并同步（config/pifu-placement.json）"
                    : "已保存到本机（config/pifu-placement.json）", false);
        }));
        this.addRenderableWidget(new com.pifu.client.gui.PifuStyleButton(bx + 58, bottom, 74, 20,
                Component.literal("恢复默认"), b -> this.resetCurrentSlot())
                .withTooltip(Component.literal("把这一个栏位的数值恢复成该皮肤的默认摆放（快捷键 R；Shift+R 全部恢复）")));
        this.addRenderableWidget(new com.pifu.client.gui.PifuStyleButton(bx + 136, bottom, 74, 20,
                Component.literal("清空本槽"), b -> {
            PlacementStore.clear(this.selectedSlot);
            this.refresh();
        }));
        // 2026-11-15 服主定：手动开关，不要自动判定。打开后正常装备的帽子/背饰不再显示。
        this.addRenderableWidget(new com.pifu.client.gui.PifuStyleButton(bx + 214, bottom, 96, 20,
                Component.literal(hideEquippedLabel()), b -> {
            PlacementStore.setHideEquipped(!PlacementStore.hideEquipped());
            this.setStatus(PlacementStore.hideEquipped()
                    ? "隐藏原装备：开（正常装备的帽子/背饰不再显示）"
                    : "隐藏原装备：关（原装备会照常显示）", false);
            this.refresh();
        }).withTooltip(Component.literal("打开后，正常装备的帽子/背饰不再显示，只显示下面栏位里的摆件；保存后其他玩家也看到同样的效果")));
        this.addRenderableWidget(new com.pifu.client.gui.PifuStyleButton(bx + 314, bottom, 54, 20,
                Component.literal("关闭"), b -> this.onClose()));
        this.updateAssetScopes();
    }

    private void updateAssetScopes() {
        List<String> iconEntries = new ArrayList<>(LIST_ROWS);
        for (int r = 0; r < LIST_ROWS; r++) {
            String entry = this.entryAt(this.page * LIST_ROWS + r);
            if (entry != null) {
                iconEntries.add(entry);
            }
        }
        ScopeToken nextIcons = SkinAssetApi.acquireScope(AssetScopeKind.UI_ICON, iconEntries);
        SkinAssetApi.releaseScope(this.uiIconScope);
        this.uiIconScope = nextIcons;

        List<String> active3d = new ArrayList<>(PlacementStore.SLOT_COUNT);
        for (int i = 0; i < PlacementStore.SLOT_COUNT; i++) {
            PlacementSlot slot = PlacementStore.get(i);
            if (!slot.isEmpty() && slot.entry() != null && !slot.entry().isBlank()) {
                active3d.add(slot.entry());
            }
        }
        ScopeToken next3d = SkinAssetApi.acquireScope(AssetScopeKind.UI_3D, active3d);
        SkinAssetApi.releaseScope(this.ui3dScope);
        this.ui3dScope = next3d;
    }

    private String hideEquippedLabel() {
        return PlacementStore.hideEquipped() ? "隐藏原装备：开" : "隐藏原装备：关";
    }

    // ---------------------------------------------------------------- actions

    private String entryAt(int index) {
        return index >= 0 && index < this.entries.size() ? this.entries.get(index) : null;
    }

    private void selectSlot(int index) {
        this.selectedSlot = index;
        this.page = 0;
        this.refresh();
    }

    private void pick(String entry) {
        if (entry == null) {
            return;
        }
        int slash = entry.indexOf('/');
        String kind = entry.substring(0, slash);
        String id = entry.substring(slash + 1);
        for (int i = 0; i < PlacementStore.SLOT_COUNT; i++) {
            if (i == this.selectedSlot) {
                continue;
            }
            PlacementSlot other = PlacementStore.get(i);
            if (!other.isEmpty() && other.entry().equals(entry)) {
                this.setStatus("这件已经在栏位 " + (i + 1) + " 里了（禁止同槽重复）", true);
                return;
            }
        }
        String reason = PlacementRules.rejectReason(kind, id);
        if (reason != null && !reason.isEmpty()) {
            this.setStatus(reason, true);
            return;
        }
        PlacementStore.set(this.selectedSlot, PlacementSlot.fromDefaults(kind, id));
        this.setStatus("", false);
        this.refresh();
    }

    private void nudge(int field, int direction) {
        PlacementSlot slot = PlacementStore.get(this.selectedSlot);
        if (slot.isEmpty()) {
            this.setStatus("先给这个栏位选一件皮肤", true);
            return;
        }
        float value;
        if (field == 6) {
            // 缩放：最多只能到这件皮肤自己的默认值；加过头直接顶到上限（2026-11-20 服主定稿）
            float cap = com.pifu.client.PlacementCaps.cap(slot);
            value = com.pifu.client.PlacementCaps.nudge(slot.scale(), STEP[6] * direction, slot);
            if (direction > 0 && com.pifu.placement.PlacementLimits.atCap(value, cap,
                    com.pifu.client.PlacementCaps.uncapped())) {
                this.setStatus("这件皮肤的默认大小就是 " + fmt(cap) + "，不能再放大", true);
            }
        } else {
            value = slot.field(field) + STEP[field] * direction;
        }
        PlacementStore.set(this.selectedSlot, slot.withField(field, value));
        this.refresh();
    }

    private void onTyped(int field, String text) {
        PlacementSlot slot = PlacementStore.get(this.selectedSlot);
        if (slot.isEmpty()) {
            return;
        }
        try {
            float value = Float.parseFloat(text.trim());
            if (field == 6) {
                float cap = com.pifu.client.PlacementCaps.cap(slot);
                float typed = value;
                value = com.pifu.client.PlacementCaps.clamp(typed, slot);
                if (typed > cap + 1.0E-4F) {
                    this.setStatus("最多只能到这件皮肤的默认大小 " + fmt(cap), true);
                }
            }
            PlacementStore.set(this.selectedSlot, slot.withField(field, value));
        } catch (NumberFormatException ignored) {
            // 输入到一半（例如只打了个 "-"）不覆盖已有数值
        }
    }

    private void setStatus(String message, boolean error) {
        this.status = message == null ? "" : message;
        this.statusIsError = error;
    }

    private void refresh() {
        this.rebuildWidgets();
    }

    // ---------------------------------------------------------------- input

    /**
     * 键盘快捷键（在输入框里打字时不会触发）：
     * <ul>
     *   <li>{@code R} —— 把当前栏位恢复成「这件皮肤的默认摆放」；</li>
     *   <li>{@code Shift + R} —— 全部栏位一起恢复默认；</li>
     *   <li>{@code Delete} / {@code Backspace} —— 清空当前栏位。</li>
     * </ul>
     */
    @Override
    public boolean keyPressed(int keyCode, int scanCode, int modifiers) {
        boolean typing = this.getFocused() instanceof EditBox;
        if (!typing) {
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_R) {
                if (hasShiftDown()) {
                    this.resetAllSlots();
                } else {
                    this.resetCurrentSlot();
                }
                return true;
            }
            if (keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_DELETE || keyCode == org.lwjgl.glfw.GLFW.GLFW_KEY_BACKSPACE) {
                PlacementStore.clear(this.selectedSlot);
                this.setStatus("已清空栏位 " + (this.selectedSlot + 1), false);
                this.refresh();
                return true;
            }
        }
        return super.keyPressed(keyCode, scanCode, modifiers);
    }

    private void resetCurrentSlot() {
        PlacementSlot current = PlacementStore.get(this.selectedSlot);
        if (current.isEmpty()) {
            this.setStatus("栏位 " + (this.selectedSlot + 1) + " 还是空的", true);
            return;
        }
        PlacementStore.set(this.selectedSlot, PlacementSlot.fromDefaults(current.kind(), current.skinId()));
        this.setStatus("栏位 " + (this.selectedSlot + 1) + " 已恢复成该皮肤的默认摆放", false);
        this.refresh();
    }

    private void resetAllSlots() {
        for (int i = 0; i < PlacementStore.SLOT_COUNT; i++) {
            PlacementSlot slot = PlacementStore.get(i);
            if (!slot.isEmpty()) {
                PlacementStore.set(i, PlacementSlot.fromDefaults(slot.kind(), slot.skinId()));
            }
        }
        this.setStatus("所有栏位都恢复成各自的默认摆放", false);
        this.refresh();
    }

    @Override
    public boolean mouseDragged(double mouseX, double mouseY, int button, double dragX, double dragY) {
        if (this.draggingPreview && button == 0) {
            this.previewYaw -= (float) dragX * 0.03F;
            this.previewPitch = Math.max(-1.4F, Math.min(1.4F, this.previewPitch + (float) dragY * 0.03F));
            return true;
        }
        return super.mouseDragged(mouseX, mouseY, button, dragX, dragY);
    }

    @Override
    public boolean mouseReleased(double mouseX, double mouseY, int button) {
        if (this.draggingPreview && button == 0) {
            this.draggingPreview = false;
            return true;
        }
        return super.mouseReleased(mouseX, mouseY, button);
    }

    @Override
    public boolean mouseClicked(double mouseX, double mouseY, int button) {
        if (button == 0) {
            for (int i = 0; i < PlacementStore.SLOT_COUNT; i++) {
                if (inside(mouseX, mouseY, this.slotX[i], this.slotY[i], this.slotW[i], 20)) {
                    this.selectSlot(i);
                    return true;
                }
            }
            for (int r = 0; r < LIST_ROWS; r++) {
                if (inside(mouseX, mouseY, this.rowX[r], this.rowY[r], this.rowW[r], ROW_H)) {
                    this.pick(this.entryAt(this.page * LIST_ROWS + r));
                    return true;
                }
            }
        }
        if (button == 0 && this.insidePreview(mouseX, mouseY)) {
            this.draggingPreview = true;
            return true;
        }
        return super.mouseClicked(mouseX, mouseY, button);
    }

    private static boolean inside(double mx, double my, int x, int y, int w, int h) {
        return mx >= x && mx < x + w && my >= y && my < y + h;
    }

    // ---------------------------------------------------------------- render

    /** 不画原版的模糊/压暗背景 —— 主 mod 衣柜也是把它整个覆盖成空的。 */
    @Override
    public void renderBackground(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        graphics.fillGradient(0, 0, this.width, this.height, BG_TOP, BG_BOTTOM);
    }

    @Override
    public void render(GuiGraphics graphics, int mouseX, int mouseY, float delta) {
        this.renderBackground(graphics, mouseX, mouseY, delta);

        int x = this.panelX();
        int y = this.panelY();
        int w = this.panelW();
        int h = this.panelH();
        graphics.fill(x, y, x + w, y + h, PANEL);
        graphics.fillGradient(x, y, x + w, y + h, PANEL_GRADIENT, PANEL);
        graphics.fill(x, y, x + 3, y + 28, ACCENT);

        // 1) 只画底板与图标（此刻一个字都不画）
        this.renderSlots(graphics, mouseX, mouseY);
        this.renderList(graphics, mouseX, mouseY);

        // 2) 3D 预览（它会 flush 并动深度缓冲，所以放在文字之前）
        this.renderPreview(graphics);

        // 3) 按钮 / 输入框
        super.render(graphics, mouseX, mouseY, delta);

        // 4) 所有文字都放到最后画 —— 不管前面谁动了深度缓冲或绘制顺序，字一定在最上层
        //    （2026-11-15 服主反馈「槽位1/2/3 与 X/Y/Z 看不到」，就是这个原因）
        this.renderAllText(graphics, mouseX, mouseY);
    }

    /** 全部字符串集中在这里画（顺序：标题 → 栏位 → 列表 → 数值标签 → 底部提示）。 */
    private void renderAllText(GuiGraphics graphics, int mouseX, int mouseY) {
        int x = this.panelX();
        int y = this.panelY();
        int w = this.panelW();

        graphics.drawString(this.font, this.title, x + 12, y + 10, TITLE_COLOR, false);
        String hint = "按 F7 可随时打开";
        graphics.drawString(this.font, hint, x + w - 12 - this.font.width(hint), y + 10, TEXT_DIM, false);

        // 栏位行
        for (int i = 0; i < PlacementStore.SLOT_COUNT; i++) {
            int sx = this.slotX[i];
            int sy = this.slotY[i];
            boolean selected = i == this.selectedSlot;
            PlacementSlot slot = PlacementStore.get(i);
            String tag = "槽位" + (i + 1);
            int tx = sx + 6;
            graphics.drawString(this.font, tag, tx, sy + 6, selected ? ACCENT_TEXT : TEXT_DIM, false);
            tx += this.font.width(tag) + 6;
            if (!slot.isEmpty() && this.hasEntryVisual(slot.entry())) {
                tx += 20;
            }
            String label = slot.isEmpty() ? "空" : displayName(slot);
            graphics.drawString(this.font, label, tx, sy + 6, selected ? TITLE_COLOR : TEXT_COLOR, false);
        }

        // 列表标题：栏位卡片占到最后一格底部为止，标题只放在卡片与首行之间的空档里
        // （2026-11-15 服主反馈：原来 -ROW_H-12 会顶到槽位3 的「槽位3」字样上）
        graphics.drawString(this.font, "附加皮肤（已解锁 + 面数 ≤ 1000）", this.rowX[0], this.rowY[0] - 13, TEXT_DIM, false);
        for (int r = 0; r < LIST_ROWS; r++) {
            String entry = this.entryAt(this.page * LIST_ROWS + r);
            if (entry == null) {
                continue;
            }
            int rx = this.rowX[r];
            int ry = this.rowY[r];
            boolean hover = inside(mouseX, mouseY, rx, ry, this.rowW[r], ROW_H);
            int tx = this.hasEntryVisual(entry) ? rx + 22 : rx + 4;
            graphics.drawString(this.font, displayNameOf(entry), tx, ry + 5, hover ? TITLE_COLOR : TEXT_COLOR, false);
        }

        // 数值标签
        int nx = this.numX();
        int ny = y + 34;
        graphics.drawString(this.font, "位置 / 旋转 / 缩放", nx, y + 16, TITLE_COLOR, false);
        for (int f = 0; f < 7; f++) {
            graphics.drawString(this.font, LABELS[f], nx, ny + f * 24 + 4, TEXT_COLOR, false);
        }
        // 缩放上限提示（2026-11-20）：上限就是这件皮肤自己的默认大小
        PlacementSlot selected = PlacementStore.get(this.selectedSlot);
        if (!selected.isEmpty()) {
            int hy = ny + 7 * 24 + 4;
            if (com.pifu.client.PlacementCaps.uncapped()) {
                graphics.drawString(this.font, "缩放上限已解除", nx, hy, TEXT_DIM, false);
                graphics.drawString(this.font, "（服务端开关）", nx, hy + 10, TEXT_DIM, false);
            } else {
                graphics.drawString(this.font, "缩放上限", nx, hy, TEXT_DIM, false);
                graphics.drawString(this.font, "= 默认值 " + fmt(com.pifu.client.PlacementCaps.cap(selected)),
                        nx, hy + 10, TEXT_DIM, false);
            }
        }

        // 底部
        if (!this.status.isEmpty()) {
            graphics.drawString(this.font, this.status, x + 12, this.height - 44,
                    this.statusIsError ? TEXT_BAD : TEXT_COLOR, false);
        }
        String pager = (this.page + 1) + " / " + Math.max(1, this.pages());
        graphics.drawCenteredString(this.font, pager, this.panelX() + 10 + 78 + 12, this.height - 44, TEXT_DIM);
        String keys = "R 恢复默认 · Shift+R 全部恢复 · Delete 清空";
        graphics.drawString(this.font, keys, x + w - 12 - this.font.width(keys), this.height - 44, TEXT_DIM, false);
    }

    // ---------------------------------------------------------------- preview

    private int[] previewArea() {
        int x1 = this.panelX() + 180;
        int y1 = this.panelY() + 34;
        int x2 = Math.max(x1 + 80, this.numX() - 20);
        int y2 = this.panelY() + this.panelH() - 40;
        return new int[]{x1, y1, x2, y2};
    }

    /**
     * 3D 预览：<b>不再跟随鼠标</b>，改成「按住左键拖动 = 转方向」（2026-11-14 服主要求，和主 mod 衣柜一致）。
     * 拖动量累积到 {@link #previewYaw} / {@link #previewPitch}，松开鼠标保持当前角度。
     */
    private void renderPreview(GuiGraphics graphics) {
        if (this.minecraft == null || this.minecraft.player == null) {
            return;
        }
        int[] area = this.previewArea();
        float centerX = (area[0] + area[2]) / 2.0F;
        float centerY = (area[1] + area[3]) / 2.0F;
        var player = this.minecraft.player;
        org.joml.Quaternionf rotation = new org.joml.Quaternionf().rotateZ((float) Math.PI);
        rotation.mul(new org.joml.Quaternionf().rotateY(this.previewYaw));

        // 服主 2026-11-15 定：预览**只允许水平方向**，俯仰固定为 0。
        org.joml.Quaternionf lastRotation = new org.joml.Quaternionf();
        org.joml.Vector3f translation = new org.joml.Vector3f(0.0F, player.getBbHeight() / 2.0F + 0.0625F, 0.0F);
        InventoryScreen.renderEntityInInventory(graphics, centerX, centerY, 45.0F, translation, rotation,
                lastRotation, player);
    }

    private boolean insidePreview(double mouseX, double mouseY) {
        int[] area = this.previewArea();
        return inside(mouseX, mouseY, area[0], area[1], area[2] - area[0], area[3] - area[1]);
    }

    private int pages() {
        return Math.max(1, (this.entries.size() + LIST_ROWS - 1) / LIST_ROWS);
    }

    private boolean hasEntryVisual(String entry) {
        if (entry == null || entry.isBlank()) {
            return false;
        }
        if (SkinAssetApi.resolveFlatIcon(entry) != null) {
            return true;
        }
        ItemStack stack = SkinStacks.preview(entry);
        return stack != null && !stack.isEmpty();
    }

    private void drawEntryIcon(GuiGraphics graphics, String entry, int x, int y) {
        ResourceLocation flatIcon = SkinAssetApi.resolveFlatIcon(entry);
        if (flatIcon != null) {
            graphics.blit(flatIcon, x, y, 16, 16, 0.0F, 0.0F, 64, 64, 64, 64);
            return;
        }
        ItemStack stack = SkinStacks.preview(entry);
        if (stack != null && !stack.isEmpty()) {
            graphics.renderItem(stack, x, y);
        }
    }

    private void renderSlots(GuiGraphics graphics, int mouseX, int mouseY) {
        for (int i = 0; i < PlacementStore.SLOT_COUNT; i++) {
            int sx = this.slotX[i];
            int sy = this.slotY[i];
            boolean selected = i == this.selectedSlot;
            boolean hover = inside(mouseX, mouseY, sx, sy, this.slotW[i], 20);
            int fill = selected ? -14077650 : (hover ? -14405880 : -13947530);
            graphics.fill(sx, sy, sx + this.slotW[i], sy + 20, fill);
            if (selected) {
                graphics.fill(sx, sy, sx + 2, sy + 20, ACCENT);
            }
            PlacementSlot slot = PlacementStore.get(i);
            if (!slot.isEmpty()) {
                this.drawEntryIcon(graphics, slot.entry(), sx + 6 + this.font.width("槽位" + (i + 1)) + 4, sy + 2);
            }
        }
    }

    private void renderList(GuiGraphics graphics, int mouseX, int mouseY) {
        for (int r = 0; r < LIST_ROWS; r++) {
            String entry = this.entryAt(this.page * LIST_ROWS + r);
            if (entry == null) {
                continue;
            }
            int rx = this.rowX[r];
            int ry = this.rowY[r];
            boolean hover = inside(mouseX, mouseY, rx, ry, this.rowW[r], ROW_H);
            if (hover) {
                graphics.fill(rx, ry, rx + this.rowW[r], ry + ROW_H, -14013803);
            }
            this.drawEntryIcon(graphics, entry, rx + 2, ry + 1);
        }
    }

    private String displayName(PlacementSlot slot) {
        return displayNameOf(slot.entry());
    }

    private String displayNameOf(String entry) {
        if (entry == null) {
            return "";
        }
        int slash = entry.indexOf('/');
        if (slash < 0) {
            return entry;
        }
        String kind = entry.substring(0, slash);
        String id = entry.substring(slash + 1);
        String prefix = "back".equals(kind) ? "背饰 · " : "帽子 · ";
        String primaryKey = "skin.habitrain_lottery." + kind + "." + id;
        if (net.minecraft.client.resources.language.I18n.exists(primaryKey)) {
            return prefix + net.minecraft.client.resources.language.I18n.get(primaryKey);
        }
        String legacyKey = "screen.sre.skins." + kind + "." + id + ".name";
        if (net.minecraft.client.resources.language.I18n.exists(legacyKey)) {
            return prefix + net.minecraft.client.resources.language.I18n.get(legacyKey);
        }
        return prefix + id;
    }

    private static String fmt(float value) {
        if (Math.abs(value - Math.round(value)) < 1.0E-4F) {
            return Integer.toString(Math.round(value));
        }
        return String.format(Locale.ROOT, "%.2f", value);
    }

    @Override
    public void removed() {
        SkinAssetApi.releaseScope(this.uiIconScope);
        this.uiIconScope = null;
        SkinAssetApi.releaseScope(this.ui3dScope);
        this.ui3dScope = null;
        super.removed();
    }

    @Override
    public void onClose() {
        PlacementStore.save();
        // 关窗口也上传一次：保证「别人看到的你」和「你自己看到的」一致
        com.pifu.client.PlacementNetClient.sendOwn();
        if (this.minecraft != null) {
            this.minecraft.setScreen(this.parent);
        }
    }
}
