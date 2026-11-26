/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.annotations.SerializedName
 */
package com.pifu.knife.client.resource.pojo.animation.bedrock;

import com.google.gson.annotations.SerializedName;
import com.pifu.knife.client.resource.pojo.animation.bedrock.AnimationKeyframes;

public class AnimationBone {
    @SerializedName(value="position")
    private AnimationKeyframes position;
    @SerializedName(value="rotation")
    private AnimationKeyframes rotation;
    @SerializedName(value="scale")
    private AnimationKeyframes scale;

    public AnimationKeyframes getPosition() {
        return this.position;
    }

    public AnimationKeyframes getRotation() {
        return this.rotation;
    }

    public AnimationKeyframes getScale() {
        return this.scale;
    }
}

