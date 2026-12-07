package com.pifu.client.compat;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemStack;

import java.lang.reflect.Method;

/**
 * 读<b>主模组</b>{@code habitrain_lottery} 的衣柜/仓库预览状态。
 *
 * <h2>为什么要它（2026-10-07 服主："帽子预览是主 mod 的预览"）</h2>
 * 主模组的预览界面是 {@code com.habitrain.lottery.client.gui.SkinWardrobeScreen}
 * （以及 {@code WarehouseScreen}）。它把"正在预览的那一件"算成 <b>{@code headStack}</b> / {@code previewStack}
 * 并按<b>头部</b>画出来 —— 对头饰没问题，对挂身体的背饰就会跑到头上、随预览的视角一起转。
 * 这两个界面自己提供了读取入口（常量池已核对）：
 * <pre>
 * SkinWardrobeScreen.selectedEntry()            → Entry（当前选中项）
 * SkinWardrobeScreen.previewStack(Entry)        → ItemStack（预览要画的那件）
 * SkinWardrobeScreen.headStack(Entry)           → ItemStack（同上，按头部那套）
 * </pre>
 * 本类用反射读它们（主模组改版/不在时只返回空，不影响启动），
 * 于是 {@code HatRenderLayer} 能在预览时把这件背饰画到<b>躯干</b>上。
 *
 * <p>刻意不直接 import 主模组的界面类：屏幕类只在客户端存在，用类名判断可以让这段逻辑
 * 对主模组的版本变化更耐受（名字对不上就当作"不是预览"，退回原行为）。</p>
 */
public final class MainModPreview {

    private static final String WARDROBE_SCREEN = "com.habitrain.lottery.client.gui.SkinWardrobeScreen";
    private static final String WAREHOUSE_SCREEN = "com.habitrain.lottery.client.gui.WarehouseScreen";
    private static final String PREVIEW_CONTEXT_CLASS = "com.habitrain.lottery.api.skin.client.SkinPreviewContext";

    private static Method currentForMethod;
    private static Method contextEntryMethod;
    private static boolean previewContextResolved;

    private MainModPreview() {
    }

    /**
     * 该实体此刻是否正在主模组的衣柜/仓库 3D 预览窗口内被绘制。
     *
     * <p>优先读取宿主 {@code SkinPreviewContext#currentFor(LivingEntity)}（精确到单次预览渲染块），
     * 老版本宿主没有该类时退回「本地玩家 + 衣柜/仓库界面已打开」。</p>
     */
    public static boolean isPreviewing(LivingEntity entity) {
        if (entity == null) {
            return false;
        }
        Object ctx = previewContextOf(entity);
        if (currentForMethod != null) {
            // 新版宿主提供了精确到单次预览渲染块的 SkinPreviewContext：直接以它为准，
            // 避免打开衣柜/仓库时把背景世界里正在渲染的本机玩家误判成预览实体。
            return ctx != null;
        }
        return entity == Minecraft.getInstance().player && isOpen();
    }

    /**
     * 当前预览上下文正在展示的皮肤条目（形如 {@code "hat/xxx"}、{@code "back/xxx"}、{@code "knife/xxx"}）；
     * 若不在预览或老版本宿主未提供上下文则返回 {@code null}。
     */
    public static String previewEntry(LivingEntity entity) {
        Object ctx = previewContextOf(entity);
        if (ctx == null || contextEntryMethod == null) {
            return null;
        }
        try {
            Object v = contextEntryMethod.invoke(ctx);
            return v instanceof String s ? s : null;
        } catch (Throwable ignored) {
            return null;
        }
    }

    private static Object previewContextOf(LivingEntity entity) {
        if (!previewContextResolved) {
            previewContextResolved = true;
            try {
                Class<?> cls = Class.forName(PREVIEW_CONTEXT_CLASS);
                for (Method m : cls.getMethods()) {
                    if ("currentFor".equals(m.getName()) && m.getParameterCount() == 1) {
                        currentForMethod = m;
                        Class<?> ret = m.getReturnType();
                        try {
                            contextEntryMethod = ret.getMethod("entry");
                        } catch (NoSuchMethodException ignored) {
                            contextEntryMethod = null;
                        }
                        break;
                    }
                }
            } catch (Throwable ignored) {
                currentForMethod = null;
                contextEntryMethod = null;
            }
        }
        Method m = currentForMethod;
        if (m == null) {
            return null;
        }
        try {
            return m.invoke(null, entity);
        } catch (Throwable ignored) {
            return null;
        }
    }

    /** 当前是否停在主模组的衣柜/仓库预览界面。 */
    public static boolean isOpen() {
        try {
            Screen screen = Minecraft.getInstance().screen;
            if (screen == null) {
                return false;
            }
            // 性能：先比类（Screen#getClass 的 getName 每帧都会被问，改成按类缓存布尔）
            Class<?> type = screen.getClass();
            Boolean cached = OPEN_CACHE.get(type);
            if (cached == null) {
                String name = type.getName();
                cached = WARDROBE_SCREEN.equals(name) || WAREHOUSE_SCREEN.equals(name);
                OPEN_CACHE.put(type, cached);
            }
            return cached;
        } catch (Throwable ignored) {
            return false;
        }
    }

    private static final java.util.Map<Class<?>, Boolean> OPEN_CACHE = new java.util.HashMap<>();

    /** 预览界面类 → 解析好的方法（[selectedEntry, previewStack, headStack]，可能为 null）。 */
    private static final java.util.Map<Class<?>, Method[]> METHOD_CACHE = new java.util.HashMap<>();

    /**
     * 主模组当前预览的那一件物品；拿不到就是空。
     *
     * <p>先用 {@code previewStack(selectedEntry())}，失败再试 {@code headStack(selectedEntry())}；
     * 方法名按参数个数与返回类型匹配，不写死访问修饰符（私有方法用 setAccessible 读）。</p>
     */
    public static ItemStack previewedStack() {
        try {
            Screen screen = Minecraft.getInstance().screen;
            if (screen == null) {
                return ItemStack.EMPTY;
            }
            Object entry = invokeNoArg(screen, "selectedEntry");
            if (entry == null) {
                return ItemStack.EMPTY;
            }
            ItemStack stack = invokeEntry(screen, entry, "previewStack");
            return stack.isEmpty() ? invokeEntry(screen, entry, "headStack") : stack;
        } catch (Throwable ignored) {
            return ItemStack.EMPTY;
        }
    }

    private static Object invokeNoArg(Object target, String name) throws Exception {
        Class<?> type = target.getClass();
        Method[] methods = methodsFor(type);
        Method m = methods[0];
        return m == null ? null : m.invoke(target);
    }

    private static ItemStack invokeEntry(Object target, Object entry, String name) throws Exception {
        Class<?> type = target.getClass();
        Method[] methods = methodsFor(type);
        Method m = "previewStack".equals(name) ? methods[1] : methods[2];
        if (m == null || !m.getParameterTypes()[0].isInstance(entry)) {
            return ItemStack.EMPTY;
        }
        Object value = m.invoke(target, entry);
        return value instanceof ItemStack stack ? stack : ItemStack.EMPTY;
    }

    /**
     * 解析预览界面类的三个方法（只做一次；之后每帧直接 invoke）。
     *
     * <p>性能：原来每次调用都遍历 {@code getDeclaredMethods()} 再 {@code setAccessible}，
     * 预览界面打开时每帧都要走好几遍 —— 那正是"打开衣柜时特别卡"的一部分。</p>
     */
    private static synchronized Method[] methodsFor(Class<?> type) {
        Method[] cached = METHOD_CACHE.get(type);
        if (cached != null) {
            return cached;
        }
        Method[] found = new Method[3];
        for (Method m : type.getDeclaredMethods()) {
            int params = m.getParameterCount();
            String name = m.getName();
            try {
                if ("selectedEntry".equals(name) && params == 0) {
                    m.setAccessible(true);
                    found[0] = m;
                } else if (("previewStack".equals(name) || "headStack".equals(name)) && params == 1) {
                    m.setAccessible(true);
                    found["previewStack".equals(name) ? 1 : 2] = m;
                }
            } catch (Throwable ignored) {
                // 单个方法不可访问就跳过
            }
        }
        METHOD_CACHE.put(type, found);
        return found;
    }
}
