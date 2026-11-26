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
import com.pifu.knife.client.resource.pojo.model.Description;
import java.util.List;

public class GeometryModelNew {
    @SerializedName(value="description")
    private Description description;
    @SerializedName(value="bones")
    private List<BonesItem> bones;

    public Description getDescription() {
        return this.description;
    }

    public List<BonesItem> getBones() {
        return this.bones;
    }

    public GeometryModelNew deco() {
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

