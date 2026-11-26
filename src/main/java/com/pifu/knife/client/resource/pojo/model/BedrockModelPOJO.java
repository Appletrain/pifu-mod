/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.annotations.SerializedName
 *  javax.annotation.Nullable
 */
package com.pifu.knife.client.resource.pojo.model;

import com.google.gson.annotations.SerializedName;
import com.pifu.knife.client.resource.pojo.model.GeometryModelLegacy;
import com.pifu.knife.client.resource.pojo.model.GeometryModelNew;
import java.util.List;

public class BedrockModelPOJO {
    @SerializedName(value="format_version")
    private String formatVersion;
    @SerializedName(value="geometry.model")
    private GeometryModelLegacy geometryModelLegacy;
    @SerializedName(value="minecraft:geometry")
    private List<GeometryModelNew> geometryModelNew;

    public String getFormatVersion() {
        return this.formatVersion;
    }

    public GeometryModelLegacy getGeometryModelLegacy() {
        return this.geometryModelLegacy;
    }

    public GeometryModelNew getGeometryModelNew() {
        if (this.geometryModelNew == null) {
            return null;
        }
        return this.geometryModelNew.get(0);
    }
}

