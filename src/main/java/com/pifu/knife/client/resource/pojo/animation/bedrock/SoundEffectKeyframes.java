/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap
 *  net.minecraft.resources.ResourceLocation
 */
package com.pifu.knife.client.resource.pojo.animation.bedrock;

import it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap;
import net.minecraft.resources.ResourceLocation;

public class SoundEffectKeyframes {
    private final Double2ObjectRBTreeMap<ResourceLocation> keyframes;

    public SoundEffectKeyframes(Double2ObjectRBTreeMap<ResourceLocation> keyframes) {
        this.keyframes = keyframes;
    }

    public Double2ObjectRBTreeMap<ResourceLocation> getKeyframes() {
        return this.keyframes;
    }
}

