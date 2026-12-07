package com.pifu.client.model;

import java.lang.reflect.Constructor;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.Function;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 注册"作者原值几何"渲染：<b>基座照 vanilla，几何自己建</b>。
 *
 * <p>做法照抄哈比列车皮肤包 {@code habitrain_skins}（{@code ClawMeshModel}）：用
 * {@link PreparableModelLoadingPlugin} 在资源重载时异步读我们自己的几何文件，再用
 * {@link ModelLoadingPlugin.Context#modifyModelAfterBake()} 把 bake 结果换成由
 * {@link PifuMeshModel} 生成的四边形。</p>
 *
 * <h2>隔离边界（重要）</h2>
 * <ul>
 *   <li>只接管 <b>几何文件里显式列出的 model id</b>（本模组自己的皮肤路径），其它模型一律原样返回，
 *       所以同装的其它资源包/皮肤包<b>零影响</b>；</li>
 *   <li>几何文件读失败只跳过那一份，不影响别的皮肤；</li>
 *   <li>没有几何文件的皮肤走 vanilla 老路，与本功能上线前完全一致。</li>
 * </ul>
 */
public final class PifuMeshModels {

    private static final Logger LOGGER = LoggerFactory.getLogger("pifu/mesh");

    /** 手持变体后缀：宿主用 {@code item/skins/<类型>/<id>_in_hand} 渲染手里的模型。 */
    private static final String IN_HAND_SUFFIX = "_in_hand";

    /** 查表 id（{@code hats:<name>}）与模型文件 id（{@code hats:item/<name>}）之间的那段前缀。 */
    private static final String ITEM_PREFIX = "item/";

    /** 已播报过"几何接管"的模型 id；每次资源重载清空，方便真机日志复查。 */
    private static final Set<ResourceLocation> ANNOUNCED = ConcurrentHashMap.newKeySet();

    /** 当前这份几何表（资源重载时替换）。查表包装要用，所以留静态引用。 */
    private static volatile Map<ResourceLocation, PifuGeometry.Mesh> MESHES = Map.of();

    /** bake 时拿到的贴图取用器（查表包装在 bake 之外也要能建四边形）。 */
    private static volatile Function<Material, TextureAtlasSprite> SPRITE_GETTER;

    /** 查表包装的缓存：同一个 (模型 id, 原始模型实例) 只包一次。 */
    private static final Map<ResourceLocation, Map<BakedModel, BakedModel>> LOOKUP_CACHE =
            new ConcurrentHashMap<>();

    /** 已经为哪一份 vanilla 模型报过"包装失败"，避免每帧刷日志。 */
    private static final Set<BakedModel> LOOKUP_FAILED =
            Collections.newSetFromMap(new ConcurrentHashMap<>());

    private static final String CONTINUITY_EMISSIVE_CLASS =
            "me.pepperbell.continuity.client.model.EmissiveBakedModel";
    private static Constructor<?> continuityEmissiveCtor;
    private static boolean continuityEmissiveResolved;

    private PifuMeshModels() {
    }

    /**
     * 查表时包装：{@code ModelManager#getModel(ModelResourceLocation)} 返回的模型，如果它的 id 在几何表里，
     * 就地换成 {@link PifuMeshModel}（基座 + 自建几何）。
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
        if (containsPifuMesh(model)) {
            return null;
        }
        Map<ResourceLocation, PifuGeometry.Mesh> table = MESHES;
        if (table.isEmpty()) {
            return null;
        }
        PifuGeometry.Mesh mesh = meshFor(table, id);
        if (mesh == null) {
            return null;
        }
        Map<BakedModel, BakedModel> perId = LOOKUP_CACHE.computeIfAbsent(
                id, key -> Collections.synchronizedMap(new IdentityHashMap<>()));
        BakedModel cached = perId.get(model);
        if (cached != null) {
            return cached;
        }
        Function<Material, TextureAtlasSprite> getter = SPRITE_GETTER;
        if (getter == null) {
            getter = Material::sprite;                  // 还没烘过：直接用图集取（重载完成后一样有效）
        }
        try {
            BakedModel result = wrapPreservingContinuity(model, mesh, getter);
            perId.put(model, result);
            return result;
        } catch (RuntimeException error) {
            if (LOOKUP_FAILED.add(model)) {
                LOGGER.warn("[pifu] 查表包装 {} 的自建几何失败，保留 vanilla 模型：{}", id, error.toString());
            }
            return null;
        }
    }

    private static boolean containsPifuMesh(BakedModel model) {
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

    private static int quadCountOf(BakedModel model) {
        BakedModel current = model;
        for (int depth = 0; depth < 8 && current != null; depth++) {
            if (current instanceof PifuMeshModel meshModel) {
                return meshModel.quadCount();
            }
            if (current instanceof ForwardingBakedModel forwarding) {
                BakedModel inner = forwarding.getWrappedModel();
                if (inner == current) {
                    return 0;
                }
                current = inner;
            } else {
                return 0;
            }
        }
        return 0;
    }

    private static BakedModel wrapPreservingContinuity(
            BakedModel model, PifuGeometry.Mesh mesh, Function<Material, TextureAtlasSprite> getter) {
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
                        PifuMeshModel meshModel = new PifuMeshModel(inner, mesh, getter);
                        return (BakedModel) ctor.newInstance(meshModel);
                    } catch (Throwable ignored) {
                        // 反射失败则退回普通包装（PifuMeshModel 已实现 FRAPI 转发兜底）
                    }
                }
            }
        }
        return new PifuMeshModel(model, mesh, getter);
    }

    private static Constructor<?> resolveContinuityEmissiveCtor(Class<?> cls) {
        if (!continuityEmissiveResolved) {
            continuityEmissiveResolved = true;
            try {
                continuityEmissiveCtor = cls.getConstructor(BakedModel.class);
            } catch (Throwable ignored) {
                continuityEmissiveCtor = null;
            }
        }
        return continuityEmissiveCtor;
    }

    public static void register() {
        PreparableModelLoadingPlugin.register(
                (resourceManager, executor) ->
                        CompletableFuture.supplyAsync(() -> PifuGeometry.loadAll(resourceManager), executor),
                (meshes, context) -> {
                    ANNOUNCED.clear();
                    LOOKUP_CACHE.clear();
                    LOOKUP_FAILED.clear();
                    MESHES = meshes;
                    if (meshes.isEmpty()) {
                        return;                                 // 没有几何文件：完全不参与，行为与以前一致
                    }
                    // 头饰模型模板不是方块模型、也不是任何物品的模型（宿主在运行期按 id 查表），
                    // vanilla 默认不会烘它们 → 不显式声明就永远拿不到自建几何（2026-11-26 修复）。
                    context.addModels(meshes.keySet());
                    context.modifyModelAfterBake().register((model, bakeContext) -> {
                        // 有些烘焙没有资源 id（动态模型、覆写模型、部分方块状态的 wrap 阶段），
                        // 以前这里直接把 null 丢给 inHandAlias → 每次烘焙抛一次 NPE
                        //（2026-10-06 客户端日志里刷了 227,007 次）。没有 id 就原样放行。
                        ResourceLocation resourceId = bakeContext.resourceId();
                        SPRITE_GETTER = bakeContext.textureGetter();
                        if (resourceId == null) {
                            return model;
                        }
                        Map<ResourceLocation, PifuGeometry.Mesh> table = meshes;
                        PifuGeometry.Mesh mesh = table.get(resourceId);
                        if (mesh == null) {
                            mesh = inHandAlias(table, resourceId);
                        }
                        if (mesh == null) {
                            return model;                       // 不是我们的几何模型：原样放行
                        }
                        try {
                            BakedModel wrapped = wrapPreservingContinuity(model, mesh, bakeContext.textureGetter());
                            if (ANNOUNCED.add(resourceId)) {
                                // 真机复查用：这一行出现就说明自建几何真的接管了这个模型
                                LOGGER.info("[pifu] 自建几何已接管 {}：{} 个元素 / {} 个四边形"
                                                + "（作者原值，不受 vanilla 旋转/角度限制）",
                                        resourceId, mesh.elements().size(), quadCountOf(wrapped));
                            }
                            return wrapped;
                        } catch (RuntimeException error) {
                            LOGGER.warn("[pifu] 模型 {} 的自建几何 bake 失败，回落到 vanilla 模型：{}",
                                    resourceId, error.toString());
                            return model;
                        }
                    });
                    LOGGER.info("[pifu] 已接管 {} 个模型的自建几何（不受 vanilla 旋转/角度限制）；"
                            + "查表包装已启用（覆盖 #inventory 等变体）", meshes.size());
                });
    }

    /**
     * 手持变体别名：{@code <模型>_in_hand} 通常只写一行 {@code "parent"}，而 vanilla 烘焙子模型时
     * <b>不会带上挂在父模型上的自建几何</b>（AfterBake 只命中烘焙的那个 id），所以不认这个别名的话，
     * 拿在手上的模型会缺少那部分元素（"物品栏里好好的、手里少一块"）。
     *
     * <p>同一份几何给 {@code _in_hand} 用是安全的：它是同一个皮肤的手持版本；即使某个包把
     * {@code _in_hand} 写成了基座的完整副本，副本里也不含几何那部分元素，因此不会画出两份。</p>
     */
    private static PifuGeometry.Mesh inHandAlias(Map<ResourceLocation, PifuGeometry.Mesh> meshes,
                                                 ResourceLocation id) {
        String path = id.getPath();
        if (!path.endsWith(IN_HAND_SUFFIX)) {
            return null;
        }
        String basePath = path.substring(0, path.length() - IN_HAND_SUFFIX.length());
        return meshes.get(ResourceLocation.fromNamespaceAndPath(id.getNamespace(), basePath));
    }

    /**
     * 按查表拿到的 id 找几何，找不到时依次试别名。
     *
     * <p><b>为什么需要 {@code item/} 前缀</b>（2026-11-28 日志实测）：原版头部层查表用的是
     * {@code ModelResourceLocation("hats:<name>", "inventory")}，{@code id()} 给的是
     * {@code hats:<name>}；而我们的几何表是按模型文件建的，键是 {@code hats:item/<name>}。
     * 少了 {@code item/} 这一段就永远查不到 —— 表现就是"只有基座、几何整块不见"。</p>
     */
    private static PifuGeometry.Mesh meshFor(Map<ResourceLocation, PifuGeometry.Mesh> meshes,
                                             ResourceLocation id) {
        PifuGeometry.Mesh mesh = meshes.get(id);
        if (mesh != null) {
            return mesh;
        }
        String namespace = id.getNamespace();
        String path = id.getPath();
        if (!path.startsWith(ITEM_PREFIX)) {
            mesh = meshes.get(ResourceLocation.fromNamespaceAndPath(namespace, ITEM_PREFIX + path));
            if (mesh != null) {
                return mesh;
            }
        }
        mesh = inHandAlias(meshes, id);
        if (mesh != null) {
            return mesh;
        }
        if (!path.startsWith(ITEM_PREFIX) && path.endsWith(IN_HAND_SUFFIX)) {
            String basePath = path.substring(0, path.length() - IN_HAND_SUFFIX.length());
            return meshes.get(ResourceLocation.fromNamespaceAndPath(namespace, ITEM_PREFIX + basePath));
        }
        return null;
    }
}
