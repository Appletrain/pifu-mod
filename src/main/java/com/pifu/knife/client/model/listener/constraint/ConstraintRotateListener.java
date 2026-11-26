/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.client.model.listener.constraint;

import com.pifu.knife.api.client.animation.AnimationListener;
import com.pifu.knife.api.client.animation.ObjectAnimationChannel;
import com.pifu.knife.client.model.listener.constraint.ConstraintObject;
import com.pifu.knife.util.math.MathUtil;

public class ConstraintRotateListener
implements AnimationListener {
    private final ConstraintObject constraint;

    public ConstraintRotateListener(ConstraintObject constraint) {
        this.constraint = constraint;
    }

    @Override
    public void update(float[] values, boolean blend) {
        if (values.length == 4) {
            values = MathUtil.toEulerAngles(values);
        }
        if (blend) {
            this.constraint.rotationConstraint.set((float)Math.max((double)this.constraint.rotationConstraint.x(), MathUtil.toDegreePositive(values[0])), (float)Math.max((double)this.constraint.rotationConstraint.y(), MathUtil.toDegreePositive(values[1])), (float)Math.max((double)this.constraint.rotationConstraint.z(), MathUtil.toDegreePositive(values[2])));
        } else {
            this.constraint.rotationConstraint.set((float)MathUtil.toDegreePositive(values[0]), (float)MathUtil.toDegreePositive(values[1]), (float)MathUtil.toDegreePositive(values[2]));
        }
    }

    @Override
    public float[] initialValue() {
        return MathUtil.toQuaternion(this.constraint.node.xRot, this.constraint.node.yRot, this.constraint.node.zRot);
    }

    @Override
    public ObjectAnimationChannel.ChannelType getType() {
        return ObjectAnimationChannel.ChannelType.ROTATION;
    }
}

