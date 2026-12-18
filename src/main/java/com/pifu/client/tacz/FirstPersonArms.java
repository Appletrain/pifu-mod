package com.pifu.client.tacz;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;

/**
 * Hides the First-Person-Model world-body arms while a bone driven MCS weapon is held.
 *
 */
public final class FirstPersonArms {

    private static final boolean FIRSTPERSON_LOADED = FabricLoader.getInstance().isModLoaded("firstperson");
    private static final MethodHandle FPM_ENABLED = resolveApiBoolean("isEnabled");
    private static final MethodHandle FPM_RENDERING_PLAYER = resolveApiBoolean("isRenderingPlayer");

    private static int suspendDepth;

    private FirstPersonArms() {
    }

    /**
     * Returns {@code true} strictly when {@code firstperson} is actively rendering the local
     * player's body in the world in first-person camera — never during GUI paperdoll / wardrobe
     * previews (where {@code FirstPersonAPI#isRenderingPlayer()} is {@code false}).
     */
    public static boolean isFirstPersonBodyPass(AbstractClientPlayer player) {
        if (suspendDepth > 0 || !FIRSTPERSON_LOADED || player == null) {
            return false;
        }
        Minecraft mc = Minecraft.getInstance();
        if (player != mc.player || !mc.options.getCameraType().isFirstPerson()) {
            return false;
        }
        if (com.pifu.client.compat.MainModPreview.isPreviewing(player)
                || mc.screen instanceof com.pifu.client.gui.PlacementScreen) {
            return false;
        }
        return invokeFlag(FPM_ENABLED) && invokeFlag(FPM_RENDERING_PLAYER);
    }

    private static MethodHandle resolveApiBoolean(String methodName) {
        if (!FIRSTPERSON_LOADED) {
            return null;
        }
        try {
            Class<?> api = Class.forName("dev.tr7zw.firstperson.api.FirstPersonAPI");
            return MethodHandles.publicLookup().findStatic(api, methodName, MethodType.methodType(boolean.class));
        } catch (ReflectiveOperationException | LinkageError ignored) {
            return null;
        }
    }

    private static boolean invokeFlag(MethodHandle handle) {
        if (handle == null) {
            return false;
        }
        try {
            return (boolean) handle.invokeExact();
        } catch (Throwable ignored) {
            return false;
        }
    }

    /** Lets our own renderer draw the arm mesh while the vanilla pass stays hidden. */
    public static void suspend() {
        suspendDepth++;
    }

    public static void resume() {
        if (suspendDepth > 0) {
            suspendDepth--;
        }
    }

}
