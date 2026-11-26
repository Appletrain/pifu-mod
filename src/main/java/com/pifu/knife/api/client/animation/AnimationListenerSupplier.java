/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  javax.annotation.Nullable
 */
package com.pifu.knife.api.client.animation;

import com.pifu.knife.api.client.animation.AnimationListener;
import com.pifu.knife.api.client.animation.ObjectAnimationChannel;

public interface AnimationListenerSupplier {
    public AnimationListener supplyListeners(String var1, ObjectAnimationChannel.ChannelType var2);
}

