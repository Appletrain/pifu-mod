package com.pifu.compat;

import com.pifu.knife.client.McsKnifeAssets;
import java.lang.reflect.Method;
import net.fabricmc.api.EnvType;
import net.fabricmc.api.Environment;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;

/**
 * First Person Model（firstperson-fabric 2.7.x）桥：**拿刀时自动"按一下 F6"**。
 *
 * <p>FPM 的 F6 键做的是 {@code FirstPersonModelCore#setEnabled(!isEnabled())}。
 * 关掉之后 FPM 的 {@code HeldItemRendererMixin} 会直接 return（不再取消原版手持渲染），
 * 原版 {@code ItemInHandRenderer#renderArmWithItem} 正常跑，我们的
 * {@code McsKnifeInHandMixin} 就能接管，画出相机空间的 3D 刀 + 自绘手臂
 * （作者 habitrain_skins 的观感）。</p>
 *
 * <p>所以这里不做 {@code ActivationHandler}（那只是让 FPM 不画身体，
 * FPM 仍会取消原版手持渲染，实测第一人称什么都看不到）；
 * 改成在"开始持有 MCS 刀 / 放开"这两个瞬间调用
 * {@code dev.tr7zw.firstperson.api.FirstPersonAPI#setEnabled(boolean)}：
 * 拿刀 → 关掉 FPM；放开 → 恢复成我们关之前的那个状态（默认是开）。</p>
 *
 * <p>只在状态切换时动手，所以玩家自己按 F6 不会被我们一直覆盖。
 * 全部走反射，编译期不依赖 FPM。</p>
 */
@Environment(EnvType.CLIENT)
public final class FirstPersonModelBridge {
    private static final String API_CLASS = "dev.tr7zw.firstperson.api.FirstPersonAPI";

    private static boolean registered;
    private static boolean wasHolding;
    private static boolean weDisabled;

    private static Class<?> apiClass;
    private static Method isEnabledMethod;
    private static Method setEnabledMethod;

    private FirstPersonModelBridge() {
    }

    /** 客户端初始化时调用；FPM 没装就直接返回。 */
    public static void register() {
        if (registered || !FabricLoader.getInstance().isModLoaded("firstperson")) {
            return;
        }
        registered = true;
        try {
            apiClass = Class.forName(API_CLASS);
            isEnabledMethod = apiClass.getMethod("isEnabled");
            setEnabledMethod = apiClass.getMethod("setEnabled", boolean.class);
        } catch (Throwable throwable) {
            apiClass = null;
            com.pifu.knife.KnifeLog.LOGGER.warn("firstperson(fpm): api not reachable, skip integration", throwable);
            return;
        }
        ClientTickEvents.END_CLIENT_TICK.register(client -> tick());
        com.pifu.knife.KnifeLog.LOGGER.info(
                "firstperson(fpm): auto-toggle ready (turn FPM off while holding mcs knife, enabled={})",
                Boolean.valueOf(isEnabled()));
    }

    /** 手里（主手或副手）是否拿着 MCS 刀皮。 */
    public static boolean isHoldingKnife() {
        LocalPlayer player = Minecraft.getInstance().player;
        if (player == null) {
            return false;
        }
        return McsKnifeAssets.skinIdOf(player.getMainHandItem()) != null
                || McsKnifeAssets.skinIdOf(player.getOffhandItem()) != null;
    }

    private static void tick() {
        if (apiClass == null) {
            return;
        }
        boolean holding = isHoldingKnife();
        if (holding == wasHolding) {
            return;
        }
        wasHolding = holding;
        if (holding) {
            if (isEnabled()) {
                setEnabled(false);
                weDisabled = true;
                com.pifu.knife.KnifeLog.LOGGER.info("firstperson(fpm): holding mcs knife -> FPM disabled");
            }
        } else if (weDisabled) {
            weDisabled = false;
            if (!isEnabled()) {
                setEnabled(true);
                com.pifu.knife.KnifeLog.LOGGER.info("firstperson(fpm): mcs knife released -> FPM restored");
            }
        }
    }

    private static boolean isEnabled() {
        try {
            return Boolean.TRUE.equals(isEnabledMethod.invoke(null));
        } catch (Throwable throwable) {
            return true;
        }
    }

    private static void setEnabled(boolean enabled) {
        try {
            setEnabledMethod.invoke(null, Boolean.valueOf(enabled));
        } catch (Throwable throwable) {
            com.pifu.knife.KnifeLog.LOGGER.warn("firstperson(fpm): setEnabled({}) failed", Boolean.valueOf(enabled),
                    throwable);
        }
    }
}
