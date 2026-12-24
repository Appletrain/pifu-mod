package com.pifu.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 「作者原值几何」——投稿模型里那些 <b>vanilla 模型格式表达不出来</b>的元素（多轴 Euler 旋转、任意角度、
 * 超界坐标）在这里原样保存，由 {@link PifuMeshModel} 自己生成四边形渲染出来。
 *
 * <h2>为什么需要它</h2>
 * Minecraft 的模型格式在<b>解析期</b>就把路堵死了（1.21.1 客户端 jar 里的原话）：
 * <pre>
 *   Invalid rotation &lt;角度&gt; found, only -45/-22.5/0/22.5/45 allowed
 *   Invalid rotation axis: &lt;轴&gt;          ← rotation 只有一个 axis 字段，多轴无处可写
 *   'from'/'to' specifier exceeds the allowed boundaries
 * </pre>
 * 所以"数据层面"解除不了：写进去的模型会<b>整个加载失败</b>（显示成缺失），而不是画歪。
 * 但渲染层本来就是任意的（最终产物是四边形），因此我们照抄哈比列车皮肤包
 * {@code habitrain_skins} 的成熟做法：基座模型只留 {@code display}/{@code textures}/{@code particle}，
 * 几何另存一份、由模组自己 bake 成四边形。
 *
 * <h2>文件格式</h2>
 * {@code assets/pifu/geometry/<type>/<id>.json}：
 * <pre>
 * {
 *   "model":    "starrailexpress:item/skins/bat/pifu_modao_qianren",   // 这份几何属于哪个模型 id
 *   "textures": { "1": "starrailexpress:item/skins/bat/pifu_modao_qianren" },
 *   "elements": [ { "from":[...], "to":[...], "rotation":[x,y,z], "origin":[x,y,z],
 *                   "faces": { "north": { "uv":[u1,v1,u2,v2], "texture":"#1", "rotation":0 } } } ]
 * }
 * </pre>
 * 这些数值与作者文件<b>逐字段一致</b>（导入工具保证），本类只负责读，不做任何修正。
 */
public final class PifuGeometry {

    private static final Logger LOGGER = LoggerFactory.getLogger("pifu/geometry");

    /** 几何文件在资源包里的目录（本模组命名空间）。 */
    public static final String DIRECTORY = "geometry";

    private PifuGeometry() {
    }

    /** 一个面的 UV 与其贴图。 */
    public record Face(float u1, float v1, float u2, float v2, int uvRotation, ResourceLocation texture) {
    }

    /** 一个方块元素：两个角、Euler 旋转（度）、旋转原点、六个面。 */
    public record Element(float[] from, float[] to, float[] rotation, float[] origin,
                          Map<Direction, Face> faces) {
    }

    /** 一个模型 id 对应的整套几何。 */
    public record Mesh(ResourceLocation model, Map<String, ResourceLocation> textures, List<Element> elements) {
    }

    /** 读取本模组 jar 里所有几何文件；任何一份坏掉都只跳过它自己，不影响别的皮肤与其它资源包。 */
    public static Map<ResourceLocation, Mesh> loadAll(ResourceManager resources) {
        Map<ResourceLocation, Mesh> meshes = new LinkedHashMap<>();
        Map<ResourceLocation, Resource> files;
        try {
            files = resources.listResources(DIRECTORY, path -> path.getPath().endsWith(".json"));
        } catch (RuntimeException error) {
            LOGGER.warn("[pifu] 列不出几何文件目录 {}：{}", DIRECTORY, error.toString());
            return meshes;
        }
        for (Map.Entry<ResourceLocation, Resource> entry : files.entrySet()) {
            ResourceLocation file = entry.getKey();
            if (!"pifu".equals(file.getNamespace())) {
                continue;                                  // 只管自己的文件，别的包零影响
            }
            try (BufferedReader reader = entry.getValue().openAsReader()) {
                Mesh mesh = parse(file, JsonParser.parseReader(reader).getAsJsonObject());
                if (mesh != null) {
                    meshes.put(mesh.model(), mesh);
                }
            } catch (Exception error) {
                LOGGER.warn("[pifu] 几何文件 {} 读不了，已跳过：{}", file, error.toString());
            }
        }
        if (!meshes.isEmpty()) {
            LOGGER.info("[pifu] 已载入 {} 份作者原值几何（不受 vanilla 旋转/角度限制，由本模组自建四边形渲染）",
                    meshes.size());
        }
        return meshes;
    }

    /** 按需读取单份几何文件（供 {@link PifuOnDemandMeshLoader} 后台线程调用，不在启动期扫描全部几何）。 */
    static Mesh loadOne(ResourceManager resources, ResourceLocation file) {
        var resource = resources.getResource(file);
        if (resource.isEmpty()) {
            return null;
        }
        try (BufferedReader reader = resource.get().openAsReader()) {
            return parse(file, JsonParser.parseReader(reader).getAsJsonObject());
        } catch (Exception error) {
            LOGGER.warn("[pifu] 按需几何文件 {} 读取失败：{}", file, error.toString());
            return null;
        }
    }

    static Mesh parse(ResourceLocation file, JsonObject root) {
        String modelId = root.has("model") ? root.get("model").getAsString() : null;
        if (modelId == null || modelId.isBlank()) {
            LOGGER.warn("[pifu] 几何文件 {} 缺少 \"model\" 字段，已跳过", file);
            return null;
        }
        ResourceLocation model = ResourceLocation.tryParse(modelId);
        if (model == null) {
            LOGGER.warn("[pifu] 几何文件 {} 的 model 不是合法资源位置：{}", file, modelId);
            return null;
        }

        Map<String, ResourceLocation> textures = new HashMap<>();
        if (root.has("textures")) {
            for (Map.Entry<String, JsonElement> texture : root.getAsJsonObject("textures").entrySet()) {
                ResourceLocation id = ResourceLocation.tryParse(texture.getValue().getAsString());
                if (id != null) {
                    textures.put(texture.getKey(), id);
                }
            }
        }

        List<Element> elements = new ArrayList<>();
        for (JsonElement raw : asArray(root.get("elements"))) {
            if (!raw.isJsonObject()) {
                continue;
            }
            JsonObject object = raw.getAsJsonObject();
            // rotation 三种写法都收：bbmodel 的 Euler 数组 [x,y,z]、Blockbench 的 Euler 对象 {x,y,z}、
            // 以及 Java 模型的 {angle,axis,origin}。导入工具因此可以纯文本搬运元素（数值逐字节不变）。
            // 2026-10-08：漏了 Euler 对象形式 → x/y/z 被当成"没有 angle" → 旋转静默丢弃 →
            // 天使小言的手臂笔直伸出、和身体分开（服主实测报障）。
            JsonElement rotationElement = object.get("rotation");
            float[] rotation;
            float[] origin;
            if (rotationElement != null && rotationElement.isJsonObject()) {
                JsonObject rotationObject = rotationElement.getAsJsonObject();
                if (rotationObject.has("x") || rotationObject.has("y") || rotationObject.has("z")) {
                    rotation = new float[]{
                            number(rotationObject.get("x"), 0.0F),
                            number(rotationObject.get("y"), 0.0F),
                            number(rotationObject.get("z"), 0.0F)};
                } else {
                    rotation = eulerFromAxis(string(rotationObject.get("axis"), "y"),
                            number(rotationObject.get("angle"), 0.0F));
                }
                origin = floats(rotationObject.get("origin"), 3, 0.0F);
                if (object.has("origin")) {
                    origin = floats(object.get("origin"), 3, 0.0F);
                }
            } else {
                rotation = floats(rotationElement, 3, 0.0F);
                origin = floats(object.get("origin"), 3, 0.0F);
            }
            Map<Direction, Face> faces = new LinkedHashMap<>();
            if (object.has("faces")) {
                for (Map.Entry<String, JsonElement> entry : object.getAsJsonObject("faces").entrySet()) {
                    Direction direction = byName(entry.getKey());
                    if (direction == null || !entry.getValue().isJsonObject()) {
                        continue;
                    }
                    JsonObject face = entry.getValue().getAsJsonObject();
                    float[] uv = floats(face.get("uv"), 4, 0.0F);
                    ResourceLocation texture = textures.get(stripHash(string(face.get("texture"), "")));
                    if (texture == null) {
                        continue;
                    }
                    faces.put(direction, new Face(uv[0], uv[1], uv[2], uv[3],
                            (int) number(face.get("rotation"), 0.0F), texture));
                }
            }
            elements.add(new Element(floats(object.get("from"), 3, 0.0F), floats(object.get("to"), 3, 0.0F),
                    rotation, origin, faces));
        }
        if (elements.isEmpty()) {
            LOGGER.warn("[pifu] 几何文件 {} 里没有可用元素，已跳过", file);
            return null;
        }
        return new Mesh(model, textures, elements);
    }

    private static Iterable<JsonElement> asArray(JsonElement element) {
        return element != null && element.isJsonArray() ? element.getAsJsonArray() : List.of();
    }

    private static float[] floats(JsonElement element, int size, float fallback) {
        float[] values = new float[size];
        for (int index = 0; index < size; index++) {
            values[index] = fallback;
        }
        if (element != null && element.isJsonArray()) {
            JsonArray array = element.getAsJsonArray();
            for (int index = 0; index < Math.min(size, array.size()); index++) {
                values[index] = array.get(index).getAsFloat();
            }
        }
        return values;
    }

    private static float number(JsonElement element, float fallback) {
        return element == null || element.isJsonNull() ? fallback : element.getAsFloat();
    }

    private static String string(JsonElement element, String fallback) {
        return element == null || element.isJsonNull() ? fallback : element.getAsString();
    }

    private static String stripHash(String reference) {
        return reference.startsWith("#") ? reference.substring(1) : reference;
    }

    private static Direction byName(String name) {
        for (Direction direction : Direction.values()) {
            if (direction.getName().equals(name)) {
                return direction;
            }
        }
        return null;
    }

    /** Java 模型的单轴旋转 → 等价 Euler 三元组（值原样，只换表示）。 */
    private static float[] eulerFromAxis(String axis, float angle) {
        return switch (axis) {
            case "x" -> new float[]{angle, 0.0F, 0.0F};
            case "z" -> new float[]{0.0F, 0.0F, angle};
            default -> new float[]{0.0F, angle, 0.0F};
        };
    }
}
