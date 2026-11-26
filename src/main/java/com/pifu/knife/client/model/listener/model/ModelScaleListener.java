/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.client.model.listener.model;

import com.pifu.knife.api.client.animation.AnimationListener;
import com.pifu.knife.api.client.animation.ObjectAnimationChannel;
import com.pifu.knife.client.model.bedrock.ModelRendererWrapper;

public class ModelScaleListener
implements AnimationListener {
    private final ModelRendererWrapper rendererWrapper;

    public ModelScaleListener(ModelRendererWrapper rendererWrapper) {
        this.rendererWrapper = rendererWrapper;
    }

    @Override
    public void update(float[] values, boolean blend) {
        if (blend) {
            this.rendererWrapper.setScaleX(this.rendererWrapper.getScaleX() * values[0]);
            this.rendererWrapper.setScaleY(this.rendererWrapper.getScaleY() * values[1]);
            this.rendererWrapper.setScaleZ(this.rendererWrapper.getScaleZ() * values[2]);
        } else {
            this.rendererWrapper.setScaleX(values[0]);
            this.rendererWrapper.setScaleY(values[1]);
            this.rendererWrapper.setScaleZ(values[2]);
        }
    }

    @Override
    public float[] initialValue() {
        return new float[]{1.0f, 1.0f, 1.0f};
    }

    @Override
    public ObjectAnimationChannel.ChannelType getType() {
        return ObjectAnimationChannel.ChannelType.SCALE;
    }
}

