package com.pifu.client.tacz;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.player.AbstractClientPlayer;

/**
 * Hides the First-Person-Model world-body arms while a bone driven MCS weapon is held.
 *
 * <p>{@code FirstPersonArmsMixin} flips this on at the head of {@code PlayerRenderer.render}
 * ONLY during an active {@code firstperson} mod first-person player body pass (never inside GUI
 * 3D entity previews such as {@code SkinWardrobeScreen}, {@code InventoryScreen}, or
 * {@code PlacementScreen}) and restores visibility at return.</p>
 */
public final class FirstPersonArms {

    private static final boolean FIRSTPERSON_LOADED = FabricLoader.getInstance().isModLoaded("firstperson");
    private static final MethodHandle FPM_ENABLED = resolveApiBoolean("isEnabled");
    private static final MethodHandle FPM_RENDERING_PLAYER = resolveApiBoolean("isRenderingPlayer");

    private static volatile ModelPart[] hidden;
    private static boolean[] savedVisible;
    private static int depth;
    private static int suspendDepth;

    private FirstPersonArms() {
    }

    /**
     * Returns {@code true} strictly when {@code firstperson} is actively rendering the local
     * player's body in the world in first-person camera — never during GUI paperdoll / wardrobe
     * previews (where {@code FirstPersonAPI#isRenderingPlayer()} is {@code false}).
     */
    public static boolean isFirstPersonBodyPass(AbstractClientPlayer player) {
        if (!FIRSTPERSON_LOADED || player == null) {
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

    public static void begin(PlayerModel<?> model) {
        if (hidden != null) {
            // Already inside a player render (nested), keep the outer window.
            depth++;
            return;
        }
        ModelPart right = model.rightArm;
        ModelPart left = model.leftArm;
        ModelPart rightSleeve = model.rightSleeve;
        ModelPart leftSleeve = model.leftSleeve;
        savedVisible = new boolean[]{right.visible, left.visible, rightSleeve.visible, leftSleeve.visible};
        right.visible = false;
        left.visible = false;
        rightSleeve.visible = false;
        leftSleeve.visible = false;
        hidden = new ModelPart[]{right, left, rightSleeve, leftSleeve};
        depth = 1;
    }

    public static void end() {
        if (hidden == null) {
            return;
        }
        if (--depth > 0) {
            return;
        }
        ModelPart[] arms = hidden;
        boolean[] saved = savedVisible;
        if (arms != null && saved != null) {
            for (int i = 0, n = Math.min(arms.length, saved.length); i < n; i++) {
                arms[i].visible = saved[i];
            }
        }
        hidden = null;
        savedVisible = null;
        depth = 0;
    }

    /** True while {@code PlayerRenderer.render} of the local player runs in our first person window. */
    public static boolean isHiding() {
        return hidden != null;
    }

    public static boolean shouldHide(ModelPart part) {
        if (suspendDepth > 0) {
            return false;
        }
        ModelPart[] arms = hidden;
        if (arms == null) {
            return false;
        }
        for (int i = 0; i < arms.length; i++) {
            if (part == arms[i]) {
                return true;
            }
        }
        return false;
    }
}
