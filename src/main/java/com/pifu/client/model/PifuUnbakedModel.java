package com.pifu.client.model;

import java.util.Collection;
import java.util.function.Function;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.client.resources.model.ModelBaker;
import net.minecraft.client.resources.model.ModelState;
import net.minecraft.client.resources.model.UnbakedModel;
import net.minecraft.resources.ResourceLocation;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;

/**
 * 在<b>加载阶段</b>（{@code modifyModelOnLoad}）把带自建几何的 json 换成这个包装器。
 *
 * <p>为什么不等到烘完再包（{@code modifyModelAfterBake}）：同一个 json 会被 vanilla 为一个或多个
 * <b>变体</b>各烘一次（物品的 {@code #inventory}、方块 state、手持等），afterBake 只命中"当次被烘的那个
 * id"。头饰在世界里是由原版 {@code CustomHeadLayer} 用 {@code #inventory} 变体画的，而它和裸 id 那份是
 * <b>两个不同的 BakedModel 对象</b> —— 只包裸 id 就会出现"基座画出来了、几何没了"（2026-11-28 天使黄鸭 /
 * 冰冰冰 实测）。换到加载阶段包，vanilla 后面无论为哪个变体烘，都会经过这里，几何一律带上。</p>
 */
public final class PifuUnbakedModel implements UnbakedModel {

    private static final Logger LOGGER = LoggerFactory.getLogger("pifu/mesh");

    private final ResourceLocation id;
    private final UnbakedModel delegate;
    private final PifuGeometry.Mesh mesh;

    public PifuUnbakedModel(ResourceLocation id, UnbakedModel delegate, PifuGeometry.Mesh mesh) {
        this.id = id;
        this.delegate = delegate;
        this.mesh = mesh;
    }

    @Override
    public Collection<ResourceLocation> getDependencies() {
        return delegate.getDependencies();
    }

    @Override
    public void resolveParents(Function<ResourceLocation, UnbakedModel> resolver) {
        delegate.resolveParents(resolver);
    }

    @Override
    public BakedModel bake(ModelBaker baker, Function<Material, TextureAtlasSprite> spriteGetter, ModelState state) {
        BakedModel base = delegate.bake(baker, spriteGetter, state);
        try {
            PifuMeshModel wrapped = new PifuMeshModel(base, mesh, spriteGetter);
            PifuMeshModels.recordBaked(id, wrapped);
            return wrapped;
        } catch (RuntimeException error) {
            LOGGER.warn("[pifu] 模型 {} 的自建几何 bake 失败，回落到 vanilla 模型：{}", id, error.toString());
            return base;
        }
    }
}
