package com.pifu.client.tacz;

import net.minecraft.client.model.PlayerModel;
import net.minecraft.client.model.geom.ModelPart;

/**
 * Hides the vanilla / First-Person-Model arms while a bone driven MCS knife is held.
 *
 * <p>{@code FirstPersonArmsMixin} flips this on at the head of {@code PlayerRenderer.render}
 * (only in first person, only for the local player, only while holding a pifu_mcs_* knife) and
 * flips it off at return.</p>
 *
 * <p>Since 1.21.1 {@code ModelPart} has two {@code render} overloads (4 args and 5 args with a
 * colour) and the player model goes through the 5 arg one, cancelling the 4 arg method is not
 * enough. Toggling {@link ModelPart#visible} works for both: the 5 arg render returns early when
 * {@code visible} is false, and it also drops the sleeves because the child parts are never
 * visited.</p>
 *
 * <p>The arm that stays on screen is the one our own {@code McsKnifeRenderer} draws from the
 * rig's {@code righthand_pos} / {@code lefthand_pos} bones - the same approach as the
 * habitrain_skins MCS knife skins.</p>
 */
public final class FirstPersonArms {

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("pifu/tacz");
    private static volatile ModelPart[] hidden;
    private static boolean[] savedVisible;
    private static int depth;
    private static int suspendDepth;
    private static long logAt;

    private FirstPersonArms() {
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
        savedVisible = new boolean[]{right.visible, left.visible};
        right.visible = false;
        left.visible = false;
        hidden = new ModelPart[]{right, left};
        depth = 1;
        trace("begin");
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
            arms[0].visible = saved[0];
            arms[1].visible = saved[1];
        }
        hidden = null;
        savedVisible = null;
        depth = 0;
    }

    /** True while {@code PlayerRenderer.render} of the local player runs in our first person window. */
    public static boolean isHiding() {
        return hidden != null;
    }

    private static void trace(String what) {
        long now = System.currentTimeMillis();
        if (now - logAt < 2000L) {
            return;
        }
        logAt = now;
        LOGGER.info("tacz: arms {} hiding={} suspend={}", what, hidden != null, suspendDepth);
    }

    public static boolean shouldHide(ModelPart part) {
        if (suspendDepth > 0) {
            return false;
        }
        ModelPart[] arms = hidden;
        if (arms == null) {
            return false;
        }
        return part == arms[0] || part == arms[1];
    }
}
