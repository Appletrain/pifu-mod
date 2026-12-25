package com.pifu.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.habitrain.lottery.api.skin.SkinDefinition;
import com.habitrain.lottery.api.skin.client.asset.AssetBudgetHints;
import com.habitrain.lottery.api.skin.client.asset.LoadPriority;
import com.habitrain.lottery.api.skin.client.asset.ManagedSkinAsset;
import com.habitrain.lottery.api.skin.client.asset.PreparedAsset;
import com.habitrain.lottery.api.skin.client.asset.SkinAssetApi;
import com.habitrain.lottery.api.skin.client.asset.SkinAssetKey;
import com.habitrain.lottery.api.skin.client.asset.SkinBoundsProvider;
import com.mojang.blaze3d.platform.NativeImage;
import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pifu.Hats;
import com.pifu.common.registry.ModResources;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.LightTexture;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.DynamicTexture;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.renderer.texture.TextureManager;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.world.phys.AABB;
import org.jetbrains.annotations.Nullable;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

import java.io.IOException;
import java.io.Reader;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.stream.Stream;

/**
 * On-demand streaming loader and renderer for the 26 pifu skins carrying arbitrary-Euler
 * {@code assets/pifu/geometry/<type>/<id>.json} geometry.
 *
 * <p>Eliminates startup {@code PifuGeometry.loadAll()} parsing, startup {@code ModelBakery} baking,
 * and global blocks-atlas texture residency. On demand, a background IO thread merges the skin's base
 * JSON model (vanilla elements + {@code display} parent chain) with its supplemental arbitrary-Euler
 * geometry into compact {@code float[]} batches grouped by texture, scales standalone PNGs via
 * {@link SkinAssetApi#readAndScaleTexture}, supports animated {@code .png.mcmeta} strips and
 * {@code _e.png} emissive overlays, and releases all standalone GPU textures on eviction.</p>
 */
public final class PifuOnDemandMeshLoader {
    private static final Logger LOGGER = LoggerFactory.getLogger("pifu/ondemand_mesh");
    private static final int FLOATS_PER_QUAD = 23; // 4 * (x,y,z,u,v) + nx,ny,nz
    private static final ResourceLocation SKIN_STUB_ID =
            ResourceLocation.fromNamespaceAndPath("hats", "item/skin_stub");

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    /** Discovered "<type>/<id>" entries from assets/pifu/geometry/** (filenames only, zero JSON parsing). */
    private static volatile Set<String> indexedEntries;
    /** Model ResourceLocation -> "<type>/<id>" for stub model interception. */
    private static volatile Map<ResourceLocation, String> modelToEntry = Map.of();
    /** Non-item models (back + weapon + _in_hand) whose JSON baking is replaced by SKIN_STUB_ID. */
    private static volatile Set<ResourceLocation> nonItemStubModels = Set.of();
    /** Cached lookup proxies for raw hats:<id> model lookups, cleared on reload. */
    private static final ConcurrentHashMap<String, ProxyModel> LOOKUP_PROXIES = new ConcurrentHashMap<>();

    private PifuOnDemandMeshLoader() {
    }

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }
        ensureIndexed();

        SkinAssetApi.registerLoader(
                Hats.MODID,
                PifuOnDemandMeshLoader::matches,
                PifuOnDemandMeshLoader::prepareAsync);

        ModelLoadingPlugin.register(context -> {
            LOOKUP_PROXIES.clear();
            if (!SkinAssetApi.isOnDemandEnabled()) {
                return;
            }
            ensureIndexed();
            Set<ResourceLocation> stubTargets = nonItemStubModels;
            if (!stubTargets.isEmpty()) {
                context.addModels(stubTargets);
            }
            context.resolveModel().register(resolverCtx -> {
                ResourceLocation id = resolverCtx.id();
                if (id != null && stubTargets.contains(id)) {
                    return resolverCtx.getOrLoadModel(SKIN_STUB_ID);
                }
                return null;
            });
            context.modifyModelAfterBake().register(ModelModifier.WRAP_PHASE, (model, bake) -> {
                if (model == null || bake.resourceId() == null) {
                    return model;
                }
                ResourceLocation id = bake.resourceId();
                String entry = modelToEntry.get(id);
                if (entry == null) {
                    return model;
                }
                boolean inHand = id.getPath().endsWith("_in_hand");
                return new ProxyModel(model, entry, inHand);
            });
        });
    }

    public static boolean matches(@Nullable SkinDefinition def) {
        if (def == null) {
            return false;
        }
        ensureIndexed();
        String entry = def.type() + "/" + def.id();
        if (indexedEntries.contains(entry)) {
            return true;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc != null && mc.getResourceManager() != null) {
            ResourceLocation geo = ResourceLocation.fromNamespaceAndPath(
                    Hats.MODID, PifuGeometry.DIRECTORY + "/" + def.type() + "/" + def.id() + ".json");
            return mc.getResourceManager().getResource(geo).isPresent();
        }
        return false;
    }

    /** Wraps raw {@code hats:<id>} ModelManager lookups into an on-demand proxy when applicable. */
    public static @Nullable BakedModel wrapLookup(@Nullable ResourceLocation id, @Nullable BakedModel original) {
        if (id == null || original == null || !SkinAssetApi.isOnDemandEnabled()) {
            return null;
        }
        if (original instanceof ProxyModel) {
            return null;
        }
        ensureIndexed();
        String entry = null;
        boolean inHand = false;
        if ("hats".equals(id.getNamespace()) && id.getPath().indexOf('/') < 0) {
            String candidate = "hat/" + id.getPath();
            if (indexedEntries.contains(candidate)) {
                entry = candidate;
            }
        } else {
            entry = modelToEntry.get(id);
            inHand = id.getPath().endsWith("_in_hand");
        }
        if (entry == null) {
            return null;
        }
        String cacheKey = entry + "#" + (inHand ? '1' : '0');
        ProxyModel cached = LOOKUP_PROXIES.get(cacheKey);
        if (cached != null && cached.base == original) {
            return cached;
        }
        ProxyModel created = new ProxyModel(original, entry, inHand);
        LOOKUP_PROXIES.put(cacheKey, created);
        return created;
    }

    public static void clearSessionCaches() {
        LOOKUP_PROXIES.clear();
    }

    /** Registered on {@code CustomSkinRenderPipeline.MESH}. */
    public static boolean renderMesh(
            BakedModel model, PoseStack poses, MultiBufferSource buffers, int light, int overlay) {
        ProxyModel proxy = unwrap(model);
        if (proxy == null) {
            return false;
        }
        MeshAsset asset = SkinAssetApi.getIfReady(proxy.skinEntry, MeshAsset.class);
        if (asset == null) {
            SkinAssetApi.requestLoad(proxy.skinEntry, LoadPriority.DYNAMIC);
            return true; // Suppress empty stub while background streaming finishes.
        }
        long tick = currentClientTick();
        PoseStack.Pose pose = poses.last();
        Matrix4f poseMat = pose.pose();
        Matrix3f normalMat = pose.normal();
        boolean forceTranslucent = buffers instanceof com.habitrain.lottery.api.skin.client.asset.SkinRenderTypes.OpacityAwareBufferSource aware
                && aware.skinOpacity() < 1.0F;
        for (int i = 0; i < asset.batches.length; i++) {
            RenderBatch batch = asset.batches[i];
            float vScale = 1.0F;
            float vOffset = 0.0F;
            if (batch.anim != null && batch.anim.frameCount > 1) {
                int frame = batch.anim.frameAtTick(tick);
                vScale = 1.0F / batch.anim.frameCount;
                vOffset = frame * vScale;
            }
            emitQuads(batch.quads, buffers.getBuffer(batch.renderTypeForOpacity(forceTranslucent)), poseMat, normalMat, light, overlay, vScale, vOffset);
            if (batch.emissiveRenderType != null) {
                emitQuads(batch.quads, buffers.getBuffer(batch.emissiveRenderType), poseMat, normalMat,
                        LightTexture.FULL_BRIGHT, overlay, vScale, vOffset);
            }
        }
        return true;
    }

    private static void emitQuads(
            float[] data, VertexConsumer out, Matrix4f poseMat, Matrix3f normalMat,
            int light, int overlay, float vScale, float vOffset) {
        Vector3f n = new Vector3f();
        for (int i = 0; i < data.length; i += FLOATS_PER_QUAD) {
            n.set(data[i + 20], data[i + 21], data[i + 22]).mul(normalMat);
            float len = n.length();
            if (len > 1.0E-6F) {
                n.div(len);
            } else {
                n.set(0.0F, 1.0F, 0.0F);
            }
            for (int c = 0; c < 4; c++) {
                int base = i + c * 5;
                float u = data[base + 3];
                float v = data[base + 4] * vScale + vOffset;
                out.addVertex(poseMat, data[base], data[base + 1], data[base + 2])
                        .setColor(255, 255, 255, 255)
                        .setUv(u, v)
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(n.x, n.y, n.z);
            }
        }
    }

    private static long currentClientTick() {
        Minecraft mc = Minecraft.getInstance();
        return mc != null && mc.level != null ? mc.level.getGameTime() : 0L;
    }

    private static @Nullable ProxyModel unwrap(@Nullable BakedModel model) {
        BakedModel cur = model;
        for (int depth = 0; depth < 8 && cur != null; depth++) {
            if (cur instanceof ProxyModel p) {
                return p;
            }
            if (cur instanceof ForwardingBakedModel fwd) {
                BakedModel next = fwd.getWrappedModel();
                if (next == cur) {
                    return null;
                }
                cur = next;
            } else {
                return null;
            }
        }
        return null;
    }

    private static void ensureIndexed() {
        if (indexedEntries != null) {
            return;
        }
        synchronized (PifuOnDemandMeshLoader.class) {
            if (indexedEntries != null) {
                return;
            }
            Set<String> entries = new HashSet<>();
            Map<ResourceLocation, String> modelMap = new HashMap<>();
            Set<ResourceLocation> nonItems = new HashSet<>();

            try {
                Path dir = ModResources.resolveDir(Hats.MODID, "assets/pifu/geometry", PifuOnDemandMeshLoader.class);
                if (dir != null && Files.isDirectory(dir)) {
                    try (Stream<Path> walk = Files.walk(dir)) {
                        walk.filter(p -> Files.isRegularFile(p) && p.getFileName().toString().endsWith(".json"))
                                .forEach(p -> {
                                    Path rel = dir.relativize(p);
                                    if (rel.getNameCount() == 2) {
                                        String type = rel.getName(0).toString();
                                        String file = rel.getName(1).toString();
                                        String id = file.substring(0, file.length() - ".json".length());
                                        registerIndexEntry(type, id, entries, modelMap, nonItems);
                                    }
                                });
                    }
                }
            } catch (IOException ex) {
                LOGGER.warn("Failed to index assets/pifu/geometry directory: {}", ex.toString());
            }
            indexedEntries = Collections.unmodifiableSet(entries);
            modelToEntry = Collections.unmodifiableMap(modelMap);
            nonItemStubModels = Collections.unmodifiableSet(nonItems);
        }
    }

    private static void registerIndexEntry(
            String type, String id,
            Set<String> entries,
            Map<ResourceLocation, String> modelMap,
            Set<ResourceLocation> nonItems) {
        String entry = type + "/" + id;
        entries.add(entry);
        if ("hat".equals(type)) {
            modelMap.put(ResourceLocation.fromNamespaceAndPath("hats", "item/" + id), entry);
        } else if ("back".equals(type)) {
            ResourceLocation backModel = ResourceLocation.fromNamespaceAndPath("hats", "item/skins/back/" + id);
            modelMap.put(backModel, entry);
            nonItems.add(backModel);
        } else {
            ResourceLocation baseModel = ResourceLocation.fromNamespaceAndPath(
                    "starrailexpress", "item/skins/" + type + "/" + id);
            ResourceLocation inHandModel = ResourceLocation.fromNamespaceAndPath(
                    "starrailexpress", "item/skins/" + type + "/" + id + "_in_hand");
            modelMap.put(baseModel, entry);
            modelMap.put(inHandModel, entry);
            nonItems.add(baseModel);
            nonItems.add(inHandModel);
        }
    }

    // ---- Background async prepare ----

    private static PreparedMesh prepareAsync(
            SkinAssetKey key, ResourceManager resources, AssetBudgetHints hints) throws IOException {
        SkinDefinition def = key.definition();
        String type = def.type();
        String id = def.id();

        // 1. Read base JSON model (vanilla elements + display transforms via parent chain)
        ResourceLocation baseModelId = def.model(false);
        ResolvedJsonModel baseJson = loadJsonModelChain(resources, baseModelId);
        ItemTransforms baseTransforms = buildItemTransforms(baseJson.display);
        ItemTransforms inHandTransforms = baseTransforms;
        if (!"hat".equals(type) && !"back".equals(type)) {
            ResourceLocation inHandId = def.model(true);
            ResolvedJsonModel inHandJson = loadJsonModelChain(resources, inHandId);
            if (!inHandJson.display.isEmpty()) {
                inHandTransforms = buildItemTransforms(inHandJson.display);
            }
        }

        // 2. Read supplemental arbitrary-Euler geometry JSON
        ResourceLocation geoLoc = ResourceLocation.fromNamespaceAndPath(
                Hats.MODID, PifuGeometry.DIRECTORY + "/" + type + "/" + id + ".json");
        PifuGeometry.Mesh extraMesh = PifuGeometry.loadOne(resources, geoLoc);

        // 3. Emit quads grouped by texture sprite id + compute exact local AABB
        Map<ResourceLocation, FloatBuilder> batchesByTex = new LinkedHashMap<>();
        float[] bounds = new float[]{
                Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY, Float.POSITIVE_INFINITY,
                Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY, Float.NEGATIVE_INFINITY
        };
        boolean[] swapped = new boolean[1];

        for (PifuGeometry.Element elem : baseJson.elements) {
            appendElementQuads(elem, baseJson.rescaleFlags.getOrDefault(elem, false), batchesByTex, bounds, swapped);
        }
        if (extraMesh != null) {
            for (PifuGeometry.Element elem : extraMesh.elements()) {
                appendElementQuads(elem, false, batchesByTex, bounds, swapped);
            }
        }

        AABB localBounds = bounds[0] <= bounds[3]
                ? new AABB(bounds[0], bounds[1], bounds[2], bounds[3], bounds[4], bounds[5])
                : new AABB(0.0, 0.0, 0.0, 1.0, 1.0, 1.0);

        // 4. Decode & scale standalone PNG textures (+ optional .mcmeta + optional _e.png emissive)
        List<PreparedBatch> preparedBatches = new ArrayList<>(batchesByTex.size());
        long vramBytes = 0L;
        long heapBytes = 0L;
        try {
            int idx = 0;
            for (Map.Entry<ResourceLocation, FloatBuilder> entry : batchesByTex.entrySet()) {
                ResourceLocation spriteId = entry.getKey();
                float[] quads = entry.getValue().toArray();
                if (quads.length == 0) {
                    continue;
                }
                ResourceLocation pngLoc = ResourceLocation.fromNamespaceAndPath(
                        spriteId.getNamespace(), "textures/" + spriteId.getPath() + ".png");
                NativeImage colorImg = SkinAssetApi.readAndScaleTexture(resources, pngLoc, hints);
                AnimMeta anim = readAnimMeta(resources, pngLoc, colorImg.getWidth(), colorImg.getHeight());

                NativeImage emissiveImg = null;
                ResourceLocation emissiveLoc = ResourceLocation.fromNamespaceAndPath(
                        spriteId.getNamespace(), "textures/" + spriteId.getPath() + "_e.png");
                if (resources.getResource(emissiveLoc).isPresent()) {
                    try {
                        emissiveImg = SkinAssetApi.readAndScaleTexture(resources, emissiveLoc, hints);
                    } catch (IOException ex) {
                        LOGGER.debug("Optional emissive texture {} failed to load: {}", emissiveLoc, ex.toString());
                    }
                }
                long imgBytes = (long) colorImg.getWidth() * colorImg.getHeight() * 4L
                        + (emissiveImg == null ? 0L : (long) emissiveImg.getWidth() * emissiveImg.getHeight() * 4L);
                vramBytes += imgBytes;
                heapBytes += (long) quads.length * 4L;
                ResourceLocation dynTexId = ResourceLocation.fromNamespaceAndPath(
                        Hats.MODID, "ondemand/mesh/" + type + "/" + id + "/" + idx);
                ResourceLocation dynEmissiveId = emissiveImg == null ? null : ResourceLocation.fromNamespaceAndPath(
                        Hats.MODID, "ondemand/mesh/" + type + "/" + id + "/" + idx + "_e");
                preparedBatches.add(new PreparedBatch(quads, dynTexId, colorImg, dynEmissiveId, emissiveImg, anim));
                idx++;
            }
        } catch (Throwable failure) {
            for (PreparedBatch b : preparedBatches) {
                b.closeImages();
            }
            if (failure instanceof IOException io) {
                throw io;
            }
            throw new IOException("Failed preparing pifu on-demand mesh for " + key.skinEntry(), failure);
        }

        return new PreparedMesh(preparedBatches, baseTransforms, inHandTransforms, localBounds, vramBytes, heapBytes);
    }

    private static void appendElementQuads(
            PifuGeometry.Element element,
            boolean rescale,
            Map<ResourceLocation, FloatBuilder> batchesByTex,
            float[] bounds,
            boolean[] swappedFlag) {
        PifuQuadMath.RotationMatrix rotMatrix = PifuQuadMath.RotationMatrix.of(element.rotation());
        float[] low = element.from();
        float[] high = element.to();
        if (rescale) {
            float[] rescaledLow = low.clone();
            float[] rescaledHigh = high.clone();
            applyVanillaRescale(rescaledLow, rescaledHigh, element.rotation(), element.origin());
            low = rescaledLow;
            high = rescaledHigh;
        }
        for (Map.Entry<Direction, PifuGeometry.Face> faceEntry : element.faces().entrySet()) {
            Direction dir = faceEntry.getKey();
            PifuGeometry.Face face = faceEntry.getValue();
            if (face.texture() == null) {
                continue;
            }
            int faceIdx = PifuBakedGeometry.faceIndex(dir);
            float[][] corners = PifuQuadMath.quad(faceIdx, low, high, rotMatrix, element.origin(), swappedFlag);
            int[][] uvCorners = PifuQuadMath.uvCorners(faceIdx);
            int uvRot = face.uvRotation();
            if (uvRot != 0) {
                for (int c = 0; c < 4; c++) {
                    uvCorners[c] = PifuQuadMath.rotateUvCorner(uvCorners[c], uvRot);
                }
            }
            if (swappedFlag[0]) {
                int[] tmp = uvCorners[1];
                uvCorners[1] = uvCorners[3];
                uvCorners[3] = tmp;
            }
            float[] normal = PifuQuadMath.normal(corners);
            FloatBuilder builder = batchesByTex.computeIfAbsent(face.texture(), k -> new FloatBuilder());
            for (int c = 0; c < 4; c++) {
                float x = corners[c][0] / 16.0F;
                float y = corners[c][1] / 16.0F;
                float z = corners[c][2] / 16.0F;
                if (x < bounds[0]) bounds[0] = x;
                if (y < bounds[1]) bounds[1] = y;
                if (z < bounds[2]) bounds[2] = z;
                if (x > bounds[3]) bounds[3] = x;
                if (y > bounds[4]) bounds[4] = y;
                if (z > bounds[5]) bounds[5] = z;
                float u = (uvCorners[c][0] == 0 ? face.u1() : face.u2()) / 16.0F;
                float v = (uvCorners[c][1] == 0 ? face.v1() : face.v2()) / 16.0F;
                builder.add(x, y, z, u, v);
            }
            builder.add(normal[0], normal[1], normal[2]);
        }
    }

    private static void applyVanillaRescale(float[] low, float[] high, float[] rot, float[] origin) {
        int axis = -1;
        float angle = 0.0F;
        if (rot[0] != 0.0F && rot[1] == 0.0F && rot[2] == 0.0F) { axis = 0; angle = rot[0]; }
        else if (rot[1] != 0.0F && rot[0] == 0.0F && rot[2] == 0.0F) { axis = 1; angle = rot[1]; }
        else if (rot[2] != 0.0F && rot[0] == 0.0F && rot[1] == 0.0F) { axis = 2; angle = rot[2]; }
        if (axis < 0) return;
        float cos = (float) Math.cos(Math.toRadians(angle));
        if (Math.abs(cos) < 1.0E-4F) return;
        float factor = 1.0F / cos;
        for (int i = 0; i < 3; i++) {
            if (i != axis) {
                low[i] = origin[i] + (low[i] - origin[i]) * factor;
                high[i] = origin[i] + (high[i] - origin[i]) * factor;
            }
        }
    }

    // ---- Base JSON model loader (with parent chain & hats:skin_models resolution) ----

    private record ResolvedJsonModel(
            Map<String, String> textures,
            Map<String, JsonObject> display,
            List<PifuGeometry.Element> elements,
            Map<PifuGeometry.Element, Boolean> rescaleFlags) {
    }

    private static ResolvedJsonModel loadJsonModelChain(ResourceManager resources, ResourceLocation modelId) {
        List<JsonObject> chain = new ArrayList<>();
        Set<ResourceLocation> visited = new HashSet<>();
        ResourceLocation cur = modelId;
        while (cur != null && visited.add(cur)) {
            JsonObject obj = readModelJson(resources, cur);
            if (obj == null) {
                break;
            }
            chain.add(obj);
            if (obj.has("parent") && obj.get("parent").isJsonPrimitive()) {
                cur = ResourceLocation.tryParse(obj.get("parent").getAsString());
            } else {
                cur = null;
            }
        }

        // Merge parent -> child
        Map<String, String> rawTextures = new HashMap<>();
        Map<String, JsonObject> display = new HashMap<>();
        JsonArray rawElements = null;
        for (int i = chain.size() - 1; i >= 0; i--) {
            JsonObject obj = chain.get(i);
            if (obj.has("textures") && obj.get("textures").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("textures").entrySet()) {
                    if (e.getValue().isJsonPrimitive()) {
                        rawTextures.put(e.getKey(), e.getValue().getAsString());
                    }
                }
            }
            if (obj.has("display") && obj.get("display").isJsonObject()) {
                for (Map.Entry<String, JsonElement> e : obj.getAsJsonObject("display").entrySet()) {
                    if (e.getValue().isJsonObject()) {
                        display.put(e.getKey(), e.getValue().getAsJsonObject());
                    }
                }
            }
            if (obj.has("elements") && obj.get("elements").isJsonArray()) {
                rawElements = obj.getAsJsonArray("elements");
            }
        }

        Map<String, ResourceLocation> resolvedTextures = new HashMap<>();
        for (String key : rawTextures.keySet()) {
            ResourceLocation loc = resolveTextureVar(key, rawTextures);
            if (loc != null) {
                resolvedTextures.put(key, loc);
            }
        }

        List<PifuGeometry.Element> elements = new ArrayList<>();
        Map<PifuGeometry.Element, Boolean> rescaleFlags = new HashMap<>();
        if (rawElements != null) {
            for (JsonElement raw : rawElements) {
                if (!raw.isJsonObject()) continue;
                JsonObject obj = raw.getAsJsonObject();
                float[] from = readFloats(obj.get("from"), 3, 0.0F);
                float[] to = readFloats(obj.get("to"), 3, 0.0F);
                float[] rotation = new float[]{0.0F, 0.0F, 0.0F};
                float[] origin = new float[]{0.0F, 0.0F, 0.0F};
                boolean rescale = false;
                if (obj.has("rotation") && obj.get("rotation").isJsonObject()) {
                    JsonObject rotObj = obj.getAsJsonObject("rotation");
                    if (rotObj.has("x") || rotObj.has("y") || rotObj.has("z")) {
                        rotation[0] = readFloat(rotObj.get("x"), 0.0F);
                        rotation[1] = readFloat(rotObj.get("y"), 0.0F);
                        rotation[2] = readFloat(rotObj.get("z"), 0.0F);
                    } else if (rotObj.has("axis") && rotObj.has("angle")) {
                        float angle = readFloat(rotObj.get("angle"), 0.0F);
                        switch (rotObj.get("axis").getAsString()) {
                            case "x" -> rotation[0] = angle;
                            case "z" -> rotation[2] = angle;
                            default -> rotation[1] = angle;
                        }
                    }
                    origin = readFloats(rotObj.get("origin"), 3, 0.0F);
                    rescale = rotObj.has("rescale") && rotObj.get("rescale").getAsBoolean();
                }
                Map<Direction, PifuGeometry.Face> faces = new LinkedHashMap<>();
                if (obj.has("faces") && obj.get("faces").isJsonObject()) {
                    for (Map.Entry<String, JsonElement> fe : obj.getAsJsonObject("faces").entrySet()) {
                        Direction dir = Direction.byName(fe.getKey());
                        if (dir == null || !fe.getValue().isJsonObject()) continue;
                        JsonObject fObj = fe.getValue().getAsJsonObject();
                        String texRef = fObj.has("texture") ? fObj.get("texture").getAsString() : "";
                        ResourceLocation texLoc = texRef.startsWith("#")
                                ? resolvedTextures.get(texRef.substring(1))
                                : ResourceLocation.tryParse(texRef);
                        if (texLoc == null) continue;
                        float[] uv = fObj.has("uv") && fObj.get("uv").isJsonArray()
                                ? readFloats(fObj.get("uv"), 4, 0.0F)
                                : defaultFaceUv(dir, from, to);
                        int uvRot = (int) readFloat(fObj.get("rotation"), 0.0F);
                        faces.put(dir, new PifuGeometry.Face(uv[0], uv[1], uv[2], uv[3], uvRot, texLoc));
                    }
                }
                if (!faces.isEmpty()) {
                    PifuGeometry.Element elem = new PifuGeometry.Element(from, to, rotation, origin, faces);
                    elements.add(elem);
                    if (rescale) {
                        rescaleFlags.put(elem, true);
                    }
                }
            }
        }
        return new ResolvedJsonModel(rawTextures, display, elements, rescaleFlags);
    }

    private static @Nullable JsonObject readModelJson(ResourceManager resources, ResourceLocation modelId) {
        Optional<Resource> res = Optional.empty();
        if ("hats".equals(modelId.getNamespace())
                && modelId.getPath().startsWith("item/")
                && !modelId.getPath().startsWith("item/skins/")) {
            String hatName = modelId.getPath().substring("item/".length());
            if (!hatName.isEmpty() && hatName.indexOf('/') < 0) {
                res = resources.getResource(ResourceLocation.fromNamespaceAndPath("hats", "skin_models/" + hatName + ".json"));
            }
        }
        if (res.isEmpty()) {
            res = resources.getResource(ResourceLocation.fromNamespaceAndPath(
                    modelId.getNamespace(), "models/" + modelId.getPath() + ".json"));
        }
        if (res.isEmpty()) {
            return null;
        }
        try (Reader reader = res.get().openAsReader()) {
            JsonElement parsed = JsonParser.parseReader(reader);
            return parsed != null && parsed.isJsonObject() ? parsed.getAsJsonObject() : null;
        } catch (Exception ex) {
            return null;
        }
    }

    private static @Nullable ResourceLocation resolveTextureVar(String key, Map<String, String> map) {
        String cur = map.get(key);
        for (int depth = 0; depth < 16 && cur != null; depth++) {
            if (!cur.startsWith("#")) {
                return ResourceLocation.tryParse(cur);
            }
            cur = map.get(cur.substring(1));
        }
        return null;
    }

    private static float[] defaultFaceUv(Direction dir, float[] from, float[] to) {
        return switch (dir) {
            case DOWN -> new float[]{from[0], 16.0F - to[2], to[0], 16.0F - from[2]};
            case UP -> new float[]{from[0], from[2], to[0], to[2]};
            case NORTH -> new float[]{16.0F - to[0], 16.0F - to[1], 16.0F - from[0], 16.0F - from[1]};
            case SOUTH -> new float[]{from[0], 16.0F - to[1], to[0], 16.0F - from[1]};
            case WEST -> new float[]{from[2], 16.0F - to[1], to[2], 16.0F - from[1]};
            case EAST -> new float[]{16.0F - to[2], 16.0F - to[1], 16.0F - from[2], 16.0F - from[1]};
        };
    }

    private static ItemTransforms buildItemTransforms(Map<String, JsonObject> display) {
        if (display.isEmpty()) {
            return ItemTransforms.NO_TRANSFORMS;
        }
        ItemTransform tpRight = parseTransform(display.get("thirdperson_righthand"));
        ItemTransform tpLeft = display.containsKey("thirdperson_lefthand")
                ? parseTransform(display.get("thirdperson_lefthand")) : tpRight;
        ItemTransform fpRight = parseTransform(display.get("firstperson_righthand"));
        ItemTransform fpLeft = display.containsKey("firstperson_lefthand")
                ? parseTransform(display.get("firstperson_lefthand")) : fpRight;
        ItemTransform head = parseTransform(display.get("head"));
        ItemTransform gui = parseTransform(display.get("gui"));
        ItemTransform ground = parseTransform(display.get("ground"));
        ItemTransform fixed = parseTransform(display.get("fixed"));
        return new ItemTransforms(tpLeft, tpRight, fpLeft, fpRight, head, gui, ground, fixed);
    }

    private static ItemTransform parseTransform(@Nullable JsonObject obj) {
        if (obj == null) {
            return ItemTransform.NO_TRANSFORM;
        }
        float[] rot = readFloats(obj.get("rotation"), 3, 0.0F);
        float[] trans = readFloats(obj.get("translation"), 3, 0.0F);
        float[] scale = readFloats(obj.get("scale"), 3, 1.0F);
        Vector3f t = new Vector3f(
                Mth.clamp(trans[0] * 0.0625F, -5.0F, 5.0F),
                Mth.clamp(trans[1] * 0.0625F, -5.0F, 5.0F),
                Mth.clamp(trans[2] * 0.0625F, -5.0F, 5.0F));
        Vector3f s = new Vector3f(
                Mth.clamp(scale[0], -4.0F, 4.0F),
                Mth.clamp(scale[1], -4.0F, 4.0F),
                Mth.clamp(scale[2], -4.0F, 4.0F));
        return new ItemTransform(new Vector3f(rot[0], rot[1], rot[2]), t, s);
    }

    private static float[] readFloats(@Nullable JsonElement el, int size, float fallback) {
        float[] out = new float[size];
        Arrays.fill(out, fallback);
        if (el != null && el.isJsonArray()) {
            JsonArray arr = el.getAsJsonArray();
            for (int i = 0; i < Math.min(size, arr.size()); i++) {
                out[i] = arr.get(i).getAsFloat();
            }
        }
        return out;
    }

    private static float readFloat(@Nullable JsonElement el, float fallback) {
        return el != null && el.isJsonPrimitive() ? el.getAsFloat() : fallback;
    }

    private static @Nullable AnimMeta readAnimMeta(
            ResourceManager resources, ResourceLocation pngLoc, int width, int height) {
        if (width <= 0 || height <= width) {
            return null;
        }
        ResourceLocation mcmetaLoc = pngLoc.withPath(pngLoc.getPath() + ".mcmeta");
        var res = resources.getResource(mcmetaLoc);
        if (res.isEmpty()) {
            return null;
        }
        int frameTime = 1;
        int frameHeight = width;
        List<int[]> schedule = null;
        try (Reader reader = res.get().openAsReader()) {
            JsonObject root = JsonParser.parseReader(reader).getAsJsonObject();
            if (root.has("animation") && root.get("animation").isJsonObject()) {
                JsonObject anim = root.getAsJsonObject("animation");
                if (anim.has("frametime")) {
                    frameTime = Math.max(1, anim.get("frametime").getAsInt());
                }
                if (anim.has("height") && anim.has("width")) {
                    int mw = Math.max(1, anim.get("width").getAsInt());
                    int mh = Math.max(1, anim.get("height").getAsInt());
                    frameHeight = Math.max(1, (int) Math.round((double) width * mh / mw));
                }
                if (anim.has("frames") && anim.get("frames").isJsonArray()) {
                    schedule = new ArrayList<>();
                    for (JsonElement fe : anim.getAsJsonArray("frames")) {
                        if (fe.isJsonPrimitive()) {
                            schedule.add(new int[]{fe.getAsInt(), frameTime});
                        } else if (fe.isJsonObject()) {
                            JsonObject fo = fe.getAsJsonObject();
                            int fi = fo.has("index") ? fo.get("index").getAsInt() : 0;
                            int ft = fo.has("time") ? Math.max(1, fo.get("time").getAsInt()) : frameTime;
                            schedule.add(new int[]{fi, ft});
                        }
                    }
                }
            }
        } catch (Exception ignored) {
        }
        int frameCount = Math.max(1, height / Math.max(1, frameHeight));
        if (frameCount <= 1) {
            return null;
        }
        if (schedule == null || schedule.isEmpty()) {
            schedule = new ArrayList<>(frameCount);
            for (int i = 0; i < frameCount; i++) {
                schedule.add(new int[]{i, frameTime});
            }
        }
        int totalTicks = 0;
        for (int[] entry : schedule) {
            totalTicks += Math.max(1, entry[1]);
        }
        return new AnimMeta(frameCount, Math.max(1, totalTicks), schedule);
    }

    // ---- Internal asset types ----

    private record AnimMeta(int frameCount, int totalTicks, List<int[]> schedule) {
        int frameAtTick(long tick) {
            int pos = (int) Math.floorMod(tick, totalTicks);
            int acc = 0;
            for (int[] s : schedule) {
                acc += Math.max(1, s[1]);
                if (pos < acc) {
                    return Math.floorMod(s[0], frameCount);
                }
            }
            return 0;
        }
    }

    private static final class FloatBuilder {
        private float[] buf = new float[256];
        private int size;

        void add(float a, float b, float c) {
            ensure(3);
            buf[size++] = a;
            buf[size++] = b;
            buf[size++] = c;
        }

        void add(float a, float b, float c, float d, float e) {
            ensure(5);
            buf[size++] = a;
            buf[size++] = b;
            buf[size++] = c;
            buf[size++] = d;
            buf[size++] = e;
        }

        private void ensure(int extra) {
            if (size + extra > buf.length) {
                buf = Arrays.copyOf(buf, Math.max(buf.length * 2, size + extra));
            }
        }

        float[] toArray() {
            return Arrays.copyOf(buf, size);
        }
    }

    private static final class PreparedBatch {
        final float[] quads;
        final ResourceLocation dynTexId;
        NativeImage colorImage;
        final @Nullable ResourceLocation dynEmissiveId;
        @Nullable NativeImage emissiveImage;
        final @Nullable AnimMeta anim;

        PreparedBatch(float[] quads, ResourceLocation dynTexId, NativeImage colorImage,
                      @Nullable ResourceLocation dynEmissiveId, @Nullable NativeImage emissiveImage,
                      @Nullable AnimMeta anim) {
            this.quads = quads;
            this.dynTexId = dynTexId;
            this.colorImage = colorImage;
            this.dynEmissiveId = dynEmissiveId;
            this.emissiveImage = emissiveImage;
            this.anim = anim;
        }

        void closeImages() {
            if (colorImage != null) {
                colorImage.close();
                colorImage = null;
            }
            if (emissiveImage != null) {
                emissiveImage.close();
                emissiveImage = null;
            }
        }
    }

    private static final class RenderBatch {
        final float[] quads;
        final ResourceLocation dynTexId;
        final boolean translucent;
        final RenderType renderType;
        final @Nullable ResourceLocation dynEmissiveId;
        final @Nullable RenderType emissiveRenderType;
        final @Nullable AnimMeta anim;
        private @Nullable RenderType opacityTranslucentRenderType;

        RenderBatch(
                float[] quads,
                ResourceLocation dynTexId,
                boolean translucent,
                RenderType renderType,
                @Nullable ResourceLocation dynEmissiveId,
                @Nullable RenderType emissiveRenderType,
                @Nullable AnimMeta anim) {
            this.quads = quads;
            this.dynTexId = dynTexId;
            this.translucent = translucent;
            this.renderType = renderType;
            this.dynEmissiveId = dynEmissiveId;
            this.emissiveRenderType = emissiveRenderType;
            this.anim = anim;
        }

        RenderType renderTypeForOpacity(boolean forceTranslucent) {
            if (!forceTranslucent || translucent) {
                return renderType;
            }
            RenderType cached = opacityTranslucentRenderType;
            if (cached == null) {
                cached = com.habitrain.lottery.api.skin.client.asset.SkinRenderTypes
                        .entityTranslucentNoDepthWrite(dynTexId);
                opacityTranslucentRenderType = cached;
            }
            return cached;
        }
    }

    private static final class PreparedMesh implements PreparedAsset<MeshAsset> {
        private final List<PreparedBatch> batches;
        private final ItemTransforms baseTransforms;
        private final ItemTransforms inHandTransforms;
        private final AABB localBounds;
        private final long vramBytes;
        private final long heapBytes;

        PreparedMesh(List<PreparedBatch> batches, ItemTransforms baseTransforms,
                     ItemTransforms inHandTransforms, AABB localBounds, long vramBytes, long heapBytes) {
            this.batches = batches;
            this.baseTransforms = baseTransforms;
            this.inHandTransforms = inHandTransforms;
            this.localBounds = localBounds;
            this.vramBytes = vramBytes;
            this.heapBytes = heapBytes;
        }

        @Override
        public MeshAsset commitOnRenderThread(TextureManager textures) {
            RenderBatch[] committed = new RenderBatch[batches.size()];
            for (int i = 0; i < batches.size(); i++) {
                PreparedBatch pb = batches.get(i);
                boolean translucent = com.habitrain.lottery.api.skin.client.asset.SkinRenderTypes
                        .hasVisiblePartialAlpha(pb.colorImage);
                textures.register(pb.dynTexId, new DynamicTexture(pb.colorImage));
                pb.colorImage = null;
                RenderType emissiveRt = null;
                if (pb.dynEmissiveId != null && pb.emissiveImage != null) {
                    textures.register(pb.dynEmissiveId, new DynamicTexture(pb.emissiveImage));
                    pb.emissiveImage = null;
                    emissiveRt = RenderType.entityTranslucentEmissive(pb.dynEmissiveId);
                }
                RenderType mainRt = translucent
                        ? com.habitrain.lottery.api.skin.client.asset.SkinRenderTypes
                                .entityTranslucentNoDepthWrite(pb.dynTexId)
                        : RenderType.entityCutoutNoCull(pb.dynTexId);
                committed[i] = new RenderBatch(
                        pb.quads, pb.dynTexId, translucent, mainRt,
                        pb.dynEmissiveId, emissiveRt, pb.anim);
            }
            return new MeshAsset(committed, baseTransforms, inHandTransforms, localBounds, vramBytes, heapBytes);
        }

        @Override
        public long estimatedUploadBytes() {
            return vramBytes;
        }

        @Override
        public void close() {
            for (PreparedBatch pb : batches) {
                pb.closeImages();
            }
        }
    }

    static final class MeshAsset implements ManagedSkinAsset {
        final RenderBatch[] batches;
        final ItemTransforms baseTransforms;
        final ItemTransforms inHandTransforms;
        final AABB localBounds;
        final long vramBytes;
        final long heapBytes;

        MeshAsset(RenderBatch[] batches, ItemTransforms baseTransforms, ItemTransforms inHandTransforms,
                  AABB localBounds, long vramBytes, long heapBytes) {
            this.batches = batches;
            this.baseTransforms = baseTransforms;
            this.inHandTransforms = inHandTransforms;
            this.localBounds = localBounds;
            this.vramBytes = vramBytes;
            this.heapBytes = heapBytes;
        }

        @Override
        public long estimatedVramBytes() {
            return vramBytes;
        }

        @Override
        public long estimatedHeapBytes() {
            return heapBytes;
        }

        @Override
        public void unload(TextureManager textures) {
            for (RenderBatch batch : batches) {
                textures.release(batch.dynTexId);
                if (batch.dynEmissiveId != null) {
                    textures.release(batch.dynEmissiveId);
                }
            }
        }
    }

    static final class ProxyModel implements BakedModel, SkinBoundsProvider {
        final BakedModel base;
        final String skinEntry;
        final boolean inHand;

        ProxyModel(BakedModel base, String skinEntry, boolean inHand) {
            this.base = base;
            this.skinEntry = skinEntry;
            this.inHand = inHand;
        }

        @Override
        public @Nullable AABB localBounds() {
            MeshAsset asset = SkinAssetApi.getIfReady(skinEntry, MeshAsset.class);
            return asset == null ? null : asset.localBounds;
        }

        @Override
        public List<BakedQuad> getQuads(@Nullable BlockState state, @Nullable Direction side, RandomSource rand) {
            return List.of();
        }

        @Override public boolean useAmbientOcclusion() { return base.useAmbientOcclusion(); }
        @Override public boolean isGui3d() { return true; }
        @Override public boolean usesBlockLight() { return base.usesBlockLight(); }
        @Override public boolean isCustomRenderer() { return false; }
        @Override public TextureAtlasSprite getParticleIcon() { return base.getParticleIcon(); }
        @Override public ItemOverrides getOverrides() { return ItemOverrides.EMPTY; }

        @Override
        public ItemTransforms getTransforms() {
            MeshAsset asset = SkinAssetApi.getIfReady(skinEntry, MeshAsset.class);
            if (asset == null) {
                SkinAssetApi.requestLoad(skinEntry, LoadPriority.DYNAMIC);
                return base.getTransforms();
            }
            return inHand ? asset.inHandTransforms : asset.baseTransforms;
        }
    }
}
