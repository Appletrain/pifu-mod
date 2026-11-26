/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.JsonArray
 *  com.google.gson.JsonObject
 *  org.joml.Matrix4f
 *  org.joml.Matrix4fc
 *  org.joml.Quaternionf
 *  org.joml.Quaternionfc
 *  org.joml.Vector3f
 *  org.joml.Vector3fc
 */
package com.pifu.client.tacz;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.pifu.client.tacz.McsKnifeTimeline;
import com.pifu.client.tacz.UspRig;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Quaternionf;
import org.joml.Quaternionfc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class McsKnifeRig {
    public static final float SOURCE_WINDUP_SECONDS = 0.0667f;
    public static final float SOURCE_STRIKE_SECONDS = 0.1833f;
    public static final float SOURCE_FOLLOW_THROUGH_SECONDS = 0.4167f;
    public static final float STRIKE_SECONDS = 0.14f;
    private static final float FOLLOW_THROUGH_SECONDS = 0.3f;
    private static final float RECOVER_SECONDS = 0.6f;
    private final UspRig rig;
    private final Matrix4f itemBasis;
    private final Matrix4f[] idle;
    private final Matrix4f[] windup;
    private final Vector3f itemGrip;
    private final Matrix4f windupAlignment;
    private final boolean alignWindup;
    private final int elbow;
    private final int knife;
    private final int hand;
    private final int supportHand;

    public McsKnifeRig(JsonObject data) {
        this.rig = new UspRig(data);
        JsonArray grip = data.getAsJsonArray("itemGrip");
        float scale = data.get("itemScale").getAsFloat();
        this.itemBasis = new Matrix4f().translate(8.0f, 4.0f, 8.0f).rotateZ(data.get("itemRoll").getAsFloat() * (float)Math.PI / 180.0f).scale(-scale, -scale, scale).translate(-grip.get(0).getAsFloat(), -grip.get(1).getAsFloat(), -grip.get(2).getAsFloat()).mul((Matrix4fc)new Matrix4f((Matrix4fc)this.rig.pose("static_idle", 0.0f, "", 0.0f)[this.rig.index("knife")]).invert());
        this.itemGrip = new Vector3f(grip.get(0).getAsFloat(), grip.get(1).getAsFloat(), grip.get(2).getAsFloat());
        this.idle = this.rig.localPose("static_idle", 0.0f, "", 0.0f);
        this.elbow = this.rig.index("right_elbow");
        this.knife = this.rig.index("knife");
        this.hand = this.rig.index("righthand_pos");
        this.supportHand = this.rig.index("lefthand_pos");
        this.windup = this.sourceAttack(0.0667f);
        // 2026-11-07: karambit geometries have no real right_elbow bone, so the elbow alignment
        // above is computed from a zero-length placeholder and pushes the whole arm forward while
        // charging. Those rigs set "windupAlign": false to skip it.
        // 更狠的一种是连 right_elbow 骨都没有（pifu_mcs_e7m5v3d）：index() 返回 -1，
        // 原来这里会在 worldPose 之后直接越界（ArrayIndexOutOfBoundsException: Index -1）。
        this.alignWindup = (!data.has("windupAlign") || data.get("windupAlign").getAsBoolean()) && this.elbow >= 0;
        if (this.alignWindup) {
            Matrix4f[] guard = this.worldPose(this.idle);
            Matrix4f[] sourceWindup = this.worldPose(this.windup);
            Vector3f idlePalm = this.palm(guard);
            Vector3f targetPalm = new Vector3f((Vector3fc)idlePalm).add(0.0f, -4.0f, -3.0f);
            float degrees = (float)Math.PI / 180;
            Matrix4f shoulder = new Matrix4f().translate((Vector3fc)targetPalm).rotateZYX(40.0f * degrees, 8.0f * degrees, -30.0f * degrees).translate(-idlePalm.x, -idlePalm.y, -idlePalm.z).mul((Matrix4fc)guard[this.elbow]);
            Matrix4f alignment = shoulder.mul((Matrix4fc)new Matrix4f((Matrix4fc)sourceWindup[this.elbow]).invert());
            Vector3f correction = new Vector3f((Vector3fc)targetPalm).sub((Vector3fc)alignment.transformPosition(this.palm(sourceWindup)));
            this.windupAlignment = new Matrix4f().translate((Vector3fc)correction).mul((Matrix4fc)alignment);
            this.alignElbow(this.windup, 1.0f);
            this.attachKnife(this.windup);
        } else {
            this.windupAlignment = new Matrix4f();
        }
    }

    public UspRig source() {
        return this.rig;
    }

    public Matrix4f itemBasis() {
        return new Matrix4f((Matrix4fc)this.itemBasis);
    }

    public Matrix4f[] pose(McsKnifeTimeline.Frame frame) {
        return this.worldPose(this.localPose(frame));
    }

    private Matrix4f[] worldPose(Matrix4f[] local) {
        Matrix4f[] result = new Matrix4f[local.length];
        for (int i = 0; i < result.length; ++i) {
            this.accumulate(i, local, result);
        }
        return result;
    }

    private Matrix4f accumulate(int i, Matrix4f[] local, Matrix4f[] result) {
        if (result[i] != null) {
            return result[i];
        }
        int parent = this.rig.index(this.rig.bones().get(i).parent());
        result[i] = parent < 0 ? local[i] : new Matrix4f((Matrix4fc)this.accumulate(parent, local, result)).mul((Matrix4fc)local[i]);
        return result[i];
    }

    private Matrix4f[] localPose(McsKnifeTimeline.Frame frame) {
        Matrix4f[] result;
        if (frame.clip().equals("charge")) {
            result = this.chargePose(frame.seconds(), frame.heldSeconds());
        } else if (frame.clip().equals("charge_release")) {
            float seconds = frame.seconds();
            if (seconds < 0.3f) {
                float sourceTime = seconds < 0.14f ? 0.0667f + 0.11660001f * McsKnifeRig.smooth(seconds / 0.14f) : 0.1833f + 0.2334f * McsKnifeRig.smooth((seconds - 0.14f) / 0.16000001f);
                result = this.sourceAttack(sourceTime);
                if (this.alignWindup) {
                    this.alignElbow(result, 1.0f - McsKnifeRig.smooth(seconds / 0.14f));
                }
            } else {
                result = McsKnifeRig.blendPose(this.sourceAttack(0.4167f), this.idle, McsKnifeRig.smooth((seconds - 0.3f) / 0.3f));
            }
        } else {
            result = this.rig.localPose(frame.clip(), frame.seconds(), "", 0.0f);
        }
        if (frame.previous() != null) {
            Matrix4f[] previous = this.localPose(frame.previous());
            for (int i = 0; i < result.length; ++i) {
                result[i] = McsKnifeRig.blend(previous[i], result[i], frame.blend());
            }
        }
        if (McsKnifeRig.adapted(frame) && this.alignWindup) {
            this.attachKnife(result);
        }
        return result;
    }

    private Matrix4f[] chargePose(float progress, float heldSeconds) {
        Matrix4f[] result = McsKnifeRig.blendPose(this.idle, this.windup, McsKnifeRig.smooth(progress));
        float tension = McsKnifeRig.smooth(heldSeconds / 0.2f);
        float tremor = tension * (float)(Math.sin(heldSeconds * 37.0f) + 0.35 * Math.sin(heldSeconds * 53.0f));
        if (this.elbow >= 0) {
            this.translateElbow(result, new Vector3f(0.0f, 0.035f * tremor, 0.025f * tremor));
        }
        return result;
    }

    private Matrix4f[] sourceAttack(float seconds) {
        Matrix4f[] result = this.rig.localPose("melee_push", seconds, "", 0.0f);
        result[this.hand] = new Matrix4f((Matrix4fc)this.idle[this.hand]);
        result[this.supportHand] = new Matrix4f((Matrix4fc)this.idle[this.supportHand]);
        return result;
    }

    private Vector3f palm(Matrix4f[] pose) {
        return new Matrix4f((Matrix4fc)pose[this.hand]).rotateZ((float)Math.PI).transformPosition(new Vector3f(-6.0f, 10.0f, 0.0f));
    }

    private void translateElbow(Matrix4f[] local, Vector3f offset) {
        if (this.elbow < 0) {
            return;
        }
        int parent = this.rig.index(this.rig.bones().get(this.elbow).parent());
        Vector3f translation = parent < 0 ? new Vector3f((Vector3fc)offset) : new Matrix4f((Matrix4fc)this.worldPose(local)[parent]).invert().transformDirection(new Vector3f((Vector3fc)offset));
        Matrix4f matrix = local[this.elbow];
        matrix.setTranslation((Vector3fc)matrix.getTranslation(new Vector3f()).add((Vector3fc)translation));
    }

    private void alignElbow(Matrix4f[] local, float weight) {
        if (this.elbow < 0) {
            return;
        }
        Matrix4f[] world = this.worldPose(local);
        int parent = this.rig.index(this.rig.bones().get(this.elbow).parent());
        Matrix4f parentInverse = parent < 0 ? new Matrix4f() : new Matrix4f((Matrix4fc)world[parent]).invert();
        local[this.elbow] = parentInverse.mul((Matrix4fc)McsKnifeRig.blend(new Matrix4f(), this.windupAlignment, weight)).mul((Matrix4fc)world[this.elbow]);
    }

    private void attachKnife(Matrix4f[] local) {
        Matrix4f[] world = this.worldPose(local);
        int parent = this.rig.index(this.rig.bones().get(this.knife).parent());
        Vector3f target = new Matrix4f((Matrix4fc)world[parent]).invert().transformPosition(this.palm(world));
        Vector3f current = local[this.knife].transformPosition(new Vector3f((Vector3fc)this.itemGrip));
        local[this.knife].setTranslation((Vector3fc)local[this.knife].getTranslation(new Vector3f()).add((Vector3fc)target.sub((Vector3fc)current)));
    }

    private static boolean adapted(McsKnifeTimeline.Frame frame) {
        return frame.clip().equals("charge") || frame.clip().equals("charge_release") || frame.previous() != null && McsKnifeRig.adapted(frame.previous());
    }

    private static Matrix4f[] blendPose(Matrix4f[] from, Matrix4f[] to, float t) {
        Matrix4f[] result = new Matrix4f[from.length];
        for (int i = 0; i < result.length; ++i) {
            result[i] = McsKnifeRig.blend(from[i], to[i], t);
        }
        return result;
    }

    private static float smooth(float t) {
        float p = Math.max(0.0f, Math.min(1.0f, t));
        return p * p * p * (10.0f + p * (-15.0f + 6.0f * p));
    }

    private static Matrix4f blend(Matrix4f from, Matrix4f to, float t) {
        boolean toVisible;
        Vector3f position = from.getTranslation(new Vector3f()).lerp((Vector3fc)to.getTranslation(new Vector3f()), t);
        Vector3f fromScale = from.getScale(new Vector3f());
        Vector3f toScale = to.getScale(new Vector3f());
        boolean fromVisible = Math.min(fromScale.x, Math.min(fromScale.y, fromScale.z)) > 1.0E-5f;
        boolean bl = toVisible = Math.min(toScale.x, Math.min(toScale.y, toScale.z)) > 1.0E-5f;
        Quaternionf fromRotation = fromVisible ? from.getUnnormalizedRotation(new Quaternionf()) : (toVisible ? to.getUnnormalizedRotation(new Quaternionf()) : new Quaternionf());
        Quaternionf toRotation = toVisible ? to.getUnnormalizedRotation(new Quaternionf()) : new Quaternionf((Quaternionfc)fromRotation);
        Quaternionf rotation = fromRotation.slerp((Quaternionfc)toRotation, t);
        Vector3f scale = fromScale.lerp((Vector3fc)toScale, t);
        return new Matrix4f().translationRotateScale((Vector3fc)position, (Quaternionfc)rotation, (Vector3fc)scale);
    }
}

