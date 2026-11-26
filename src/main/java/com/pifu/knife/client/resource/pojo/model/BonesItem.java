/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.annotations.SerializedName
 *  javax.annotation.Nullable
 */
package com.pifu.knife.client.resource.pojo.model;

import com.google.gson.annotations.SerializedName;
import com.pifu.knife.client.resource.pojo.model.CubesItem;
import java.util.List;

public class BonesItem {
    @SerializedName(value="cubes")
    private List<CubesItem> cubes;
    @SerializedName(value="name")
    private String name;
    @SerializedName(value="pivot")
    private List<Float> pivot;
    @SerializedName(value="rotation")
    private List<Float> rotation;
    @SerializedName(value="parent")
    private String parent;
    @SerializedName(value="mirror")
    private boolean mirror = false;

    public List<CubesItem> getCubes() {
        return this.cubes;
    }

    /** 模型烘焙完成后释放原始 Gson 方块树，降低客户端常驻堆内存。 */
    public void clearCubes() {
        this.cubes = null;
    }

    public String getName() {
        return this.name;
    }

    public List<Float> getPivot() {
        return this.pivot;
    }

    public List<Float> getRotation() {
        return this.rotation;
    }

    public String getParent() {
        return this.parent;
    }

    public boolean isMirror() {
        return this.mirror;
    }

    public String toString() {
        return "BonesItem{cubes = '" + this.cubes + "',name = '" + this.name + "',pivot = '" + this.pivot + "',rotation = '" + this.rotation + "',parent = '" + this.parent + "'}";
    }
}

