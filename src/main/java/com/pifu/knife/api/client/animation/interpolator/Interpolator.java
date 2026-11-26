/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.api.client.animation.interpolator;

import com.pifu.knife.api.client.animation.AnimationChannelContent;

public interface Interpolator
extends Cloneable {
    public void compile(AnimationChannelContent var1);

    public float[] interpolate(int var1, int var2, float var3);

    public Interpolator clone();
}

