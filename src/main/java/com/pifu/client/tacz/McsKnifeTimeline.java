/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.client.tacz;

public final class McsKnifeTimeline {
    public static final float BLEND_SECONDS = 0.12f;
    public static final int CHARGE_TICKS = 8;
    public static final String CHARGE_CLIP = "charge";
    public static final String CHARGED_ATTACK_CLIP = "charge_release";
    public static final float CHARGED_ATTACK_SECONDS = 0.65f;
    private static final float RELEASE_BLEND_SECONDS = 0.05f;
    private static final int RELEASE_SWING_GUARD_TICKS = 6;
    private final float drawLength;
    private final float attackLength;
    private final float inspectLength;
    private boolean attacking;
    private boolean chargedAttack;
    private boolean charging;
    private boolean returning;
    private boolean wasSwinging;
    private int ticks;
    private int lastSwing = -1;
    private int heldTicks;
    private int chargeDuration = 8;
    private int swingGuard;
    private float charge;
    private float previousCharge;
    private float blendSeconds = 0.12f;
    private Frame interrupted;

    public McsKnifeTimeline(float drawLength, float attackLength, float inspectLength) {
        this.drawLength = drawLength;
        this.attackLength = attackLength;
        this.inspectLength = inspectLength;
    }

    public void tick(boolean swinging, int swingTime) {
        this.tick(false, 0, 8, swinging, swingTime);
    }

    public void tick(boolean using, int useTicks, int maxChargeTicks, boolean swinging, int swingTime) {
        boolean newSwing;
        Frame outgoing = this.frame(1.0f);
        ++this.ticks;
        boolean bl = newSwing = swinging && (!this.wasSwinging || swingTime < this.lastSwing);
        if (using) {
            if (!this.charging) {
                this.begin(outgoing, 0.12f);
                this.charging = true;
                this.returning = false;
                this.chargedAttack = false;
                this.attacking = false;
                this.previousCharge = 0.0f;
                this.charge = 0.0f;
            }
            this.chargeDuration = Math.max(1, maxChargeTicks);
            this.heldTicks = Math.max(0, useTicks);
            this.previousCharge = this.charge;
            this.charge = Math.min(1.0f, (float)this.heldTicks / (float)this.chargeDuration);
            this.swingGuard = 0;
        } else if (this.charging) {
            this.charging = false;
            if (this.heldTicks > this.chargeDuration) {
                this.begin(outgoing, 0.05f);
                this.chargedAttack = true;
                this.attacking = true;
                this.swingGuard = 6;
            } else {
                this.begin(outgoing, 0.12f);
                this.returning = true;
                this.attacking = false;
                this.swingGuard = 6;
            }
        } else if (newSwing && this.swingGuard == 0) {
            this.begin(outgoing, 0.12f);
            this.attacking = true;
            this.chargedAttack = false;
            this.returning = false;
        }
        if ((float)this.ticks / 20.0f >= this.blendSeconds) {
            this.interrupted = null;
        }
        if (!using && this.swingGuard > 0) {
            --this.swingGuard;
        }
        this.wasSwinging = swinging;
        this.lastSwing = swingTime;
    }

    private void begin(Frame outgoing, float duration) {
        this.interrupted = outgoing;
        this.blendSeconds = duration;
        this.ticks = 0;
    }

    public Frame frame(float partial) {
        Frame frame;
        float p = Math.max(0.0f, Math.min(1.0f, partial));
        float time = ((float)this.ticks + p) / 20.0f;
        if (this.charging) {
            float progress = this.previousCharge + (this.charge - this.previousCharge) * p;
            float heldSeconds = Math.max(0.0f, ((float)(this.heldTicks - 1) + p - (float)this.chargeDuration) / 20.0f);
            frame = new Frame(CHARGE_CLIP, progress, null, 1.0f, heldSeconds);
        } else if (this.returning) {
            frame = Frame.IDLE;
        } else if (!this.attacking) {
            frame = time < this.drawLength ? new Frame("draw", time, null, 1.0f) : McsKnifeTimeline.transition(Frame.IDLE, new Frame("draw", this.drawLength, null, 1.0f), time - this.drawLength);
        } else {
            String clip;
            float length = this.chargedAttack ? 0.65f : this.attackLength;
            String string = clip = this.chargedAttack ? CHARGED_ATTACK_CLIP : "melee_push";
            frame = time < length ? new Frame(clip, time, null, 1.0f) : (time < length + this.inspectLength ? McsKnifeTimeline.transition(new Frame("inspect", time - length, null, 1.0f), new Frame(clip, length, null, 1.0f), time - length) : McsKnifeTimeline.transition(Frame.IDLE, new Frame("inspect", this.inspectLength, null, 1.0f), time - length - this.inspectLength));
        }
        return this.interrupted != null ? McsKnifeTimeline.transition(frame, this.interrupted, time, this.blendSeconds) : frame;
    }

    private static Frame transition(Frame target, Frame previous, float seconds) {
        return McsKnifeTimeline.transition(target, previous, seconds, 0.12f);
    }

    private static Frame transition(Frame target, Frame previous, float seconds, float duration) {
        if (seconds >= duration) {
            return target;
        }
        float t = Math.max(0.0f, seconds / duration);
        return new Frame(target.clip, target.seconds, previous, t * t * (3.0f - 2.0f * t), target.heldSeconds);
    }

    public record Frame(String clip, float seconds, Frame previous, float blend, float heldSeconds) {
        public static final Frame IDLE = new Frame("static_idle", 0.0f, null, 1.0f);

        public Frame(String clip, float seconds, Frame previous, float blend) {
            this(clip, seconds, previous, blend, 0.0f);
        }
    }
}

