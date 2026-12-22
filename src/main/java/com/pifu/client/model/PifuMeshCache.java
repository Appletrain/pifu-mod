package com.pifu.client.model;

import com.pifu.client.model.PifuGeometry.Element;
import com.pifu.client.model.PifuGeometry.Face;
import com.pifu.client.model.PifuGeometry.Mesh;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.CompletionException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicLong;
import java.util.function.BiFunction;
import java.util.function.Function;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 单个资源重载周期内的自建几何与模型包装缓存。
 *
 * <p>把网格表、有效变体别名解析、纹理解析上下文、共享已烘焙几何、每个有效模型变体的最近一次包装
 * 以及一次性失败日志记录收拢到同一个周期对象中：</p>
 * <ul>
 *   <li>相同规范网格 + 实际材质 + 图集上下文共享同一份 {@link PifuBakedGeometry}；</li>
 *   <li>每个可解析模型变体在 {@code lookupCache} 中最多只保留最近一次 {@link WrappedModelEntry}，
 *       基础模型实例动态变化时自动替换旧包装，避免 {@code BakedModel} 与 {@code BakedQuad} 无上限累积；</li>
 *   <li>纹理未就绪（精灵返回 {@code null} 或抛出异常）时不把半成品写入缓存，允许后续调用自动重试，
 *       且失败去重集合仅按已解析的 {@link ResourceLocation} 记录，绝不持有 {@link BakedModel} 实例；</li>
 *   <li>回调捕获各自所属的 {@link PifuMeshCache} 周期对象，旧周期退役后不会污染新周期缓存。</li>
 * </ul>
 */
public final class PifuMeshCache {

    private static final Logger LOGGER = LoggerFactory.getLogger("pifu/mesh");
    private static final String ITEM_PREFIX = "item/";

    /**
     * 共享几何缓存键：仅由当前周期内的规范网格标识、图集上下文和实际材质列表决定。
     * 不包含动态 {@link BakedModel}、每次创建的纹理查询函数或未经验证的任意资源 ID。
     */
    public record GeometryKey(
            ResourceLocation canonicalMeshId,
            ResourceLocation atlasLocation,
            List<Material> materials) {
        public GeometryKey {
            Objects.requireNonNull(canonicalMeshId, "canonicalMeshId");
            Objects.requireNonNull(atlasLocation, "atlasLocation");
            Objects.requireNonNull(materials, "materials");
            materials = List.copyOf(materials);
        }
    }

    /** 每个有效模型变体当前持有的最近一次包装记录。 */
    public record WrappedModelEntry(BakedModel source, GeometryKey geometryKey, BakedModel wrapped) {
        public WrappedModelEntry {
            Objects.requireNonNull(source, "source");
            Objects.requireNonNull(geometryKey, "geometryKey");
            Objects.requireNonNull(wrapped, "wrapped");
        }
    }

    /** 预解析的有效模型变体（覆盖原始 ID、{@code item/} 前缀与 {@code _in_hand} 手持别名）。 */
    public record ResolvedVariant(
            ResourceLocation variantId,
            ResourceLocation canonicalMeshId,
            Mesh mesh,
            GeometryKey defaultGeometryKey) {
    }

    /** 缓存运行期观测快照：区分当前持有条目数与周期累计计数。 */
    public record StatsSnapshot(
            long cycleId,
            int meshCount,
            int validVariantCount,
            int geometryCacheSize,
            int lookupCacheSize,
            int failedVariantCount,
            long geometryBuildCount,
            long wrapperCreatedCount,
            long wrapperReplacedCount,
            long failureCount) {
    }

    private record InFlightBuild(long ownerThreadId, CompletableFuture<PifuBakedGeometry> future) {
    }

    private static final class TextureNotReadyException extends RuntimeException {
        TextureNotReadyException(String message) {
            super(message);
        }
    }

    private final long cycleId;
    private final Map<ResourceLocation, Mesh> meshes;
    private final Map<ResourceLocation, ResolvedVariant> variants;
    private final BiFunction<BakedModel, PifuBakedGeometry, BakedModel> modelWrapper;
    private final Function<Material, TextureAtlasSprite> fallbackSpriteGetter;

    private volatile Function<Material, TextureAtlasSprite> spriteGetter;
    private volatile boolean retired;

    private final ConcurrentHashMap<GeometryKey, PifuBakedGeometry> geometryCache = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<GeometryKey, InFlightBuild> inFlightGeometry = new ConcurrentHashMap<>();
    private final ConcurrentHashMap<ResourceLocation, WrappedModelEntry> lookupCache = new ConcurrentHashMap<>();
    private final Set<ResourceLocation> failedIds = ConcurrentHashMap.newKeySet();
    private final Set<ResourceLocation> announcedIds = ConcurrentHashMap.newKeySet();

    private final AtomicLong geometryBuildCount = new AtomicLong();
    private final AtomicLong wrapperCreatedCount = new AtomicLong();
    private final AtomicLong wrapperReplacedCount = new AtomicLong();
    private final AtomicLong failureCount = new AtomicLong();

    public PifuMeshCache(
            long cycleId,
            Map<ResourceLocation, Mesh> meshes,
            BiFunction<BakedModel, PifuBakedGeometry, BakedModel> modelWrapper) {
        this(cycleId, meshes, modelWrapper, Material::sprite);
    }

    public PifuMeshCache(
            long cycleId,
            Map<ResourceLocation, Mesh> meshes,
            BiFunction<BakedModel, PifuBakedGeometry, BakedModel> modelWrapper,
            Function<Material, TextureAtlasSprite> fallbackSpriteGetter) {
        this.cycleId = cycleId;
        this.meshes = copyMeshes(meshes);
        this.variants = buildVariantIndex(this.meshes);
        this.modelWrapper = Objects.requireNonNull(modelWrapper, "modelWrapper");
        this.fallbackSpriteGetter = Objects.requireNonNull(fallbackSpriteGetter, "fallbackSpriteGetter");
    }

    public static PifuMeshCache empty(BiFunction<BakedModel, PifuBakedGeometry, BakedModel> modelWrapper) {
        return new PifuMeshCache(0L, Map.of(), modelWrapper);
    }

    public long cycleId() {
        return cycleId;
    }

    public boolean isEmpty() {
        return meshes.isEmpty();
    }

    public boolean isRetired() {
        return retired;
    }

    public Set<ResourceLocation> canonicalMeshIds() {
        return meshes.keySet();
    }

    public int meshCount() {
        return meshes.size();
    }

    public int validVariantCount() {
        return variants.size();
    }

    /** 绑定本周期在烘焙阶段拿到的贴图查询器（仅写入当前周期对象，不跨周期共享）。 */
    public void bindSpriteGetter(Function<Material, TextureAtlasSprite> getter) {
        if (getter != null && !retired) {
            this.spriteGetter = getter;
        }
    }

    /** 解析已注册的模型变体（支持原始 ID、{@code item/} 与 {@code _in_hand} 别名）；未知 ID 返回 {@code null}。 */
    public ResolvedVariant resolveVariant(ResourceLocation id) {
        if (id == null || variants.isEmpty()) {
            return null;
        }
        return variants.get(id);
    }

    /** 构造给定已验证变体在指定图集与材质覆写下的 {@link GeometryKey}。 */
    public GeometryKey resolveGeometryKey(
            ResolvedVariant variant,
            ResourceLocation atlasLocation,
            Map<ResourceLocation, Material> materialOverrides) {
        Objects.requireNonNull(variant, "variant");
        ResourceLocation effectiveAtlas = atlasLocation == null ? TextureAtlas.LOCATION_BLOCKS : atlasLocation;
        boolean hasOverrides = materialOverrides != null && !materialOverrides.isEmpty();
        if (!hasOverrides && TextureAtlas.LOCATION_BLOCKS.equals(effectiveAtlas)) {
            return variant.defaultGeometryKey();
        }
        return new GeometryKey(
                variant.canonicalMeshId(),
                effectiveAtlas,
                collectFaceMaterials(variant.mesh(), effectiveAtlas, materialOverrides));
    }

    /**
     * 获取或首次烘焙共享几何。
     *
     * <p>{@code modifyModelAfterBake} 与 {@code wrapLookup} 共用此入口：
     * 同一 {@link GeometryKey} 的并发首次构建通过单飞槽位协调，只发布一份完整结果，
     * 且在调用外部 {@code textureGetter} 时不持有任何全局锁或 {@link ConcurrentHashMap} 桶锁。</p>
     */
    public PifuBakedGeometry getOrBakeGeometry(
            GeometryKey key,
            Mesh mesh,
            Map<ResourceLocation, Material> materialOverrides,
            Function<Material, TextureAtlasSprite> explicitGetter) {
        Objects.requireNonNull(key, "key");
        Objects.requireNonNull(mesh, "mesh");

        PifuBakedGeometry ready = geometryCache.get(key);
        if (ready != null) {
            return ready;
        }

        Function<Material, TextureAtlasSprite> effectiveGetter = chooseSpriteGetter(explicitGetter);
        long currentThread = Thread.currentThread().threadId();
        InFlightBuild ownBuild = new InFlightBuild(currentThread, new CompletableFuture<>());
        InFlightBuild existingBuild = inFlightGeometry.putIfAbsent(key, ownBuild);

        if (existingBuild == null) {
            try {
                PifuBakedGeometry baked = PifuBakedGeometry.bake(
                        mesh, key.atlasLocation(), materialOverrides, effectiveGetter);
                if (baked.skippedFaces() > 0) {
                    throw new TextureNotReadyException(
                            "Skipped " + baked.skippedFaces() + " face(s) because sprite was null");
                }
                if (!retired) {
                    PifuBakedGeometry prior = geometryCache.putIfAbsent(key, baked);
                    if (prior != null) {
                        baked = prior;
                    } else {
                        geometryBuildCount.incrementAndGet();
                    }
                    if (retired) {
                        geometryCache.remove(key);
                    }
                } else {
                    geometryBuildCount.incrementAndGet();
                }
                ownBuild.future().complete(baked);
                return baked;
            } catch (Throwable failure) {
                ownBuild.future().completeExceptionally(failure);
                throw failure;
            } finally {
                inFlightGeometry.remove(key, ownBuild);
            }
        }

        if (existingBuild.ownerThreadId() == currentThread) {
            throw new IllegalStateException("Recursive geometry bake detected for " + key.canonicalMeshId());
        }
        try {
            return existingBuild.future().join();
        } catch (CompletionException completion) {
            Throwable cause = completion.getCause();
            if (cause instanceof RuntimeException runtime) {
                throw runtime;
            }
            if (cause instanceof Error err) {
                throw err;
            }
            throw completion;
        }
    }

    /**
     * 加载期 {@code modifyModelAfterBake} 入口：使用当前周期共享几何包装烘焙产物。
     * 失败或贴图未就绪时回落到原 {@code model}，不写入坏缓存。
     */
    public BakedModel wrapAfterBake(
            BakedModel model,
            ResourceLocation resourceId,
            Function<Material, TextureAtlasSprite> bakeTextureGetter) {
        bindSpriteGetter(bakeTextureGetter);
        if (resourceId == null || model == null || retired || meshes.isEmpty()) {
            return model;
        }
        if (PifuMeshModels.containsPifuMesh(model)) {
            return model;
        }
        ResolvedVariant variant = resolveBakeVariant(resourceId);
        if (variant == null) {
            return model;
        }
        try {
            PifuBakedGeometry geometry = getOrBakeGeometry(
                    variant.defaultGeometryKey(), variant.mesh(), Map.of(), bakeTextureGetter);
            BakedModel wrapped = modelWrapper.apply(model, geometry);
            wrapperCreatedCount.incrementAndGet();
            if (!retired && announcedIds.add(variant.variantId())) {
                LOGGER.info("[pifu] 自建几何已接管 {}：{} 个元素 / {} 个四边形（作者原值，不受 vanilla 旋转/角度限制）",
                        resourceId, variant.mesh().elements().size(), geometry.quadCount());
            }
            return wrapped;
        } catch (RuntimeException error) {
            recordFailure(variant.variantId(), "模型 " + resourceId + " 的自建几何 bake 失败，回落到 vanilla 模型", error);
            return model;
        }
    }

    /**
     * 运行期查表包装入口（默认方块图集与网格自身材质）。
     *
     * @return 包装后的模型；若无需包装、已包含 {@link PifuMeshModel} 或贴图未就绪，则返回 {@code null}
     */
    public BakedModel wrapLookup(ResourceLocation id, BakedModel model) {
        return wrapLookup(id, model, TextureAtlas.LOCATION_BLOCKS, Map.of(), null);
    }

    /**
     * 运行期查表包装入口（支持指定图集上下文、材质覆写与显式贴图查询函数）。
     */
    public BakedModel wrapLookup(
            ResourceLocation id,
            BakedModel model,
            ResourceLocation atlasLocation,
            Map<ResourceLocation, Material> materialOverrides,
            Function<Material, TextureAtlasSprite> explicitGetter) {
        if (id == null || model == null || retired || meshes.isEmpty()) {
            return null;
        }
        if (PifuMeshModels.containsPifuMesh(model)) {
            return null;
        }
        ResolvedVariant variant = resolveVariant(id);
        if (variant == null) {
            return null;
        }

        ResourceLocation variantKey = variant.variantId();
        GeometryKey geometryKey = resolveGeometryKey(variant, atlasLocation, materialOverrides);
        WrappedModelEntry cached = lookupCache.get(variantKey);
        if (cached != null && cached.source() == model && cached.geometryKey().equals(geometryKey)) {
            return cached.wrapped();
        }

        try {
            PifuBakedGeometry geometry = getOrBakeGeometry(
                    geometryKey, variant.mesh(), materialOverrides, explicitGetter);
            BakedModel wrapped = modelWrapper.apply(model, geometry);
            wrapperCreatedCount.incrementAndGet();
            if (!retired) {
                WrappedModelEntry nextEntry = new WrappedModelEntry(model, geometryKey, wrapped);
                WrappedModelEntry previous = lookupCache.put(variantKey, nextEntry);
                if (previous != null && previous.source() != model) {
                    wrapperReplacedCount.incrementAndGet();
                }
                if (retired) {
                    lookupCache.remove(variantKey);
                }
            }
            return wrapped;
        } catch (RuntimeException error) {
            recordFailure(variantKey, "查表包装 " + id + " 的自建几何失败，保留 vanilla 模型", error);
            return null;
        }
    }

    /** 退出世界时释放会话特有的动态模型包装与失败记录，保留当前资源包的共享几何。 */
    public void clearSessionCaches() {
        lookupCache.clear();
        failedIds.clear();
    }

    /** 退役并清空整个资源周期持有的全部引用（用于资源重载切换、重载失败清理和客户端关闭）。 */
    public void retire() {
        retired = true;
        spriteGetter = null;
        lookupCache.clear();
        geometryCache.clear();
        inFlightGeometry.clear();
        failedIds.clear();
        announcedIds.clear();
    }

    public int geometryCacheSize() {
        return geometryCache.size();
    }

    public int lookupCacheSize() {
        return lookupCache.size();
    }

    public int failedVariantCount() {
        return failedIds.size();
    }

    public long geometryBuildCount() {
        return geometryBuildCount.get();
    }

    public long wrapperCreatedCount() {
        return wrapperCreatedCount.get();
    }

    public long wrapperReplacedCount() {
        return wrapperReplacedCount.get();
    }

    public long failureCount() {
        return failureCount.get();
    }

    public StatsSnapshot snapshot() {
        return new StatsSnapshot(
                cycleId,
                meshes.size(),
                variants.size(),
                geometryCache.size(),
                lookupCache.size(),
                failedIds.size(),
                geometryBuildCount.get(),
                wrapperCreatedCount.get(),
                wrapperReplacedCount.get(),
                failureCount.get());
    }

    /** 供测试检查失败去重集合中记录的键（仅含已解析的 {@link ResourceLocation}，不含任何模型对象）。 */
    Set<ResourceLocation> failedVariantIdsView() {
        return Collections.unmodifiableSet(failedIds);
    }

    /** 供测试检查当前周期持有的全部已烘焙几何快照。 */
    Map<GeometryKey, PifuBakedGeometry> geometryEntriesView() {
        return Collections.unmodifiableMap(geometryCache);
    }

    /** 供测试检查当前周期持有的全部最近包装快照。 */
    Map<ResourceLocation, WrappedModelEntry> lookupEntriesView() {
        return Collections.unmodifiableMap(lookupCache);
    }

    private ResolvedVariant resolveBakeVariant(ResourceLocation resourceId) {
        if (meshes.containsKey(resourceId) || PifuMeshModels.isInHandVariantId(resourceId)) {
            return variants.get(resourceId);
        }
        return null;
    }

    private Function<Material, TextureAtlasSprite> chooseSpriteGetter(
            Function<Material, TextureAtlasSprite> explicitGetter) {
        if (explicitGetter != null) {
            return explicitGetter;
        }
        Function<Material, TextureAtlasSprite> bound = this.spriteGetter;
        return bound != null ? bound : this.fallbackSpriteGetter;
    }

    private void recordFailure(ResourceLocation resolvedVariantId, String prefix, RuntimeException error) {
        failureCount.incrementAndGet();
        if (!retired && failedIds.add(resolvedVariantId)) {
            LOGGER.warn("[pifu] {}：{}", prefix, error.toString());
            if (retired) {
                failedIds.remove(resolvedVariantId);
            }
        }
    }

    private static Map<ResourceLocation, Mesh> copyMeshes(Map<ResourceLocation, Mesh> rawMeshes) {
        if (rawMeshes == null || rawMeshes.isEmpty()) {
            return Map.of();
        }
        Map<ResourceLocation, Mesh> copy = new LinkedHashMap<>(rawMeshes.size());
        for (Map.Entry<ResourceLocation, Mesh> entry : rawMeshes.entrySet()) {
            if (entry.getKey() != null && entry.getValue() != null) {
                copy.put(entry.getKey(), entry.getValue());
            }
        }
        return Collections.unmodifiableMap(copy);
    }

    private static Map<ResourceLocation, ResolvedVariant> buildVariantIndex(Map<ResourceLocation, Mesh> meshes) {
        if (meshes.isEmpty()) {
            return Map.of();
        }
        Map<ResourceLocation, GeometryKey> defaultKeys = new LinkedHashMap<>(meshes.size());
        for (Map.Entry<ResourceLocation, Mesh> entry : meshes.entrySet()) {
            ResourceLocation canonicalId = entry.getKey();
            Mesh mesh = entry.getValue();
            List<Material> materials = collectFaceMaterials(mesh, TextureAtlas.LOCATION_BLOCKS, Map.of());
            defaultKeys.put(canonicalId, new GeometryKey(canonicalId, TextureAtlas.LOCATION_BLOCKS, materials));
        }

        Map<ResourceLocation, ResolvedVariant> index = new LinkedHashMap<>(meshes.size() * 4);

        // 优先级 1：精确匹配几何表中的规范模型 ID（如 hats:item/<name>）
        for (Map.Entry<ResourceLocation, Mesh> entry : meshes.entrySet()) {
            ResourceLocation id = entry.getKey();
            index.put(id, new ResolvedVariant(id, id, entry.getValue(), defaultKeys.get(id)));
        }

        // 优先级 2：去掉 item/ 前缀的查表 ID（如 hats:<name>#inventory 的 id() = hats:<name>）
        for (Map.Entry<ResourceLocation, Mesh> entry : meshes.entrySet()) {
            ResourceLocation id = entry.getKey();
            String path = id.getPath();
            if (path.startsWith(ITEM_PREFIX) && path.length() > ITEM_PREFIX.length()) {
                String barePath = path.substring(ITEM_PREFIX.length());
                if (ResourceLocation.isValidPath(barePath)) {
                    ResourceLocation alias = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), barePath);
                    index.putIfAbsent(alias, new ResolvedVariant(alias, id, entry.getValue(), defaultKeys.get(id)));
                }
            }
        }

        // 优先级 3：带 _in_hand 后缀的模型文件 ID（如 starrailexpress:item/skins/bat/<id>_in_hand）
        for (Map.Entry<ResourceLocation, Mesh> entry : meshes.entrySet()) {
            ResourceLocation id = entry.getKey();
            if (!PifuMeshModels.isInHandVariantId(id)) {
                String inHandPath = id.getPath() + PifuMeshModels.IN_HAND_SUFFIX;
                if (ResourceLocation.isValidPath(inHandPath)) {
                    ResourceLocation alias = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), inHandPath);
                    index.putIfAbsent(alias, new ResolvedVariant(alias, id, entry.getValue(), defaultKeys.get(id)));
                }
            }
        }

        // 优先级 4：去掉 item/ 前缀且带 _in_hand 后缀的查表 ID
        for (Map.Entry<ResourceLocation, Mesh> entry : meshes.entrySet()) {
            ResourceLocation id = entry.getKey();
            String path = id.getPath();
            if (path.startsWith(ITEM_PREFIX)
                    && path.length() > ITEM_PREFIX.length()
                    && !PifuMeshModels.isInHandVariantId(id)) {
                String bareInHand = path.substring(ITEM_PREFIX.length()) + PifuMeshModels.IN_HAND_SUFFIX;
                if (ResourceLocation.isValidPath(bareInHand)) {
                    ResourceLocation alias = ResourceLocation.fromNamespaceAndPath(id.getNamespace(), bareInHand);
                    index.putIfAbsent(alias, new ResolvedVariant(alias, id, entry.getValue(), defaultKeys.get(id)));
                }
            }
        }

        return Collections.unmodifiableMap(index);
    }

    private static List<Material> collectFaceMaterials(
            Mesh mesh,
            ResourceLocation atlasLocation,
            Map<ResourceLocation, Material> materialOverrides) {
        Set<Material> orderedMaterials = new LinkedHashSet<>();
        for (Element element : mesh.elements()) {
            for (Face face : element.faces().values()) {
                orderedMaterials.add(
                        PifuBakedGeometry.resolveFaceMaterial(face.texture(), atlasLocation, materialOverrides));
            }
        }
        return List.copyOf(orderedMaterials);
    }
}
