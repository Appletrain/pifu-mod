/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.JsonDeserializationContext
 *  com.google.gson.JsonDeserializer
 *  com.google.gson.JsonElement
 *  com.google.gson.JsonObject
 *  com.google.gson.JsonParseException
 *  it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap
 *  net.minecraft.resources.ResourceLocation
 *  net.minecraft.util.GsonHelper
 */
package com.pifu.knife.client.resource.serialize;

import com.google.gson.JsonDeserializationContext;
import com.google.gson.JsonDeserializer;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParseException;
import com.pifu.knife.client.resource.pojo.animation.bedrock.SoundEffectKeyframes;
import it.unimi.dsi.fastutil.doubles.Double2ObjectRBTreeMap;
import java.lang.reflect.Type;
import java.util.Map;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.GsonHelper;

public class SoundEffectKeyframesSerializer
implements JsonDeserializer<SoundEffectKeyframes> {
    public SoundEffectKeyframes deserialize(JsonElement json, Type type, JsonDeserializationContext context) throws JsonParseException {
        Double2ObjectRBTreeMap keyframes = new Double2ObjectRBTreeMap();
        if (json.isJsonObject()) {
            JsonObject jsonObject = json.getAsJsonObject();
            for (Map.Entry entrySet : jsonObject.entrySet()) {
                double time = Double.parseDouble((String)entrySet.getKey());
                JsonElement value = (JsonElement)entrySet.getValue();
                if (!value.isJsonObject()) continue;
                String soundId = GsonHelper.getAsString((JsonObject)value.getAsJsonObject(), (String)"effect");
                keyframes.put(time, (Object)ResourceLocation.parse(soundId));
            }
            return new SoundEffectKeyframes((Double2ObjectRBTreeMap<ResourceLocation>)keyframes);
        }
        return new SoundEffectKeyframes((Double2ObjectRBTreeMap<ResourceLocation>)keyframes);
    }
}

