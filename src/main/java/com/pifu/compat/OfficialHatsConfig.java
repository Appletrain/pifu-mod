package com.pifu.compat;

import java.lang.reflect.Field;
import net.minecraft.client.Minecraft;
import net.minecraft.world.entity.LivingEntity;

/**
 * 官方 mod 的两个帽子显示开关：{@code SREClientConfig#hideAllHats} / {@code #showOwnHatOnly}。
 *
 * <p>它们在游戏里的位置是：按 {@code N} 打开皮肤管理界面（{@code SkinManagementScreen}）→
 * 右上角一排两个勾选框「隐藏帽子」/「仅显示自己」
 * （{@code SkinManagementScreen#initHatConfigCheckboxes}，勾选后立刻 {@code config.reload()}）。</p>
 *
 * <h2>为什么需要这个类（2026-12-01 服主定）</h2>
 * 官方这两个开关只作用在 {@code HatEquipmentApi#getDisplayedHatSkinName} 这条链上，
 * 而本模组的三条自绘线（自定义摆放、{@code hats:anchor=body} 背饰、主 mod 的 {@code back/<id>} 图层）
 * 都不读它 —— 结果勾了「隐藏帽子」之后帽子没了、我们的摆件与背饰还在。
 * 服主要求统一：<b>隐藏帽子 = 帽子 + 背饰 + 自定义摆放全都不画；仅显示自己 = 别人的不画、只画自己的</b>。
 *
 * <h2>性能</h2>
 * 反射到的 {@link Field} 只解析一次，两个布尔值按 tick 缓存（{@link com.pifu.client.TickCache#now()}），
 * 每帧只比较一个 long 加两个 boolean；类缺失（没装官方 mod）时永久短路，返回 false。
 */
public final class OfficialHatsConfig {

    private static java.lang.reflect.Method instanceMethod;
    private static Field hideAllHatsField;
    private static Field showOwnHatOnlyField;
    private static boolean failed;

    private static long cachedTick = Long.MIN_VALUE;
    private static boolean cachedHideAll;
    private static boolean cachedOwnOnly;

    private OfficialHatsConfig() {
    }

    /** 这个玩家的帽子 / 背饰 / 自定义摆放该不该画（按官方两个开关）。 */
    public static boolean hiddenFor(LivingEntity entity) {
        // 衣柜/仓库 3D 预览里 PlayerPreview 会临时把 SREClientConfig.hideAllHats 置为 true 来压制已穿戴的虚拟帽层，
        // 以便由原版 CustomHeadLayer 单独画出正在预览的帽子。此处必须在触发每 tick 缓存更新（roll）之前直接放行：
        // 既保证预览界面永远可见，也防止临时标志污染本 tick 的全局缓存。
        if (com.pifu.client.compat.MainModPreview.isPreviewing(entity)) {
            return false;
        }
        roll();
        if (cachedHideAll) {
            return true;
        }
        return cachedOwnOnly && entity != Minecraft.getInstance().player;
    }

    /** 「隐藏帽子」当前是否打开（调试/联动用）。 */
    public static boolean hideAll() {
        roll();
        return cachedHideAll;
    }

    /** 「仅显示自己」当前是否打开（调试/联动用）。 */
    public static boolean ownOnly() {
        roll();
        return cachedOwnOnly;
    }

    /** 断线 / 换存档时清缓存（配置对象可能被重建）。 */
    public static void clearCache() {
        instanceMethod = null;
        hideAllHatsField = null;
        showOwnHatOnlyField = null;
        failed = false;
        cachedTick = Long.MIN_VALUE;
        cachedHideAll = false;
        cachedOwnOnly = false;
    }

    private static void roll() {
        long now = com.pifu.client.TickCache.now();
        if (now != Long.MIN_VALUE && now == cachedTick) {
            return;
        }
        cachedTick = now;
        Object current = instance();
        cachedHideAll = read(current, hideAllHatsField(current));
        cachedOwnOnly = read(current, showOwnHatOnlyField(current));
    }

    private static boolean read(Object instance, Field field) {
        if (failed || instance == null || field == null) {
            return false;
        }
        try {
            return field.getBoolean(instance);
        } catch (Throwable error) {
            failed = true;
            com.pifu.Hats.LOGGER.debug("[pifu] 读取官方帽子开关失败，之后不再尝试：{}", error.toString());
            return false;
        }
    }

    private static Object instance() {
        if (failed) {
            return null;
        }
        try {
            if (instanceMethod == null) {
                Class<?> type = Class.forName("io.wifi.starrailexpress.SREClientConfig");
                instanceMethod = type.getMethod("instance");
            }
            // 每 tick 取最新实例：AutoConfig.load() 会替换 SREClientConfig 对象，绝不缓存旧实例。
            return instanceMethod.invoke(null);
        } catch (Throwable error) {
            failed = true;
            com.pifu.Hats.LOGGER.debug("[pifu] 官方 SREClientConfig 不可用（正常：没装或改了名）：{}",
                    error.toString());
            return null;
        }
    }

    private static Field hideAllHatsField(Object instance) {
        if (hideAllHatsField == null && !failed && instance != null) {
            hideAllHatsField = field(instance, "hideAllHats");
        }
        return hideAllHatsField;
    }

    private static Field showOwnHatOnlyField(Object instance) {
        if (showOwnHatOnlyField == null && !failed && instance != null) {
            showOwnHatOnlyField = field(instance, "showOwnHatOnly");
        }
        return showOwnHatOnlyField;
    }

    private static Field field(Object instance, String name) {
        if (instance == null) {
            return null;
        }
        try {
            return instance.getClass().getField(name);
        } catch (NoSuchFieldException ignored) {
            com.pifu.Hats.LOGGER.debug("[pifu] 官方 SREClientConfig 里没有字段 {}（版本不同？）", name);
            return null;
        }
    }
}
