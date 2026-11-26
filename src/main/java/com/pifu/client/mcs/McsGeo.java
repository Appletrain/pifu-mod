package com.pifu.client.mcs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Bedrock 1.12.0 几何（TaCZ / MCS 刀包的 {@code geo_models/gun/*.json}）解析器。
 *
 * <p><b>为什么不转换成 Java 元素</b>：作者模型带 65 根骨骼 + 500 多个 cube，动画是按骨骼
 * 打关键帧的。离线烘焙成静态元素会丢掉动画，所以这里把作者的文件<b>逐字节原样</b>放在
 * {@code assets/pifu/bedrock/geo/} 下，运行时现算每个 cube 的四边形。</p>
 *
 * <p>四边形几何沿用本项目的 {@link com.pifu.client.model.PifuQuadMath}（在 1.21.1 真机验证过的
 * 顶点顺序/UV 角映射），只是把 cube 的 from/to 从"元素"换成 bedrock 的 origin/size，
 * 再乘上骨骼世界矩阵。</p>
 */
public final class McsGeo {

    /** 一个面：{@code key} 是 north/south/west/east/up/down，uv 为贴图像素坐标（16 空间由调用方换算）。 */
    public record Face(String key, float u1, float v1, float u2, float v2) {
    }

    /** 一个 cube。{@code from}/{@code to} 是模型单位（16 = 1 格），{@code rot}/{@code pivot} 可为 null。 */
    public record Cube(float[] from, float[] to, float[] rot, float[] pivot, List<Face> faces) {
    }

    /** 一根骨骼。{@code rot} 是骨骼自身的静止旋转（度），可为 null。 */
    public record Bone(String name, String parent, float[] pivot, float[] rot, List<Cube> cubes) {
    }

    private final float texWidth;
    private final float texHeight;
    private final Map<String, Bone> bones;
    private final List<Bone> order;
    /** 真正要画的骨骼（刀身子树；手/臂骨骼只用来算矩阵，不参与绘制）。 */
    private final List<Bone> drawn;

    private McsGeo(float texWidth, float texHeight, Map<String, Bone> bones, List<Bone> order, List<Bone> drawn) {
        this.texWidth = texWidth;
        this.texHeight = texHeight;
        this.bones = bones;
        this.order = order;
        this.drawn = drawn;
    }

    public float texWidth() {
        return texWidth;
    }

    public float texHeight() {
        return texHeight;
    }

    public Map<String, Bone> bones() {
        return bones;
    }

    /** 父骨骼一定排在子骨骼前面，可直接顺序算世界矩阵。 */
    public List<Bone> order() {
        return order;
    }

    public List<Bone> drawn() {
        return drawn;
    }

    /** 贴图像素 → 16 空间（{@code PifuQuadMath} 的 UV 约定）。 */
    public float toUv(float pixel, boolean horizontal) {
        float size = horizontal ? texWidth : texHeight;
        return size <= 0.0F ? pixel : pixel / size * 16.0F;
    }

    public static McsGeo parse(JsonObject root) {
        JsonObject geometry = null;
        JsonElement geometryElement = root.has("minecraft:geometry") ? root.get("minecraft:geometry")
                : root.has("geometry") ? root.get("geometry") : null;
        if (geometryElement != null) {
            // bedrock 1.12 的 minecraft:geometry 是**数组**（一个文件可含多个几何），
            // 直接 getAsJsonObject() 会抛 ClassCastException —— 之前 14 把刀全都因此拿不到几何。
            if (geometryElement.isJsonArray()) {
                JsonArray array = geometryElement.getAsJsonArray();
                if (!array.isEmpty() && array.get(0).isJsonObject()) {
                    geometry = array.get(0).getAsJsonObject();
                }
            } else if (geometryElement.isJsonObject()) {
                geometry = geometryElement.getAsJsonObject();
            }
        }
        if (geometry == null) {
            throw new IllegalStateException("bedrock geometry 缺少 minecraft:geometry");
        }
        JsonObject description = geometry.has("description") ? geometry.getAsJsonObject("description") : new JsonObject();
        float texWidth = floatOf(description, "texture_width", 16.0F);
        float texHeight = floatOf(description, "texture_height", 16.0F);

        Map<String, Bone> bones = new LinkedHashMap<>();
        List<Bone> flat = new ArrayList<>();
        for (JsonElement element : arrayOf(geometry, "bones")) {
            JsonObject bone = element.getAsJsonObject();
            String name = string(bone, "name", null);
            if (name == null) {
                continue;
            }
            List<Cube> cubes = new ArrayList<>();
            for (JsonElement cubeElement : arrayOf(bone, "cubes")) {
                JsonObject cube = cubeElement.getAsJsonObject();
                float[] origin = vector(cube.get("origin"), 0.0F);
                float[] size = vector(cube.get("size"), 0.0F);
                float[] to = new float[] {origin[0] + size[0], origin[1] + size[1], origin[2] + size[2]};
                float[] low = new float[] {Math.min(origin[0], to[0]), Math.min(origin[1], to[1]), Math.min(origin[2], to[2])};
                float[] high = new float[] {Math.max(origin[0], to[0]), Math.max(origin[1], to[1]), Math.max(origin[2], to[2])};
                float inflate = floatOf(cube, "inflate", 0.0F);
                if (inflate != 0.0F) {
                    low[0] -= inflate;
                    low[1] -= inflate;
                    low[2] -= inflate;
                    high[0] += inflate;
                    high[1] += inflate;
                    high[2] += inflate;
                }
                List<Face> faces = new ArrayList<>(6);
                if (cube.has("uv") && cube.get("uv").isJsonObject()) {
                    JsonObject uv = cube.getAsJsonObject("uv");
                    for (Map.Entry<String, JsonElement> entry : uv.entrySet()) {
                        JsonObject face = entry.getValue().getAsJsonObject();
                        float[] origin2 = vector(face.get("uv"), 0.0F);
                        float[] uvSize = vector(face.get("uv_size"), 0.0F);
                        // 保留 uv_size 的符号（负值 = 镜像），McsRig 据此决定是否翻转
                        float u1 = origin2[0];
                        float v1 = origin2[1];
                        float u2 = origin2[0] + uvSize[0];
                        float v2 = origin2[1] + uvSize[1];
                        faces.add(new Face(entry.getKey().toLowerCase(Locale.ROOT), u1, v1, u2, v2));
                    }
                }
                float[] rotation = cube.has("rotation") ? vector(cube.get("rotation"), 0.0F) : null;
                float[] pivot = cube.has("pivot") ? vector(cube.get("pivot"), 0.0F) : null;
                cubes.add(new Cube(low, high, rotation, pivot, faces));
            }
            float[] pivot = vector(bone.get("pivot"), 0.0F);
            float[] rotation = bone.has("rotation") ? vector(bone.get("rotation"), 0.0F) : null;
            Bone value = new Bone(name, string(bone, "parent", null), pivot, rotation, cubes);
            bones.put(name, value);
            flat.add(value);
        }

        List<Bone> order = sortByParents(flat);
        List<Bone> drawn = pickDrawn(order);
        return new McsGeo(texWidth, texHeight, bones, order, drawn);
    }

    /** 父骨骼优先的顺序（父不存在时当作根）。 */
    private static List<Bone> sortByParents(List<Bone> flat) {
        Map<String, Bone> byName = new HashMap<>();
        for (Bone bone : flat) {
            byName.put(bone.name(), bone);
        }
        List<Bone> out = new ArrayList<>(flat.size());
        Map<String, Boolean> done = new HashMap<>();
        for (Bone bone : flat) {
            addWithParents(bone, byName, done, out, 0);
        }
        return out;
    }

    private static void addWithParents(Bone bone, Map<String, Bone> byName, Map<String, Boolean> done,
                                       List<Bone> out, int depth) {
        if (done.containsKey(bone.name()) || depth > 64) {
            return;
        }
        done.put(bone.name(), Boolean.TRUE);
        String parent = bone.parent();
        if (parent != null && byName.containsKey(parent)) {
            addWithParents(byName.get(parent), byName, done, out, depth + 1);
        }
        out.add(bone);
    }

    /** 刀身关键字：只画这些骨骼及其子树，手/臂/身体那些 cube 不画（它们只提供矩阵）。 */
    private static final String[] WEAPON_WORDS = {
        "knife", "karambit", "bayonet", "dagger", "cleaver", "m9", "kukri", "talon", "axe", "blade", "gun", "weapon"
    };

    private static boolean looksLikeWeapon(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        for (String word : WEAPON_WORDS) {
            if (lower.contains(word)) {
                return true;
            }
        }
        return false;
    }

    /**
     * 定位用的虚拟方块（作者的 rig 里 {@code righthand_pos}/{@code lefthand_pos} 是 3×12×4 的手部占位盒，
     * 只用来算手的位置，不该画出来）—— 否则游戏里会出现一个黑色方盒。
     */
    private static boolean isGizmo(String name) {
        String lower = name.toLowerCase(Locale.ROOT);
        return lower.contains("hand_pos") || lower.endsWith("_pos") || lower.equals("pos");
    }

    private static List<Bone> pickDrawn(List<Bone> order) {
        Map<String, String> parentOf = new HashMap<>();
        for (Bone bone : order) {
            parentOf.put(bone.name(), bone.parent());
        }
        // 只要最上面那根：父骨骼不匹配时才作为子树根
        java.util.Set<String> roots = new java.util.HashSet<>();
        for (Bone bone : order) {
            if (!looksLikeWeapon(bone.name())) {
                continue;
            }
            String parent = bone.parent();
            if (parent == null || !looksLikeWeapon(parent)) {
                roots.add(bone.name());
            }
        }
        List<Bone> drawn = new ArrayList<>();
        if (roots.isEmpty()) {
            // 名字一个都不匹配：退化成"所有带 cube 的骨骼"，宁可多画也别空白
            for (Bone bone : order) {
                if (!bone.cubes().isEmpty()) {
                    drawn.add(bone);
                }
            }
            return drawn;
        }
        for (Bone bone : order) {
            String name = bone.name();
            if (isGizmo(name)) {
                continue;
            }
            for (int guard = 0; name != null && guard < 64; guard++) {
                if (roots.contains(name)) {
                    drawn.add(bone);
                    break;
                }
                name = parentOf.get(name);
            }
        }
        return drawn;
    }

    // ---------------------------------------------------------------- json 小工具

    private static Iterable<JsonElement> arrayOf(JsonObject object, String key) {
        if (object == null || !object.has(key) || !object.get(key).isJsonArray()) {
            return List.of();
        }
        JsonArray array = object.getAsJsonArray(key);
        List<JsonElement> out = new ArrayList<>(array.size());
        array.forEach(out::add);
        return out;
    }

    private static String string(JsonObject object, String key, String fallback) {
        return object != null && object.has(key) && object.get(key).isJsonPrimitive()
                ? object.get(key).getAsString() : fallback;
    }

    private static float floatOf(JsonObject object, String key, float fallback) {
        return object != null && object.has(key) && object.get(key).isJsonPrimitive()
                ? object.get(key).getAsFloat() : fallback;
    }

    private static float[] vector(JsonElement element, float fallback) {
        if (element == null) {
            return new float[] {fallback, fallback, fallback};
        }
        if (element.isJsonPrimitive()) {
            float value = element.getAsFloat();
            return new float[] {value, value, value};
        }
        if (!element.isJsonArray()) {
            return new float[] {fallback, fallback, fallback};
        }
        JsonArray array = element.getAsJsonArray();
        float[] out = new float[] {0.0F, 0.0F, 0.0F};
        for (int i = 0; i < 3 && i < array.size(); i++) {
            out[i] = array.get(i).getAsFloat();
        }
        return out;
    }
}
