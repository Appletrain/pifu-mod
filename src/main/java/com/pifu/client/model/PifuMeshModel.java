package com.pifu.client.model;

import com.pifu.client.model.PifuGeometry.Mesh;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Objects;
import java.util.function.Function;
import java.util.function.Supplier;
import net.fabricmc.fabric.api.renderer.v1.Renderer;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.MaterialFinder;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.material.ShadeMode;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.api.util.TriState;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.BlockAndTintGetter;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 用 {@link PifuGeometry} 里的<b>作者原值几何</b>补上 vanilla bake 不出来的那些元素，然后与基座<b>叠加</b>。
 *
 * <p>分工：</p>
 * <ul>
 *   <li><b>基座</b>（{@link #base}）＝作者写的、vanilla 能表达的元素 + {@code display} + 粒子精灵。
 *       导入工具会把"能表达的那部分"原样留在 base 里（连 {@code name}/{@code shade}/{@code color} 等元数据），
 *       所以宿主与任何按元素读取的逻辑看到的，与作者自己导出的那份模型一致。</li>
 *   <li><b>几何</b>（{@link PifuBakedGeometry}）＝vanilla 表达不出来的元素（多轴 Euler、非 ±22.5/±45 的角度、
 *       超出 [-16,32] 的坐标），在同一资源周期内按规范网格与材质共享已烘焙四边形，避免随动态基础模型重复分配。</li>
 * </ul>
 *
 * <p>两边互不重叠，因此叠加不会重复绘制。{@link #mergedCache} 保留在包装实例内部，因为它合并了当前
 * {@link #base} 的四边形列表，跨实例共享会让旧基础几何或材质串台。</p>
 */
public final class PifuMeshModel implements BakedModel {

    private record MergedCache(BakedQuad firstBaseQuad, int baseSize, List<BakedQuad> merged) {
    }

    private static volatile RenderMaterial standardMaterial;
    private static volatile RenderMaterial noAoMaterial;

    private final BakedModel base;
    private final PifuBakedGeometry geometry;
    private final List<BakedQuad> quads;
    /**
     * 性能：物品渲染每帧都会以 (null, null) 调 {@link #getQuads}，旧实现每次都要新建 ArrayList 并把
     * 上万个四边形指针复制一遍（8304 面的模型 ≈ 3.3 万 quad ≈ 每帧 260 KB 垃圾 ✗）。这里把合并结果
     * 缓存为当前包装实例内的不可变快照，用 base 首个 quad 的身份 + 大小判断是否需要重算 ✓。
     */
    private volatile MergedCache mergedCache;
    /** 拿不到贴图精灵而被丢掉的面数（诊断用：>0 说明几何会缺块，贴图多半没解析出来）。 */
    private final int skippedFaces;

    public PifuMeshModel(BakedModel base, PifuBakedGeometry geometry) {
        this.base = Objects.requireNonNull(base, "base");
        this.geometry = Objects.requireNonNull(geometry, "geometry");
        this.quads = geometry.quads();
        this.skippedFaces = geometry.skippedFaces();
    }

    public PifuMeshModel(BakedModel base, Mesh mesh, Function<Material, TextureAtlasSprite> textureGetter) {
        this(base, PifuBakedGeometry.bake(mesh, textureGetter));
    }

    /** 当前包装所持有的基础模型。 */
    public BakedModel baseModel() {
        return base;
    }

    /** 当前包装所引用的共享自建几何。 */
    public PifuBakedGeometry bakedGeometry() {
        return geometry;
    }

    /** 自建四边形的数量（真机日志用它证明几何确实被接管了）。 */
    public int quadCount() {
        return quads.size();
    }

    /** 被跳过的面数（贴图解析失败或精灵缺失）。 */
    public int skippedFaceCount() {
        return skippedFaces;
    }

    /** {@link Direction} → {@link PifuQuadMath} 的面序号（枚举次序与这里不同，必须显式映射）。 */
    static int faceIndex(Direction direction) {
        return PifuBakedGeometry.faceIndex(direction);
    }

    // ---------------------------------------------------------------- BakedModel

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction face, RandomSource random) {
        // 叠加而不是替换：base 保留"作者写的、vanilla 能表达"的那部分元素（连元数据一起，等同于作者
        // 自己导出的那份模型），几何文件只补上 vanilla 表达不出来的那些（多轴旋转/非法角度/越界坐标）。
        // 两者互不重叠，所以不会重复绘制；物品渲染以 (null, null) 取全部面。
        List<BakedQuad> baseQuads = base.getQuads(state, face, random);
        if (face != null) {
            return baseQuads;
        }
        if (baseQuads.isEmpty()) {
            return quads;
        }
        if (quads.isEmpty()) {
            return baseQuads;
        }
        BakedQuad firstBase = baseQuads.get(0);
        MergedCache cached = this.mergedCache;
        if (cached != null && cached.baseSize() == baseQuads.size() && cached.firstBaseQuad() == firstBase) {
            return cached.merged();                  // 命中缓存：不再分配、不再复制 ✓
        }
        List<BakedQuad> all = new ArrayList<>(baseQuads.size() + quads.size());
        all.addAll(baseQuads);
        all.addAll(quads);
        List<BakedQuad> immutable = Collections.unmodifiableList(all);
        this.mergedCache = new MergedCache(firstBase, baseQuads.size(), immutable);
        return immutable;
    }

    @Override
    public boolean isVanillaAdapter() {
        return base.isVanillaAdapter();
    }

    @Override
    public void emitBlockQuads(BlockAndTintGetter blockView, BlockState state, BlockPos pos,
            Supplier<RandomSource> randomSupplier, RenderContext context) {
        base.emitBlockQuads(blockView, state, pos, randomSupplier, context);
        if (state == null && !quads.isEmpty()) {
            emitExtraQuads(context, materialFor(useAmbientOcclusion()));
        }
    }

    @Override
    public void emitItemQuads(ItemStack stack, Supplier<RandomSource> randomSupplier, RenderContext context) {
        base.emitItemQuads(stack, randomSupplier, context);
        if (!quads.isEmpty()) {
            emitExtraQuads(context, materialFor(true));
        }
    }

    private void emitExtraQuads(RenderContext context, RenderMaterial material) {
        if (material == null) {
            return;
        }
        QuadEmitter emitter = context.getEmitter();
        for (int i = 0, n = quads.size(); i < n; i++) {
            emitter.fromVanilla(quads.get(i), material, null);
            emitter.emit();
        }
    }

    /**
     * 解析 FRAPI 材质（与 Fabric {@code VanillaModelEncoder} 口径一致）。
     *
     * <p>Fabric Renderer API 规定 {@code QuadEmitter#fromVanilla(BakedQuad, RenderMaterial, Direction)}
     * 的 {@code material} 不可为 {@code null}（Sodium FRAPI 会直接调用 {@code material.ambientOcclusion()}，
     * 传 {@code null} 会立即触发 {@code NullPointerException}）。</p>
     */
    private static RenderMaterial materialFor(boolean useAo) {
        RenderMaterial cached = useAo ? standardMaterial : noAoMaterial;
        if (cached != null) {
            return cached;
        }
        Renderer renderer = RendererAccess.INSTANCE.getRenderer();
        if (renderer == null) {
            return null;
        }
        RenderMaterial resolved = null;
        MaterialFinder finder = renderer.materialFinder();
        if (finder != null) {
            finder.shadeMode(ShadeMode.VANILLA);
            if (!useAo) {
                finder.ambientOcclusion(TriState.FALSE);
            }
            resolved = finder.find();
        }
        if (resolved == null) {
            resolved = renderer.materialById(RenderMaterial.MATERIAL_STANDARD);
        }
        if (resolved != null) {
            if (useAo) {
                standardMaterial = resolved;
            } else {
                noAoMaterial = resolved;
            }
        }
        return resolved;
    }

    @Override
    public boolean useAmbientOcclusion() {
        return base.useAmbientOcclusion();
    }

    @Override
    public boolean isGui3d() {
        return base.isGui3d();
    }

    @Override
    public boolean usesBlockLight() {
        return base.usesBlockLight();
    }

    @Override
    public boolean isCustomRenderer() {
        return base.isCustomRenderer();
    }

    @Override
    public TextureAtlasSprite getParticleIcon() {
        return base.getParticleIcon();
    }

    @Override
    public ItemTransforms getTransforms() {
        return base.getTransforms();
    }

    @Override
    public ItemOverrides getOverrides() {
        return base.getOverrides();
    }
}
