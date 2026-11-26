/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.client.model.listener.model;

import com.pifu.knife.api.client.animation.AnimationListener;
import com.pifu.knife.api.client.animation.ObjectAnimationChannel;
import com.pifu.knife.client.model.bedrock.ModelRendererWrapper;
import com.pifu.knife.util.math.MathUtil;

public class ModelRotateListener
implements AnimationListener {
    private final ModelRendererWrapper rendererWrapper;

    public ModelRotateListener(ModelRendererWrapper rendererWrapper) {
        this.rendererWrapper = rendererWrapper;
    }

    @Override
    public void update(float[] values, boolean blend) {
        if (values.length == 4) {
            values = MathUtil.toEulerAngles(values);
        }
        if (blend) {
            float[] angles = MathUtil.toEulerAngles(this.rendererWrapper.getAdditionalQuaternion());
            values[0] = values[0] + angles[0];
            values[1] = values[1] + angles[1];
            values[2] = values[2] + angles[2];
        }
        MathUtil.toQuaternion(values[0], values[1], values[2], this.rendererWrapper.getAdditionalQuaternion());
    }

    @Override
    public float[] initialValue() {
        return MathUtil.toQuaternion(this.rendererWrapper.getRotateAngleX(), this.rendererWrapper.getRotateAngleY(), this.rendererWrapper.getRotateAngleZ());
    }

    @Override
    public ObjectAnimationChannel.ChannelType getType() {
        return ObjectAnimationChannel.ChannelType.ROTATION;
    }
}

