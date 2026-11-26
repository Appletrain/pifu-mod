/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  javax.annotation.Nullable
 *  org.joml.Vector3f
 */
package com.pifu.knife.client.model.listener.constraint;

import com.pifu.knife.api.client.animation.AnimationListener;
import com.pifu.knife.api.client.animation.AnimationListenerSupplier;
import com.pifu.knife.api.client.animation.ObjectAnimationChannel;
import com.pifu.knife.client.model.bedrock.BedrockPart;
import com.pifu.knife.client.model.listener.constraint.ConstraintRotateListener;
import com.pifu.knife.client.model.listener.constraint.ConstraintTranslateListener;
import com.pifu.knife.client.resource.pojo.model.BonesItem;
import org.joml.Vector3f;

public class ConstraintObject
implements AnimationListenerSupplier {
    public Vector3f translationConstraint = new Vector3f(0.0f, 0.0f, 0.0f);
    public Vector3f rotationConstraint = new Vector3f(0.0f, 0.0f, 0.0f);
    public BedrockPart node;
    public BonesItem bonesItem;

    @Override
    public AnimationListener supplyListeners(String nodeName, ObjectAnimationChannel.ChannelType type) {
        if (!nodeName.equals("constraint")) {
            return null;
        }
        if (type.equals((Object)ObjectAnimationChannel.ChannelType.ROTATION)) {
            return new ConstraintRotateListener(this);
        }
        if (type.equals((Object)ObjectAnimationChannel.ChannelType.TRANSLATION)) {
            return new ConstraintTranslateListener(this);
        }
        return null;
    }
}

