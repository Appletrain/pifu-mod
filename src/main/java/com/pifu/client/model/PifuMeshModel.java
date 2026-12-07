package com.pifu.client.model;

import com.pifu.client.model.PifuGeometry.Element;
import com.pifu.client.model.PifuGeometry.Face;
import com.pifu.client.model.PifuGeometry.Mesh;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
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
import net.minecraft.client.renderer.texture.TextureAtlas;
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
 *   <li><b>几何</b>＝vanilla 表达不出来的元素（多轴 Euler、非 ±22.5/±45 的角度、超出 [-16,32] 的坐标），
 *       由这里生成四边形。数学在 {@link PifuQuadMath}（不依赖 MC，另有离线单元测试）。</li>
 * </ul>
 *
 * <p>两边互不重叠，因此叠加不会重复绘制。顶点打包与哈比列车皮肤包 {@code habitrain_skins} 的
 * {@code ClawMeshModel} 一致（每顶点 8 个 int：位置 xyz 原始 float 位、颜色 -1、UV 走
 * {@link TextureAtlasSprite}、光照 0、法线打包）——那是在 1.21.1 上真机验证过的写法。</p>
 */
public final class PifuMeshModel implements BakedModel {

    private record MergedCache(BakedQuad firstBaseQuad, int baseSize, List<BakedQuad> merged) {
    }

    private static volatile RenderMaterial standardMaterial;
    private static volatile RenderMaterial noAoMaterial;

    private final BakedModel base;
    private final List<BakedQuad> quads;
    /**
     * 性能：物品渲染每帧都会以 (null, null) 调 {@link #getQuads}，旧实现每次都要新建 ArrayList 并把
     * 上万个四边形指针复制一遍（8304 面的模型 ≈ 3.3 万 quad ≈ 每帧 260 KB 垃圾 ✗）。这里把合并结果
     * 缓存为不可变快照，用 base 首个 quad 的身份 + 大小判断是否需要重算 ✓；线程安全且只在真正变化时重建 ✓。
     */
    private volatile MergedCache mergedCache;
    /** 拿不到贴图精灵而被丢掉的面数（诊断用：>0 说明几何会缺块，贴图多半没解析出来）。 */
    private final int skippedFaces;

    public PifuMeshModel(BakedModel base, Mesh mesh, Function<Material, TextureAtlasSprite> textureGetter) {
        this.base = base;
        int[] skipped = new int[1];
        this.quads = build(mesh, textureGetter, skipped);
        this.skippedFaces = skipped[0];
    }

    /** 自建四边形的数量（真机日志用它证明几何确实被接管了）。 */
    public int quadCount() {
        return quads.size();
    }

    /** 被跳过的面数（贴图解析失败或精灵缺失）。 */
    public int skippedFaceCount() {
        return skippedFaces;
    }

    private static List<BakedQuad> build(Mesh mesh, Function<Material, TextureAtlasSprite> textureGetter, int[] skipped) {
        List<BakedQuad> quads = new ArrayList<>();
        boolean[] swappedFlag = new boolean[1];
        for (Element element : mesh.elements()) {
            PifuQuadMath.RotationMatrix rotMatrix = PifuQuadMath.RotationMatrix.of(element.rotation());
            for (Map.Entry<Direction, Face> entry : element.faces().entrySet()) {
                BakedQuad quad = bakeFace(element, rotMatrix, swappedFlag, entry.getKey(), entry.getValue(), textureGetter);
                if (quad != null) {
                    quads.add(quad);
                } else {
                    skipped[0]++;
                }
            }
        }
        return Collections.unmodifiableList(quads);
    }

    private static BakedQuad bakeFace(Element element, PifuQuadMath.RotationMatrix rotMatrix, boolean[] swappedFlag,
                                      Direction direction, Face face,
                                      Function<Material, TextureAtlasSprite> textureGetter) {
        TextureAtlasSprite sprite;
        try {
            sprite = textureGetter.apply(new Material(TextureAtlas.LOCATION_BLOCKS, face.texture()));
        } catch (RuntimeException error) {
            return null;                                   // 拿不到精灵就只跳过这一面，不让整件皮肤失效
        }
        if (sprite == null) {
            return null;
        }

        int index = faceIndex(direction);
        float[][] corners = PifuQuadMath.quad(index, element.from(), element.to(),
                rotMatrix, element.origin(), swappedFlag);
        int[][] uvCorners = PifuQuadMath.uvCorners(index);
        int uvRot = face.uvRotation();
        if (uvRot != 0) {
            for (int corner = 0; corner < 4; corner++) {
                uvCorners[corner] = PifuQuadMath.rotateUvCorner(uvCorners[corner], uvRot);
            }
        }
        // quad() 可能交换过角 1 与角 3 来校正缠绕，UV 要跟着换
        if (swappedFlag[0]) {
            int[] swapped = uvCorners[1];
            uvCorners[1] = uvCorners[3];
            uvCorners[3] = swapped;
        }
        float[] faceNormal = PifuQuadMath.normal(corners);
        int packedNormal = PifuQuadMath.packNormal(faceNormal);

        int[] vertices = new int[32];
        for (int corner = 0; corner < 4; corner++) {
            int offset = corner * 8;
            float u = uvCorners[corner][0] == 0 ? face.u1() : face.u2();
            float v = uvCorners[corner][1] == 0 ? face.v1() : face.v2();
            vertices[offset] = Float.floatToRawIntBits(corners[corner][0] / 16.0F);
            vertices[offset + 1] = Float.floatToRawIntBits(corners[corner][1] / 16.0F);
            vertices[offset + 2] = Float.floatToRawIntBits(corners[corner][2] / 16.0F);
            vertices[offset + 3] = -1;                     // 0xFFFFFFFF：不染色
            vertices[offset + 4] = Float.floatToRawIntBits(sprite.getU(u / 16.0F));
            vertices[offset + 5] = Float.floatToRawIntBits(sprite.getV(v / 16.0F));
            vertices[offset + 6] = 0;                      // 光照由渲染器给
            vertices[offset + 7] = packedNormal;
        }
        Direction lightFace = Direction.getNearest(faceNormal[0], faceNormal[1], faceNormal[2]);
        return new BakedQuad(vertices, -1, lightFace, sprite, true);
    }

    /** {@link Direction} → {@link PifuQuadMath} 的面序号（枚举次序与这里不同，必须显式映射）。 */
    static int faceIndex(Direction direction) {
        return switch (direction) {
            case NORTH -> PifuQuadMath.NORTH;
            case SOUTH -> PifuQuadMath.SOUTH;
            case WEST -> PifuQuadMath.WEST;
            case EAST -> PifuQuadMath.EAST;
            case UP -> PifuQuadMath.UP;
            case DOWN -> PifuQuadMath.DOWN;
        };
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
