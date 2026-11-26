/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.annotations.SerializedName
 */
package com.pifu.knife.client.resource.pojo.model;

import com.google.gson.annotations.SerializedName;

public class FaceItem {
    public static final FaceItem EMPTY = FaceItem.empty();
    @SerializedName(value="uv")
    private float[] uv;
    @SerializedName(value="uv_size")
    private float[] uvSize;

    public static FaceItem single16X() {
        FaceItem face = new FaceItem();
        face.uv = new float[]{0.0f, 0.0f};
        face.uvSize = new float[]{16.0f, 16.0f};
        return face;
    }

    private static FaceItem empty() {
        FaceItem face = new FaceItem();
        face.uv = new float[]{0.0f, 0.0f};
        face.uvSize = new float[]{0.0f, 0.0f};
        return face;
    }

    public float[] getUv() {
        return this.uv;
    }

    public float[] getUvSize() {
        return this.uvSize;
    }
}

