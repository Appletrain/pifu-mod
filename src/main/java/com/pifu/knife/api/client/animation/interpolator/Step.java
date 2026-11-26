/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.api.client.animation.interpolator;

import com.pifu.knife.api.client.animation.AnimationChannelContent;
import com.pifu.knife.api.client.animation.interpolator.Interpolator;
import java.util.Arrays;

public class Step
implements Interpolator {
    private AnimationChannelContent content;

    @Override
    public void compile(AnimationChannelContent content) {
        this.content = content;
    }

    @Override
    public float[] interpolate(int indexFrom, int indexTo, float alpha) {
        float[] result;
        int offset;
        switch (this.content.values[indexFrom].length) {
            case 8: {
                offset = 4;
                break;
            }
            case 6: {
                offset = 3;
                break;
            }
            default: {
                offset = 0;
            }
        }
        if (alpha < 1.0f || indexFrom == indexTo) {
            result = Arrays.copyOfRange(this.content.values[indexFrom], offset, this.content.values[indexFrom].length);
        } else {
            int length = this.content.values[indexTo].length;
            length = switch (length) {
                case 8 -> 4;
                case 6 -> 3;
                default -> length;
            };
            result = Arrays.copyOfRange(this.content.values[indexTo], 0, length);
        }
        return result;
    }

    @Override
    public Step clone() {
        try {
            Step step = (Step)super.clone();
            step.content = this.content;
            return step;
        }
        catch (CloneNotSupportedException e) {
            e.printStackTrace();
            throw new RuntimeException(e);
        }
    }
}

