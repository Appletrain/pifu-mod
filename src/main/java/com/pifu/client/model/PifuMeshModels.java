package com.pifu.client.model;

import java.lang.reflect.Constructor;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicLong;
import java.util.concurrent.atomic.AtomicReference;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientLifecycleEvents;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.ResourceReloadListenerKeys;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.profiling.ProfilerFiller;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 注册"作者原值几何"渲染：<b>基座照 vanilla，几何自己建</b>。
 *
 * <p>使用 {@link PreparableModelLoadingPlugin} 在资源准备阶段异步读取几何文件并创建独立的
 * {@link PifuMeshCache} 资源周期，待模型管理器在应用阶段（Apply Phase）准备并切换成功后，
 * 再将当前活动周期原子切换为新周期；若重载失败则保留旧周期继续工作。</p>
 *
 * <h2>隔离边界（重要）</h2>
 * <ul>
 *   <li>只接管 <b>几何文件里显式列出的 model id</b>（及对应的 {@code item/} 与 {@code _in_hand} 变体），
 *       其它模型一律原样返回，同装的其它资源包/皮肤包<b>零影响</b>；</li>
 *   <li>加载期 {@link ModelLoadingPlugin.Context#modifyModelAfterBake()} 与运行期 {@link #wrapLookup}
 *       共用同一资源周期的 {@link PifuMeshCache} 共享几何，每个变体在查表缓存中仅保留最近一次包装；</li>
 *   <li>加载回调只捕获并写入所属周期对象，重载切换后迟到的旧回调不会把旧面片或旧图集精灵写入新缓存。</li>
 * </ul>
 */
public final class PifuMeshModels {

    private static final Logger LOGGER = LoggerFactory.getLogger("pifu/mesh");

    /** 手持变体后缀：宿主用 {@code item/skins/<类型>/<id>_in_hand} 渲染手里的模型。 */
    static final String IN_HAND_SUFFIX = "_in_hand";

    /** 默认关闭的缓存定时诊断开关：{@code -Dpifu.debugMeshCache=true}。 */
    private static final boolean DEBUG_MESH_CACHE = Boolean.getBoolean("pifu.debugMeshCache");
    private static final long DEBUG_REPORT_INTERVAL_NANOS = TimeUnit.SECONDS.toNanos(60);

    private static final ResourceLocation RELOAD_COMMIT_LISTENER_ID =
            ResourceLocation.fromNamespaceAndPath("pifu", "mesh_cache_commit");

    private static final String CONTINUITY_EMISSIVE_CLASS =
            "me.pepperbell.continuity.client.model.EmissiveBakedModel";
    private static volatile Constructor<?> continuityEmissiveCtor;
    private static volatile boolean continuityEmissiveResolved;

    private static final AtomicBoolean REGISTERED = new AtomicBoolean(false);
    private static final AtomicLong CYCLE_SEQUENCE = new AtomicLong(0L);
    private static final AtomicReference<PifuMeshCache> ACTIVE_CYCLE =
            new AtomicReference<>(PifuMeshCache.empty(PifuMeshModels::wrapPreservingContinuity));
    private static final AtomicReference<PifuMeshCache> PENDING_CYCLE = new AtomicReference<>(null);
    private static volatile long lastDebugReportNanos = System.nanoTime();

    private PifuMeshModels() {
    }

    /**
     * 查表时包装：{@code ModelManager#getModel(ModelResourceLocation)} 返回的模型，如果它的 id 在当前活动几何表里，
     * 用当前周期共享的 {@link PifuBakedGeometry} 合成 {@link PifuMeshModel}（基座 + 自建几何）。
     *
     * <p>若传入的模型已经被 Continuity 包成了 {@code EmissiveBakedModel(inner)}，则拆出 {@code inner}
     * 先合成 {@code PifuMeshModel}，再把 {@code EmissiveBakedModel} 套回最外层 —— 保证基座与自建几何两部分
     * 都能走通 Continuity 的 {@code _e.png} 自发光通道（与 {@code modifyModelAfterBake} 行为完全一致）。</p>
     *
     * @return 包好的模型；不需要包装（没有几何 / 已经是我们的 / 还没准备好）时返回 {@code null}
     */
    public static BakedModel wrapLookup(ResourceLocation id, BakedModel model) {
        if (id == null || model == null) {
            return null;
        }
        return ACTIVE_CYCLE.get().wrapLookup(id, model);
    }

    /** 当前正在生效的资源周期缓存对象。 */
    public static PifuMeshCache activeCache() {
        return ACTIVE_CYCLE.get();
    }

    static boolean isInHandVariantId(ResourceLocation id) {
        return id != null && id.getPath().endsWith("_in_hand");
    }

    static boolean isRegisteredItemModel(ResourceLocation id) {
        if (id == null) {
            return false;
        }
        String path = id.getPath();
        if (!path.startsWith("item/")) {
            return false;
        }
        String itemPath = path.substring("item/".length());
        if (itemPath.isEmpty() || itemPath.indexOf('/') >= 0) {
            return false;
        }
        ResourceLocation itemId = ResourceLocation.tryBuild(id.getNamespace(), itemPath);
        return itemId != null && net.minecraft.core.registries.BuiltInRegistries.ITEM.containsKey(itemId);
    }

    static boolean containsPifuMesh(BakedModel model) {
        BakedModel current = model;
        for (int depth = 0; depth < 8 && current != null; depth++) {
            if (current instanceof PifuMeshModel) {
                return true;
            }
            if (current instanceof ForwardingBakedModel forwarding) {
                BakedModel inner = forwarding.getWrappedModel();
                if (inner == current) {
                    return false;
                }
                current = inner;
            } else {
                return false;
            }
        }
        return false;
    }

    static BakedModel wrapPreservingContinuity(BakedModel model, PifuBakedGeometry geometry) {
        if (containsPifuMesh(model)) {
            return model;
        }
        if (model instanceof ForwardingBakedModel forwarding
                && CONTINUITY_EMISSIVE_CLASS.equals(model.getClass().getName())) {
            BakedModel inner = forwarding.getWrappedModel();
            if (inner != null) {
                Constructor<?> ctor = resolveContinuityEmissiveCtor(model.getClass());
                if (ctor != null) {
                    try {
                        PifuMeshModel meshModel = new PifuMeshModel(inner, geometry);
                        return (BakedModel) ctor.newInstance(meshModel);
                    } catch (Throwable ignored) {
                        // 反射失败则退回普通包装（PifuMeshModel 已实现 FRAPI 转发兜底）
                    }
                }
            }
        }
        return new PifuMeshModel(model, geometry);
    }

    private static Constructor<?> resolveContinuityEmissiveCtor(Class<?> cls) {
        if (!continuityEmissiveResolved) {
            synchronized (PifuMeshModels.class) {
                if (!continuityEmissiveResolved) {
                    try {
                        continuityEmissiveCtor = cls.getConstructor(BakedModel.class);
                    } catch (Throwable ignored) {
                        continuityEmissiveCtor = null;
                    }
                    continuityEmissiveResolved = true;
                }
            }
        }
        return continuityEmissiveCtor;
    }

    public static void register() {
        if (!REGISTERED.compareAndSet(false, true)) {
            return;
        }

        PifuOnDemandMeshLoader.register();

        PreparableModelLoadingPlugin.register(
                (resourceManager, executor) ->
                        CompletableFuture.supplyAsync(
                                () -> com.habitrain.lottery.api.skin.client.asset.SkinAssetApi.isOnDemandEnabled()
                                        ? beginReloadCycle(Map.of())
                                        : beginReloadCycle(PifuGeometry.loadAll(resourceManager)),
                                executor),
                (cycle, context) -> {
                    if (cycle.isEmpty()) {
                        return;                                 // 按需模式或无几何文件：完全不参与启动期烘焙
                    }
                    // 仅对非注册物品自带模型（如 starrailexpress:item/skins/... 或 hats:item/skins/back/...）显式 addModels；
                    // 已在 BuiltInRegistries.ITEM 注册的 hats:item/<id> 已由原版自动烘焙为 #inventory，重复 addModels 会翻倍烘焙。
                    List<ResourceLocation> extraModels = new java.util.ArrayList<>();
                    for (ResourceLocation meshId : cycle.canonicalMeshIds()) {
                        if (!isRegisteredItemModel(meshId)) {
                            extraModels.add(meshId);
                        }
                    }
                    if (!extraModels.isEmpty()) {
                        context.addModels(extraModels);
                    }
                    context.modifyModelAfterBake().register((model, bakeContext) ->
                            cycle.wrapAfterBake(model, bakeContext.resourceId(), bakeContext.textureGetter()));
                });

        // 在 MODELS 应用成功后再正式提交待切换周期；若准备阶段任何监听器失败则跳过 apply，保留旧周期继续可用。
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                new IdentifiableResourceReloadListener() {
                    @Override
                    public ResourceLocation getFabricId() {
                        return RELOAD_COMMIT_LISTENER_ID;
                    }

                    @Override
                    public Collection<ResourceLocation> getFabricDependencies() {
                        return List.of(ResourceReloadListenerKeys.MODELS);
                    }

                    @Override
                    public CompletableFuture<Void> reload(
                            PreparationBarrier barrier,
                            ResourceManager resourceManager,
                            ProfilerFiller prepareProfiler,
                            ProfilerFiller applyProfiler,
                            Executor prepareExecutor,
                            Executor applyExecutor) {
                        return CompletableFuture.completedFuture(null)
                                .thenCompose(barrier::wait)
                                .thenRunAsync(PifuMeshModels::commitPendingReload, applyExecutor);
                    }
                });

        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> clearSessionCaches());
        ClientLifecycleEvents.CLIENT_STOPPING.register(client -> shutdown());

        if (DEBUG_MESH_CACHE) {
            lastDebugReportNanos = System.nanoTime();
            ClientTickEvents.END_CLIENT_TICK.register(client -> maybeLogDebugSummary(System.nanoTime()));
        }
    }

    /**
     * 开启一个新的待提交资源周期（Prepare 阶段调用）：不影响当前正在渲染的 {@link #ACTIVE_CYCLE}。
     */
    static PifuMeshCache beginReloadCycle(Map<ResourceLocation, PifuGeometry.Mesh> meshes) {
        long nextId = CYCLE_SEQUENCE.incrementAndGet();
        PifuMeshCache nextCycle = new PifuMeshCache(
                nextId, meshes, PifuMeshModels::wrapPreservingContinuity);
        PifuMeshCache supersededPending = PENDING_CYCLE.getAndSet(nextCycle);
        if (supersededPending != null && supersededPending != ACTIVE_CYCLE.get()) {
            supersededPending.retire();
        }
        return nextCycle;
    }

    /**
     * 提交新准备完成的资源周期（Apply 阶段调用）：切换当前引用并退役旧周期。
     */
    static PifuMeshCache commitPendingReload() {
        PifuMeshCache prepared = PENDING_CYCLE.getAndSet(null);
        if (prepared == null) {
            return ACTIVE_CYCLE.get();
        }
        PifuMeshCache previous = ACTIVE_CYCLE.getAndSet(prepared);
        if (previous != null && previous != prepared) {
            previous.retire();
        }
        if (!prepared.isEmpty()) {
            LOGGER.info("[pifu] 已接管 {} 个模型的自建几何（周期={}，有效变体={}，不受 vanilla 旋转/角度限制）；"
                            + "共享几何与单变体查表缓存已启用",
                    prepared.meshCount(), prepared.cycleId(), prepared.validVariantCount());
        }
        return prepared;
    }

    /**
     * 放弃未完成的待提交重载周期（重载失败回滚时调用）：退役待提交周期，保留原 {@link #ACTIVE_CYCLE}。
     */
    static void abortPendingReload() {
        PifuMeshCache aborted = PENDING_CYCLE.getAndSet(null);
        if (aborted != null && aborted != ACTIVE_CYCLE.get()) {
            aborted.retire();
        }
    }

    /** 退出世界时释放当前周期内会话特有的动态模型包装引用。 */
    public static void clearSessionCaches() {
        ACTIVE_CYCLE.get().clearSessionCaches();
    }

    /** 客户端关闭时释放所有活动与待提交周期持有的全部引用。 */
    public static void shutdown() {
        PifuMeshCache pending = PENDING_CYCLE.getAndSet(null);
        if (pending != null) {
            pending.retire();
        }
        PifuMeshCache empty = PifuMeshCache.empty(PifuMeshModels::wrapPreservingContinuity);
        PifuMeshCache active = ACTIVE_CYCLE.getAndSet(empty);
        if (active != null) {
            active.retire();
        }
    }

    static void maybeLogDebugSummary(long nowNanos) {
        long previous = lastDebugReportNanos;
        if (nowNanos - previous < DEBUG_REPORT_INTERVAL_NANOS) {
            return;
        }
        lastDebugReportNanos = nowNanos;
        logDebugSummary(ACTIVE_CYCLE.get().snapshot());
    }

    static void logDebugSummary(PifuMeshCache.StatsSnapshot snapshot) {
        LOGGER.info("[pifu] 模型缓存摘要：周期={}，原始网格={}，有效变体={} | 当前持有[几何缓存={}，包装缓存={}，失败变体={}]"
                        + " | 累计[几何构建={}，包装创建={}，包装替换={}，失败次数={}]",
                snapshot.cycleId(),
                snapshot.meshCount(),
                snapshot.validVariantCount(),
                snapshot.geometryCacheSize(),
                snapshot.lookupCacheSize(),
                snapshot.failedVariantCount(),
                snapshot.geometryBuildCount(),
                snapshot.wrapperCreatedCount(),
                snapshot.wrapperReplacedCount(),
                snapshot.failureCount());
    }
}
