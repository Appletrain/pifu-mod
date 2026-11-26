package com.pifu.knife.api.client.animation.interpolator;

import com.pifu.knife.api.client.animation.AnimationChannelContent;

public class Linear implements Interpolator {
    private AnimationChannelContent content;
    private final float[] out = new float[3];

    @Override
    public void compile(AnimationChannelContent content) {
        this.content = content;
    }

    @Override
    public float[] interpolate(int indexFrom, int indexTo, float alpha) {
        float[] fromArr = this.content.values[indexFrom];
        int offset = fromArr.length == 6 ? 3 : 0;
        if (indexFrom == indexTo) {
            this.out[0] = fromArr[offset];
            this.out[1] = fromArr[1 + offset];
            this.out[2] = fromArr[2 + offset];
        } else {
            float[] toArr = this.content.values[indexTo];
            float inv = 1.0f - alpha;
            this.out[0] = fromArr[offset] * inv + toArr[0] * alpha;
            this.out[1] = fromArr[1 + offset] * inv + toArr[1] * alpha;
            this.out[2] = fromArr[2 + offset] * inv + toArr[2] * alpha;
        }
        return this.out;
    }

    @Override
    public Linear clone() {
        Linear copy = new Linear();
        copy.content = this.content;
        return copy;
    }
}
