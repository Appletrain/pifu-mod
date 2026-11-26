/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.JsonArray
 *  com.google.gson.JsonElement
 *  com.google.gson.JsonObject
 *  org.joml.Matrix4f
 *  org.joml.Matrix4fc
 *  org.joml.Vector3f
 *  org.joml.Vector3fc
 */
package com.pifu.client.tacz;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class UspRig {
    private static final float DEG = (float)Math.PI / 180;
    private final List<Bone> bones;
    private final Map<String, Integer> indices = new HashMap<String, Integer>();
    private final Map<String, Clip> clips = new LinkedHashMap<String, Clip>();
    private final Vector3f itemGrip;
    private final Set<String> hiddenBones = new HashSet<String>();

    public UspRig(JsonObject data) {
        Vector3f vector3f = this.itemGrip = data.has("item_grip") ? UspRig.vector(data.get("item_grip"), 0.0f) : null;
        if (data.has("hidden_bones")) {
            for (JsonElement bone : data.getAsJsonArray("hidden_bones")) {
                this.hiddenBones.add(bone.getAsString());
            }
        }
        ArrayList<Bone> parsed = new ArrayList<Bone>();
        for (JsonElement element : data.getAsJsonArray("bones")) {
            JsonObject b = element.getAsJsonObject();
            String name = b.get("name").getAsString();
            this.indices.put(name, parsed.size());
            ArrayList<Face> faces = new ArrayList<Face>();
            for (JsonElement q : b.getAsJsonArray("quads")) {
                JsonObject face = q.getAsJsonObject();
                float[][] vertices = new float[4][5];
                for (int i = 0; i < 4; ++i) {
                    for (int c = 0; c < 5; ++c) {
                        vertices[i][c] = face.getAsJsonArray("vertices").get(i).getAsJsonArray().get(c).getAsFloat();
                    }
                }
                faces.add(new Face(vertices, UspRig.vector(face.get("normal"), 0.0f)));
            }
            parsed.add(new Bone(name, b.has("parent") ? b.get("parent").getAsString() : null, UspRig.vector(b.get("pivot"), 0.0f), UspRig.vector(b.get("rotation"), 0.0f), b.get("material").getAsInt(), List.copyOf(faces)));
        }
        this.bones = List.copyOf(parsed);
        for (Map.Entry entry : data.getAsJsonObject("animations").entrySet()) {
            JsonObject clip = ((JsonElement)entry.getValue()).getAsJsonObject();
            HashMap<String, Map<String, Track>> tracks = new HashMap<String, Map<String, Track>>();
            for (Map.Entry bone : clip.getAsJsonObject("bones").entrySet()) {
                HashMap<String, Track> channels = new HashMap<String, Track>();
                for (Map.Entry channel : ((JsonElement)bone.getValue()).getAsJsonObject().entrySet()) {
                    channels.put((String)channel.getKey(), new Track((JsonElement)channel.getValue()));
                }
                tracks.put((String)bone.getKey(), channels);
            }
            this.clips.put((String)entry.getKey(), new Clip(clip.get("animation_length").getAsFloat(), tracks));
        }
        for (Bone bone : this.bones) {
            if (bone.parent == null || this.indices.containsKey(bone.parent)) continue;
            throw new IllegalArgumentException("Missing USP parent: " + bone.parent);
        }
    }

    public List<Bone> bones() {
        return this.bones;
    }

    public float duration(String clip) {
        return this.clips.get((Object)clip).length;
    }

    public int index(String name) {
        return this.indices.getOrDefault(name, -1);
    }

    public Vector3f channel(String clip, String bone, String channel, float seconds, float fallback) {
        Clip animation = this.clips.get(clip);
        Map<String, Track> channels = animation == null ? null : animation.tracks.get(bone);
        Track track = channels == null ? null : channels.get(channel);
        return track == null ? new Vector3f(fallback) : track.sample(seconds);
    }

    private Vector3f layered(String action, String movement, String bone, String channel, float seconds, float movementSeconds, float fallback) {
        String clip = "static_idle";
        if (this.clips.containsKey(action) && this.clips.get((Object)action).tracks.getOrDefault(bone, Map.of()).containsKey(channel)) {
            clip = action;
        }
        if (this.clips.containsKey(movement) && this.clips.get((Object)movement).tracks.getOrDefault(bone, Map.of()).containsKey(channel)) {
            return this.channel(movement, bone, channel, movementSeconds, fallback);
        }
        return this.channel(clip, bone, channel, seconds, fallback);
    }

    public Matrix4f[] pose(String action, float seconds, String movement, float movementSeconds) {
        Matrix4f[] result = new Matrix4f[this.bones.size()];
        boolean[] visiting = new boolean[this.bones.size()];
        for (int i = 0; i < this.bones.size(); ++i) {
            this.evaluate(i, result, visiting, action, seconds, movement, movementSeconds);
        }
        return result;
    }

    public Matrix4f[] localPose(String action, float seconds, String movement, float movementSeconds) {
        Matrix4f[] result = new Matrix4f[this.bones.size()];
        for (int i = 0; i < this.bones.size(); ++i) {
            Bone bone = this.bones.get(i);
            int parent = this.index(bone.parent);
            Vector3f pivot = new Vector3f((Vector3fc)bone.pivot);
            if (parent >= 0) {
                pivot.sub((Vector3fc)this.bones.get((int)parent).pivot);
            }
            Vector3f position = this.layered(action, movement, bone.name, "position", seconds, movementSeconds, 0.0f);
            Vector3f rotation = this.layered(action, movement, bone.name, "rotation", seconds, movementSeconds, 0.0f);
            Vector3f scale = this.layered(action, movement, bone.name, "scale", seconds, movementSeconds, 1.0f);
            result[i] = new Matrix4f().translate(pivot.x + position.x, -pivot.y - position.y, pivot.z + position.z).rotateZYX(bone.rotation.z * ((float)Math.PI / 180), bone.rotation.y * ((float)Math.PI / 180), bone.rotation.x * ((float)Math.PI / 180)).rotateZYX(rotation.z * ((float)Math.PI / 180), rotation.y * ((float)Math.PI / 180), rotation.x * ((float)Math.PI / 180)).scale((Vector3fc)scale);
        }
        return result;
    }

    private Matrix4f evaluate(int i, Matrix4f[] pose, boolean[] visiting, String action, float seconds, String movement, float movementSeconds) {
        if (pose[i] != null) {
            return pose[i];
        }
        if (visiting[i]) {
            throw new IllegalArgumentException("Cyclic USP rig");
        }
        visiting[i] = true;
        Bone bone = this.bones.get(i);
        int parent = this.index(bone.parent);
        Matrix4f matrix = parent < 0 ? new Matrix4f() : new Matrix4f((Matrix4fc)this.evaluate(parent, pose, visiting, action, seconds, movement, movementSeconds));
        Vector3f pivot = new Vector3f((Vector3fc)bone.pivot);
        if (parent >= 0) {
            pivot.sub((Vector3fc)this.bones.get((int)parent).pivot);
        }
        Vector3f position = this.layered(action, movement, bone.name, "position", seconds, movementSeconds, 0.0f);
        Vector3f rotation = this.layered(action, movement, bone.name, "rotation", seconds, movementSeconds, 0.0f);
        Vector3f scale = this.layered(action, movement, bone.name, "scale", seconds, movementSeconds, 1.0f);
        matrix.translate(pivot.x + position.x, -pivot.y - position.y, pivot.z + position.z).rotateZYX(bone.rotation.z * ((float)Math.PI / 180), bone.rotation.y * ((float)Math.PI / 180), bone.rotation.x * ((float)Math.PI / 180)).rotateZYX(rotation.z * ((float)Math.PI / 180), rotation.y * ((float)Math.PI / 180), rotation.x * ((float)Math.PI / 180)).scale((Vector3fc)scale);
        visiting[i] = false;
        pose[i] = matrix;
        return pose[i];
    }

    public static Matrix4f itemBasis() {
        return new Matrix4f().translate(5.8075f, 4.18f, 8.006444f).rotateY(-1.5707964f).scale(-0.72f, -0.72f, 0.72f);
    }

    public Matrix4f displayBasis() {
        if (this.itemGrip == null) {
            return UspRig.itemBasis();
        }
        Matrix4f basis = new Matrix4f().rotateY(-1.5707964f).scale(-0.72f, -0.72f, 0.72f);
        Vector3f grip = basis.transformPosition(new Vector3f(this.itemGrip.x, -this.itemGrip.y, this.itemGrip.z));
        return new Matrix4f().translate(3.85f - grip.x, 7.6f - grip.y, 8.0f - grip.z).mul((Matrix4fc)basis);
    }

    public boolean visible(Bone bone) {
        return UspRig.visible(bone.name) && !this.hiddenBones.contains(bone.name);
    }

    public Matrix4f firstPersonBasis() {
        Bone camera = this.bones.get(this.index("idle_view"));
        return new Matrix4f().rotateZ((float)Math.PI).rotateX(-camera.rotation.x * ((float)Math.PI / 180)).rotateY(-camera.rotation.y * ((float)Math.PI / 180)).rotateZ(-camera.rotation.z * ((float)Math.PI / 180)).translate(-camera.pivot.x, camera.pivot.y, -camera.pivot.z);
    }

    public static boolean visible(String name) {
        return !name.equals("righthand_pos") && !name.equals("lefthand_pos") && !name.equals("bullet") && !name.startsWith("handguard_tactical");
    }

    private static Vector3f vector(JsonElement value, float fallback) {
        if (value == null) {
            return new Vector3f(fallback);
        }
        if (value.isJsonPrimitive()) {
            return new Vector3f(value.getAsFloat());
        }
        JsonArray array = value.getAsJsonArray();
        return new Vector3f(array.get(0).getAsFloat(), array.get(1).getAsFloat(), array.get(2).getAsFloat());
    }

    public record Face(float[][] vertices, Vector3f normal) {
    }

    public record Bone(String name, String parent, Vector3f pivot, Vector3f rotation, int material, List<Face> faces) {
    }

    public static final class Track {
        private final List<Key> keys = new ArrayList<Key>();

        public Track(JsonElement value) {
            if (!value.isJsonObject()) {
                Vector3f constant = UspRig.vector(value, 0.0f);
                this.keys.add(new Key(0.0f, constant, constant, false));
            } else {
                for (Map.Entry entry : value.getAsJsonObject().entrySet()) {
                    JsonElement post;
                    JsonElement v = (JsonElement)entry.getValue();
                    boolean smooth = v.isJsonObject() && v.getAsJsonObject().has("lerp_mode") && v.getAsJsonObject().get("lerp_mode").getAsString().equals("catmullrom");
                    JsonElement pre = v.isJsonObject() ? v.getAsJsonObject().get("pre") : v;
                    JsonElement jsonElement = post = v.isJsonObject() ? v.getAsJsonObject().get("post") : v;
                    if (post == null) {
                        post = pre;
                    }
                    if (pre == null) {
                        pre = post;
                    }
                    this.keys.add(new Key(Float.parseFloat((String)entry.getKey()), UspRig.vector(pre, 0.0f), UspRig.vector(post, 0.0f), smooth));
                }
                this.keys.sort(Comparator.comparingDouble(Key::time));
            }
            if (this.keys.isEmpty()) {
                throw new IllegalArgumentException("Empty USP animation track");
            }
        }

        public Vector3f sample(float seconds) {
            if (seconds <= this.keys.getFirst().time) {
                return new Vector3f((Vector3fc)this.keys.getFirst().post);
            }
            for (int i = 1; i < this.keys.size(); ++i) {
                Key b = this.keys.get(i);
                Key a = this.keys.get(i - 1);
                if (seconds > b.time) continue;
                if (seconds == b.time) {
                    return new Vector3f((Vector3fc)b.post);
                }
                float t = (seconds - a.time) / (b.time - a.time);
                if (!a.smooth && !b.smooth) {
                    return new Vector3f((Vector3fc)a.post).lerp((Vector3fc)b.pre, t);
                }
                Vector3f p0 = this.keys.get((int)Math.max((int)0, (int)(i - 2))).post;
                Vector3f p3 = this.keys.get((int)Math.min((int)(this.keys.size() - 1), (int)(i + 1))).pre;
                Vector3f result = new Vector3f();
                for (int axis = 0; axis < 3; ++axis) {
                    float v0 = p0.get(axis);
                    float v1 = a.post.get(axis);
                    float v2 = b.pre.get(axis);
                    float v3 = p3.get(axis);
                    result.setComponent(axis, 0.5f * (2.0f * v1 + (-v0 + v2) * t + (2.0f * v0 - 5.0f * v1 + 4.0f * v2 - v3) * t * t + (-v0 + 3.0f * v1 - 3.0f * v2 + v3) * t * t * t));
                }
                return result;
            }
            return new Vector3f((Vector3fc)this.keys.getLast().post);
        }
    }

    private record Clip(float length, Map<String, Map<String, Track>> tracks) {
    }

    private record Key(float time, Vector3f pre, Vector3f post, boolean smooth) {
    }
}

