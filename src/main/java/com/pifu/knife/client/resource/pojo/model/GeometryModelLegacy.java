/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.annotations.SerializedName
 *  javax.annotation.Nullable
 */
package com.pifu.knife.client.resource.pojo.model;

import com.google.gson.annotations.SerializedName;
import com.pifu.knife.client.resource.pojo.model.BonesItem;
import java.util.List;

public class GeometryModelLegacy {
    @SerializedName(value="bones")
    private List<BonesItem> bones;
    @SerializedName(value="textureheight")
    private int textureHeight;
    @SerializedName(value="texturewidth")
    private int textureWidth;
    @SerializedName(value="visible_bounds_height")
    private float visibleBoundsHeight;
    @SerializedName(value="visible_bounds_width")
    private float visibleBoundsWidth;
    @SerializedName(value="visible_bounds_offset")
    private List<Float> visibleBoundsOffset;

    public List<BonesItem> getBones() {
        return this.bones;
    }

    public int getTextureHeight() {
        return this.textureHeight;
    }

    public int getTextureWidth() {
        return this.textureWidth;
    }

    public float getVisibleBoundsHeight() {
        return this.visibleBoundsHeight;
    }

    public float getVisibleBoundsWidth() {
        return this.visibleBoundsWidth;
    }

    public List<Float> getVisibleBoundsOffset() {
        return this.visibleBoundsOffset;
    }

    public GeometryModelLegacy deco() {
        if (this.bones != null) {
            this.bones.forEach(bonesItem -> {
                if (bonesItem.getCubes() != null) {
                    bonesItem.getCubes().forEach(cubesItem -> {
                        if (!cubesItem.isHasMirror()) {
                            cubesItem.setMirror(bonesItem.isMirror());
                        }
                    });
                }
            });
        }
        return this;
    }
}

