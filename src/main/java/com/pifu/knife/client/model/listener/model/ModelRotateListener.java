package com.pifu.knife.client.model.listener.model;

import com.pifu.knife.api.client.animation.AnimationListener;
import com.pifu.knife.api.client.animation.ObjectAnimationChannel;
import com.pifu.knife.client.model.bedrock.ModelRendererWrapper;
import com.pifu.knife.util.math.MathUtil;

public class ModelRotateListener implements AnimationListener {
    private final ModelRendererWrapper rendererWrapper;
    private final float[] scratchA = new float[3];
    private final float[] scratchB = new float[3];

    public ModelRotateListener(ModelRendererWrapper rendererWrapper) {
        this.rendererWrapper = rendererWrapper;
    }

    @Override
    public void update(float[] values, boolean blend) {
        if (!blend) {
            // 非叠加轨道（static_idle / main）：若插值器直接输出四元数，直接写入避免无意义的 四元数→欧拉角→四元数 往返。
            if (values.length == 4) {
                this.rendererWrapper.getAdditionalQuaternion().set(values[0], values[1], values[2], values[3]);
                return;
            }
            MathUtil.toQuaternion(values[0], values[1], values[2], this.rendererWrapper.getAdditionalQuaternion());
            return;
        }
        float vx, vy, vz;
        if (values.length == 4) {
            MathUtil.toEulerAngles(values, this.scratchA);
            vx = this.scratchA[0];
            vy = this.scratchA[1];
            vz = this.scratchA[2];
        } else {
            vx = values[0];
            vy = values[1];
            vz = values[2];
        }
        MathUtil.toEulerAngles(this.rendererWrapper.getAdditionalQuaternion(), this.scratchB);
        MathUtil.toQuaternion(vx + this.scratchB[0], vy + this.scratchB[1], vz + this.scratchB[2],
                this.rendererWrapper.getAdditionalQuaternion());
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
