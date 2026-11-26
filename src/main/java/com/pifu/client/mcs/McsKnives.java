package com.pifu.client.mcs;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import java.io.BufferedReader;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * MCS 刀皮肤（作者 放弃思考の乔孙 的 {@code mcs2_knifepack_ea}）注册与烘焙接管。
 *
 * <p>数据来自 {@code assets/pifu/bedrock/}：{@code skins.json} 清单 + 作者的 bedrock geometry /
 * animation 原文件（逐字节复制，未做任何数值转换）。运行时用 {@link McsRig} 采样骨骼，
 * 交给 {@link McsKnifeModel} 画。</p>
 */
public final class McsKnives {

    public static final String MOD_ID = "pifu";
    private static final Logger LOGGER = LoggerFactory.getLogger("pifu/mcs");
    private static final ResourceLocation MANIFEST = ResourceLocation.fromNamespaceAndPath(MOD_ID, "bedrock/skins.json");
    private static final String IN_HAND = "_in_hand";

    /** 清单里的一条。 */
    private record Entry(String id, String geo, String anim, String idle, String charge, String swing) {
    }

    /** 资源重载时读到的全部数据。 */
    private record Data(Map<String, Entry> entries, Map<String, McsGeo> geo, Map<String, Map<String, McsAnim.Clip>> anim) {
    }

    private McsKnives() {
    }

    public static void register() {
        PreparableModelLoadingPlugin.register(
                (resourceManager, executor) -> CompletableFuture.supplyAsync(() -> load(resourceManager), executor),
                (data, context) -> {
                    if (data == null || data.entries().isEmpty()) {
                        LOGGER.info("[pifu] 没有 MCS 刀皮肤清单，跳过");
                        return;
                    }
                    context.modifyModelAfterBake().register((model, bakeContext) -> {
                        ResourceLocation resourceId = bakeContext.resourceId();
                        if (resourceId == null) {
                            return model;
                        }
                        String path = resourceId.getPath();
                        if (!path.startsWith("item/skins/knife/")) {
                            return model;
                        }
                        String name = path.substring("item/skins/knife/".length());
                        if (name.endsWith(IN_HAND)) {
                            name = name.substring(0, name.length() - IN_HAND.length());
                        }
                        Entry entry = data.entries().get(name);
                        if (entry == null) {
                            return model;
                        }
                        try {
                            McsGeo geo = data.geo().get(entry.geo());
                            Map<String, McsAnim.Clip> clips = data.anim().get(entry.anim());
                            if (geo == null || clips == null) {
                                LOGGER.warn("[pifu] MCS 刀 {} 缺少几何/动画（geo={} anim={}）", entry.id(), entry.geo(), entry.anim());
                                return model;
                            }
                            ResourceLocation texture = ResourceLocation.fromNamespaceAndPath(
                                    "starrailexpress", "item/skins/knife/" + entry.id());
                            TextureAtlasSprite sprite = bakeContext.textureGetter()
                                    .apply(new Material(TextureAtlas.LOCATION_BLOCKS, texture));
                            if (sprite == null) {
                                LOGGER.warn("[pifu] MCS 刀 {} 的贴图没进图集：{}", entry.id(), texture);
                                return model;
                            }
                            McsRig rig = new McsRig(geo, clips);
                            McsSkin skin = new McsSkin(entry.id(), rig, sprite, entry.idle(), entry.charge(), entry.swing());
                            LOGGER.info("[pifu] MCS 刀皮肤接管 {}：{}", resourceId, skin.describe());
                            return new McsKnifeModel(model, skin);
                        } catch (RuntimeException error) {
                            LOGGER.warn("[pifu] MCS 刀 {} 烘焙失败：{}", entry.id(), error.toString());
                            return model;
                        }
                    });
                    LOGGER.info("[pifu] 已加载 {} 个 MCS 刀皮肤（作者 放弃思考の乔孙）", data.entries().size());
                });
    }

    private static Data load(ResourceManager resourceManager) {
        Map<String, Entry> entries = new HashMap<>();
        Map<String, McsGeo> geo = new HashMap<>();
        Map<String, Map<String, McsAnim.Clip>> anim = new HashMap<>();
        try {
            JsonObject manifest = readJson(resourceManager, MANIFEST);
            if (manifest == null || !manifest.has("skins")) {
                return new Data(entries, geo, anim);
            }
            JsonArray skins = manifest.getAsJsonArray("skins");
            List<String> geoFiles = new ArrayList<>();
            List<String> animFiles = new ArrayList<>();
            for (JsonElement element : skins) {
                JsonObject skin = element.getAsJsonObject();
                String id = skin.get("id").getAsString();
                String geoFile = skin.get("geo").getAsString();
                String animFile = skin.get("anim").getAsString();
                JsonObject clips = skin.has("clips") ? skin.getAsJsonObject("clips") : new JsonObject();
                entries.put(id, new Entry(id, geoFile, animFile,
                        clips.has("idle") ? clips.get("idle").getAsString() : null,
                        clips.has("charge") ? clips.get("charge").getAsString() : null,
                        clips.has("swing") ? clips.get("swing").getAsString() : null));
                if (!geoFiles.contains(geoFile)) {
                    geoFiles.add(geoFile);
                }
                if (!animFiles.contains(animFile)) {
                    animFiles.add(animFile);
                }
            }
            for (String file : geoFiles) {
                JsonObject root = readJson(resourceManager,
                        ResourceLocation.fromNamespaceAndPath(MOD_ID, "bedrock/geo/" + file + ".json"));
                if (root != null) {
                    geo.put(file, McsGeo.parse(root));
                }
            }
            for (String file : animFiles) {
                JsonObject root = readJson(resourceManager,
                        ResourceLocation.fromNamespaceAndPath(MOD_ID, "bedrock/anim/" + file + ".animation.json"));
                if (root != null) {
                    anim.put(file, McsAnim.parse(root));
                }
            }
        } catch (RuntimeException error) {
            LOGGER.warn("[pifu] 读取 MCS 刀皮肤清单失败：{}", error.toString());
        }
        return new Data(entries, geo, anim);
    }

    private static JsonObject readJson(ResourceManager resourceManager, ResourceLocation id) {
        try {
            Resource resource = resourceManager.getResource(id).orElse(null);
            if (resource == null) {
                return null;
            }
            try (InputStream stream = resource.open(); BufferedReader reader = new BufferedReader(
                    new InputStreamReader(stream, StandardCharsets.UTF_8))) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        } catch (Exception error) {
            LOGGER.warn("[pifu] 读取 {} 失败：{}", id, error.toString());
            return null;
        }
    }

    /** 资源包重载后 ModelLoadingPlugin 才会重跑；这里只是给编译期一个显式引用。 */
    static ModelLoadingPlugin.Context unused() {
        return null;
    }
}
