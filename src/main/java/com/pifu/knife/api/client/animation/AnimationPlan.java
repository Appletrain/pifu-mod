/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.api.client.animation;

import com.pifu.knife.api.client.animation.ObjectAnimation;

public class AnimationPlan {
    public String animationName;
    public ObjectAnimation.PlayType playType;
    public float transitionTimeS;

    public AnimationPlan(String animationName, ObjectAnimation.PlayType playType, float transitionTimeS) {
        this.animationName = animationName;
        this.playType = playType;
        this.transitionTimeS = transitionTimeS;
    }
}

