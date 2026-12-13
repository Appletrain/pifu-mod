/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.common.collect.Lists
 *  com.google.gson.Gson
 *  com.google.gson.GsonBuilder
 *  com.google.gson.JsonArray
 *  com.google.gson.JsonDeserializationContext
 *  com.google.gson.JsonDeserializer
 *  com.google.gson.JsonElement
 *  com.google.gson.JsonObject
 *  com.google.gson.JsonParseException
 *  com.google.gson.JsonPrimitive
 *  com.google.gson.annotations.Expose
 *  com.google.gson.annotations.SerializedName
 *  javax.annotation.Nullable
 */
package com.pifu.knife.client.resource.pojo.model;

import com.google.common.collect.Lists;
import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonArray;
import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.google.gson.JsonPrimitive;
import com.google.gson.annotations.Expose;
import com.google.gson.annotations.SerializedName;
import com.pifu.knife.client.resource.pojo.model.FaceUVsItem;
import java.lang.reflect.Type;
import java.util.List;

public class CubesItem {
    private List<Float> uv;
    private FaceUVsItem faceUv;
    private boolean mirror = false;
    private boolean hasMirror = false;
    @Expose
    @SerializedName(value="inflate")
    private float inflate;
    @Expose
    @SerializedName(value="size")
    private List<Float> size;
    @Expose
    @SerializedName(value="origin")
    private List<Float> origin;
    @Expose
    @SerializedName(value="rotation")
    private List<Float> rotation;
    @Expose
    @SerializedName(value="pivot")
    private List<Float> pivot;

    public List<Float> getUv() {
        return this.uv;
    }

    public FaceUVsItem getFaceUv() {
        return this.faceUv;
    }

    public boolean isMirror() {
        return this.mirror;
    }

    public void setMirror(boolean mirror) {
        this.mirror = mirror;
    }

    public boolean isHasMirror() {
        return this.hasMirror;
    }

    public float getInflate() {
        return this.inflate;
    }

    public List<Float> getSize() {
        return this.size;
    }

    public List<Float> getOrigin() {
        return this.origin;
    }

    public List<Float> getRotation() {
        return this.rotation;
    }

    public List<Float> getPivot() {
        return this.pivot;
    }

    public static class Deserializer
    implements JsonDeserializer<CubesItem> {
        public CubesItem deserialize(JsonElement json, Type type, JsonDeserializationContext context) throws JsonParseException {
            // 源 Mod 的 bedrock 方块 UV 有两种写法：数组（box UV）与对象（逐面 UV）。
            // 旧实现直接 fromJson 才判断类型，遇到逐面 UV 时 List<Float> uv 会先抛
            // JsonSyntaxException（Expected BEGIN_ARRAY but was BEGIN_OBJECT），
            // 逐面 UV 的模型因此整份加载失败。这里先把非数组 uv 摘掉再解析，随后单独转成 FaceUVsItem。
            JsonElement parseSource = json;
            if (json.isJsonObject()) {
                JsonElement rawUv = json.getAsJsonObject().get("uv");
                if (rawUv != null && !rawUv.isJsonArray()) {
                    JsonObject stripped = json.getAsJsonObject().deepCopy();
                    stripped.remove("uv");
                    parseSource = stripped;
                }
            }
            CubesItem cube = (CubesItem)new GsonBuilder().excludeFieldsWithoutExposeAnnotation().create().fromJson(parseSource, CubesItem.class);
            if (json.isJsonObject()) {
                JsonPrimitive primitive;
                JsonElement mirrorElement;
                JsonObject obj = json.getAsJsonObject();
                JsonElement uvElement = obj.get("uv");
                if (uvElement.isJsonArray()) {
                    cube.uv = Lists.newArrayList();
                    JsonArray array = uvElement.getAsJsonArray();
                    for (int i = 0; i < array.size(); ++i) {
                        cube.uv.add(Float.valueOf(array.get(i).getAsFloat()));
                    }
                }
                if (uvElement.isJsonObject()) {
                    cube.faceUv = (FaceUVsItem)new Gson().fromJson(uvElement, FaceUVsItem.class);
                }
                if ((mirrorElement = obj.get("mirror")) != null && mirrorElement.isJsonPrimitive() && (primitive = mirrorElement.getAsJsonPrimitive()).isBoolean()) {
                    cube.mirror = primitive.getAsBoolean();
                    cube.hasMirror = true;
                }
            }
            return cube;
        }
    }
}

