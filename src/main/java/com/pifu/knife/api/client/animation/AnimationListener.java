/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.api.client.animation;

import com.pifu.knife.api.client.animation.ObjectAnimationChannel;

public interface AnimationListener {
    public void update(float[] var1, boolean var2);

    public float[] initialValue();

    public ObjectAnimationChannel.ChannelType getType();
}

