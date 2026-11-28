package com.pifu.client.model;

import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.ConcurrentHashMap;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelLoadingPlugin;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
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

    /** 已播报过"几何接管"的模型 id；每次资源重载清空，方便真机日志复查。 */
    private static final Set<ResourceLocation> ANNOUNCED = ConcurrentHashMap.newKeySet();

    private PifuMeshModels() {
    }

    public static void register() {
        PreparableModelLoadingPlugin.register(
                (resourceManager, executor) ->
                        CompletableFuture.supplyAsync(() -> PifuGeometry.loadAll(resourceManager), executor),
                (meshes, context) -> {
                    ANNOUNCED.clear();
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
                            PifuMeshModel meshModel = new PifuMeshModel(model, mesh, bakeContext.textureGetter());
                            if (ANNOUNCED.add(resourceId)) {
                                // 真机复查用：这一行出现就说明自建几何真的接管了这个模型
                                LOGGER.info("[pifu] 自建几何已接管 {}：{} 个元素 / {} 个四边形"
                                                + "（作者原值，不受 vanilla 旋转/角度限制）",
                                        resourceId, mesh.elements().size(), meshModel.quadCount());
                            }
                            return meshModel;
                        } catch (RuntimeException error) {
                            LOGGER.warn("[pifu] 模型 {} 的自建几何 bake 失败，回落到 vanilla 模型：{}",
                                    resourceId, error.toString());
                            return model;
                        }
                    });
                    LOGGER.info("[pifu] 已接管 {} 个模型的自建几何（不受 vanilla 旋转/角度限制）", meshes.size());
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
}
