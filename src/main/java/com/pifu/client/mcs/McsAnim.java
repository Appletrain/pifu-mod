package com.pifu.client.mcs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.TreeMap;

/**
 * Bedrock 1.8.0 动画解析（{@code animations/*.animation.json}）。
 *
 * <p>只实现 MCS 刀包实际用到的子集：每个骨骼的 {@code rotation} / {@code position} / {@code scale}，
 * 取值可以是常量三元组，也可以是以秒为键的关键帧表（线性插值）。作者数值一个不改。</p>
 */
public final class McsAnim {

    /** 一条通道：常量或关键帧。 */
    public static final class Channel {

        private final float[] constant;
        private final TreeMap<Float, float[]> frames;

        private Channel(float[] constant, TreeMap<Float, float[]> frames) {
            this.constant = constant;
            this.frames = frames;
        }

        static Channel of(JsonElement element) {
            if (element == null) {
                return null;
            }
            if (element.isJsonArray()) {
                return new Channel(vector(element.getAsJsonArray()), null);
            }
            if (!element.isJsonObject()) {
                return null;
            }
            TreeMap<Float, float[]> frames = new TreeMap<>();
            for (Map.Entry<String, JsonElement> entry : element.getAsJsonObject().entrySet()) {
                float time;
                try {
                    time = Float.parseFloat(entry.getKey());
                } catch (NumberFormatException notATime) {
                    continue;
                }
                JsonElement value = entry.getValue();
                if (value.isJsonObject()) {
                    // {"pre":[...],"post":[...],"lerp_mode":"catmullrom"} —— 取 post 帧
                    JsonObject object = value.getAsJsonObject();
                    value = object.has("post") ? object.get("post") : object.get("pre");
                }
                if (value != null && value.isJsonArray()) {
                    frames.put(time, vector(value.getAsJsonArray()));
                }
            }
            return frames.isEmpty() ? null : new Channel(null, frames);
        }

        boolean isEmpty() {
            return this.constant == null && (this.frames == null || this.frames.isEmpty());
        }

        /** 采样；没有关键帧时返回常量，超过末帧时保持末帧值（bedrock hold_on_last_frame 的行为）。 */
        float[] at(float time) {
            if (this.constant != null) {
                return this.constant;
            }
            if (this.frames == null || this.frames.isEmpty()) {
                return new float[] {0.0F, 0.0F, 0.0F};
            }
            Map.Entry<Float, float[]> before = this.frames.floorEntry(time);
            Map.Entry<Float, float[]> after = this.frames.ceilingEntry(time);
            if (before == null) {
                return after.getValue();
            }
            if (after == null || before.getKey().equals(after.getKey())) {
                return before.getValue();
            }
            float span = after.getKey() - before.getKey();
            float progress = span <= 0.0F ? 0.0F : (time - before.getKey()) / span;
            return lerp(before.getValue(), after.getValue(), progress);
        }

        private static float[] lerp(float[] a, float[] b, float t) {
            return new float[] {
                a[0] + (b[0] - a[0]) * t,
                a[1] + (b[1] - a[1]) * t,
                a[2] + (b[2] - a[2]) * t,
            };
        }

        private static float[] vector(JsonArray array) {
            float[] out = new float[] {0.0F, 0.0F, 0.0F};
            for (int i = 0; i < 3 && i < array.size(); i++) {
                out[i] = array.get(i).getAsFloat();
            }
            return out;
        }
    }

    /** 一根骨骼在这段动画里的三条通道（缺省表示不动）。 */
    public record BoneMotion(Channel rotation, Channel position, Channel scale) {
    }

    /** 一段动画。 */
    public record Clip(String name, float length, boolean loop, Map<String, BoneMotion> bones) {

        /** 采样时间按循环/保持末帧处理。 */
        public float wrap(float time) {
            if (this.length <= 0.0F) {
                return 0.0F;
            }
            if (this.loop) {
                float wrapped = time % this.length;
                return wrapped < 0.0F ? wrapped + this.length : wrapped;
            }
            return Math.max(0.0F, Math.min(this.length, time));
        }
    }

    private McsAnim() {
    }

    public static Map<String, Clip> parse(JsonObject root) {
        Map<String, Clip> clips = new LinkedHashMap<>();
        if (root == null || !root.has("animations") || !root.get("animations").isJsonObject()) {
            return clips;
        }
        for (Map.Entry<String, JsonElement> entry : root.getAsJsonObject("animations").entrySet()) {
            if (!entry.getValue().isJsonObject()) {
                continue;
            }
            JsonObject animation = entry.getValue().getAsJsonObject();
            float length = animation.has("animation_length") ? animation.get("animation_length").getAsFloat() : 0.0F;
            JsonElement loopElement = animation.get("loop");
            boolean loop = loopElement != null && loopElement.isJsonPrimitive()
                    && ("true".equals(loopElement.getAsString()) || loopElement.getAsBoolean());
            Map<String, BoneMotion> bones = new HashMap<>();
            if (animation.has("bones") && animation.get("bones").isJsonObject()) {
                for (Map.Entry<String, JsonElement> boneEntry : animation.getAsJsonObject("bones").entrySet()) {
                    if (!boneEntry.getValue().isJsonObject()) {
                        continue;
                    }
                    JsonObject bone = boneEntry.getValue().getAsJsonObject();
                    bones.put(boneEntry.getKey(), new BoneMotion(
                            Channel.of(bone.get("rotation")),
                            Channel.of(bone.get("position")),
                            Channel.of(bone.get("scale"))));
                }
            }
            clips.put(entry.getKey(), new Clip(entry.getKey(), length, loop, bones));
        }
        return clips;
    }
}
