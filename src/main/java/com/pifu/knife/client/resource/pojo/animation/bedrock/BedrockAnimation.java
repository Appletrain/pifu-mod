/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.annotations.SerializedName
 *  javax.annotation.Nullable
 */
package com.pifu.knife.client.resource.pojo.animation.bedrock;

import com.google.gson.annotations.SerializedName;
import com.pifu.knife.client.resource.pojo.animation.bedrock.AnimationBone;
import com.pifu.knife.client.resource.pojo.animation.bedrock.SoundEffectKeyframes;
import java.util.Map;

public class BedrockAnimation {
    @SerializedName(value="loop")
    private boolean loop;
    @SerializedName(value="animation_length")
    private double animationLength;
    @SerializedName(value="bones")
    private Map<String, AnimationBone> bones;
    @SerializedName(value="sound_effects")
    private SoundEffectKeyframes soundEffects;

    public boolean isLoop() {
        return this.loop;
    }

    public double getAnimationLength() {
        return this.animationLength;
    }

    public Map<String, AnimationBone> getBones() {
        return this.bones;
    }

    public SoundEffectKeyframes getSoundEffects() {
        return this.soundEffects;
    }
}

