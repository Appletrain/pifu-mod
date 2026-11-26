/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.api.client.animation;

import java.util.Arrays;

public class AnimationChannelContent {
    public float[] keyframeTimeS;
    public float[][] values;
    public LerpMode[] lerpModes;

    public AnimationChannelContent() {
    }

    public AnimationChannelContent(AnimationChannelContent source) {
        if (source.keyframeTimeS != null) {
            this.keyframeTimeS = Arrays.copyOf(source.keyframeTimeS, source.keyframeTimeS.length);
        }
        if (source.values != null) {
            this.values = (float[][])Arrays.stream(source.values).map(values -> Arrays.copyOf(values, ((float[])values).length)).toArray(x$0 -> new float[x$0][]);
        }
        if (source.lerpModes != null) {
            this.lerpModes = Arrays.copyOf(source.lerpModes, source.lerpModes.length);
        }
    }

    public static enum LerpMode {
        LINEAR,
        SPHERICAL_LINEAR,
        CATMULLROM,
        SPHERICAL_SQUAD;

    }
}

