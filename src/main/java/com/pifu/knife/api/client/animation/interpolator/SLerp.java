package com.pifu.knife.api.client.animation.interpolator;

import com.pifu.knife.api.client.animation.AnimationChannelContent;

public class SLerp implements Interpolator {
    private AnimationChannelContent content;
    private final float[] out = new float[4];

    @Override
    public void compile(AnimationChannelContent content) {
        this.content = content;
    }

    @Override
    public float[] interpolate(int indexFrom, int indexTo, float alpha) {
        float[] fromArr = this.content.values[indexFrom];
        int offset = fromArr.length == 8 ? 4 : 0;
        float ax = fromArr[offset];
        float ay = fromArr[1 + offset];
        float az = fromArr[2 + offset];
        float aw = fromArr[3 + offset];
        float bx, by, bz, bw;
        if (indexFrom == indexTo) {
            bx = ax; by = ay; bz = az; bw = aw;
        } else {
            float[] toArr = this.content.values[indexTo];
            bx = toArr[0]; by = toArr[1]; bz = toArr[2]; bw = toArr[3];
        }
        float dot = ax * bx + ay * by + az * bz + aw * bw;
        if (dot < 0.0f) {
            bx = -bx; by = -by; bz = -bz; bw = -bw;
            dot = -dot;
        }
        float s0, s1;
        if (1.0 - (double)dot > 1.0E-6) {
            double omega = Math.acos(dot);
            double invSinOmega = 1.0 / Math.sin(omega);
            s0 = (float)(Math.sin((1.0 - (double)alpha) * omega) * invSinOmega);
            s1 = (float)(Math.sin((double)alpha * omega) * invSinOmega);
        } else {
            s0 = 1.0f - alpha;
            s1 = alpha;
        }
        this.out[0] = s0 * ax + s1 * bx;
        this.out[1] = s0 * ay + s1 * by;
        this.out[2] = s0 * az + s1 * bz;
        this.out[3] = s0 * aw + s1 * bw;
        return this.out;
    }

    @Override
    public SLerp clone() {
        SLerp copy = new SLerp();
        copy.content = this.content;
        return copy;
    }
}
