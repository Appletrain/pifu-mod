/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.annotations.SerializedName
 */
package com.pifu.knife.client.resource.pojo.animation.bedrock;

import com.google.gson.annotations.SerializedName;
import com.pifu.knife.client.resource.pojo.animation.bedrock.BedrockAnimation;
import java.util.Map;

public class BedrockAnimationFile {
    @SerializedName(value="version")
    private String version;
    @SerializedName(value="animations")
    private Map<String, BedrockAnimation> animations;

    public String getVersion() {
        return this.version;
    }

    public Map<String, BedrockAnimation> getAnimations() {
        return this.animations;
    }
}

