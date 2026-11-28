package com.pifu.client.model;

import com.pifu.client.model.PifuGeometry.Element;
import com.pifu.client.model.PifuGeometry.Face;
import com.pifu.client.model.PifuGeometry.Mesh;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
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

    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("pifu/mesh");

    private final BakedModel base;
    private final List<BakedQuad> quads;
    /**
     * 性能：物品渲染每帧都会以 (null, null) 调 {@link #getQuads}，旧实现每次都要新建 ArrayList 并把
     * 上万个四边形指针复制一遍（8304 面的模型 ≈ 3.3 万 quad ≈ 每帧 260 KB 垃圾 ✗）。这里把合并结果
     * 缓存下来，用 base 首个 quad 的身份 + 大小判断是否需要重算 ✓；只在真正变化时重建 ✓。
     */
    private List<BakedQuad> mergedCache;
    private BakedQuad mergedFirstBaseQuad;
    private int mergedBaseSize = -1;

    /** 诊断用：基座（vanilla 烘出来的那部分）的四边形数；0 = 基座没烘出来。 */
    private int baseQuadCount = -1;

    /** 临时诊断（2026-11-26 天使黄鸭）：第一次整模型查询时打一次包围盒，判断几何是否被画到别处。 */
    private boolean probeLogged;

    public PifuMeshModel(BakedModel base, Mesh mesh, Function<Material, TextureAtlasSprite> textureGetter) {
        this.base = base;
        this.quads = build(mesh, textureGetter);
        try {
            this.baseQuadCount = base.getQuads(null, null, net.minecraft.util.RandomSource.create()).size();
        } catch (RuntimeException ignored) {
            this.baseQuadCount = -1;
        }
    }

    /** 诊断用：基座四边形数（-1 表示取不到）。 */
    public int baseQuadCount() {
        return baseQuadCount;
    }

    /** 几何那半的四边形数（自建几何烘出来的面）。 */
    public int geometryQuadCount() {
        return quads.size();
    }

    /** 自建四边形的数量（真机日志用它证明几何确实被接管了）。 */
    public int quadCount() {
        return quads.size();
    }

    private static List<BakedQuad> build(Mesh mesh, Function<Material, TextureAtlasSprite> textureGetter) {
        List<BakedQuad> quads = new ArrayList<>();
        boolean[] swappedFlag = new boolean[1];
        for (Element element : mesh.elements()) {
            PifuQuadMath.RotationMatrix rotMatrix = PifuQuadMath.RotationMatrix.of(element.rotation());
            for (Map.Entry<Direction, Face> entry : element.faces().entrySet()) {
                BakedQuad quad = bakeFace(element, rotMatrix, swappedFlag, entry.getKey(), entry.getValue(), textureGetter);
                if (quad != null) {
                    quads.add(quad);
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
        int packedNormal = PifuQuadMath.packNormal(PifuQuadMath.normal(corners));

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
        return new BakedQuad(vertices, -1, direction, sprite, true);
    }

    /** 临时诊断：四边形列表的包围盒（顶点已是 1/16 格单位），用于判断几何被画到哪去。 */
    private static String box(List<BakedQuad> list) {
        if (list.isEmpty()) {
            return "empty";
        }
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (BakedQuad quad : list) {
            int[] v = quad.getVertices();
            for (int i = 0; i + 7 < v.length; i += 8) {
                float x = Float.intBitsToFloat(v[i]);
                float y = Float.intBitsToFloat(v[i + 1]);
                float z = Float.intBitsToFloat(v[i + 2]);
                minX = Math.min(minX, x);
                minY = Math.min(minY, y);
                minZ = Math.min(minZ, z);
                maxX = Math.max(maxX, x);
                maxY = Math.max(maxY, y);
                maxZ = Math.max(maxZ, z);
            }
        }
        return String.format(java.util.Locale.ROOT, "[%.2f,%.2f,%.2f]~[%.2f,%.2f,%.2f]",
                minX, minY, minZ, maxX, maxY, maxZ);
    }

    /** {@link Direction} → {@link PifuQuadMath} 的面序号（枚举次序与这里不同，必须显式映射）。 */    static int faceIndex(Direction direction) {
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
        if (!probeLogged) {
            probeLogged = true;
            LOGGER.info("[pifu] 合并模型被整模型查询：base={} geo={} | baseBox={} geoBox={}",
                    baseQuads.size(), quads.size(), box(baseQuads), box(quads));
        }
        if (baseQuads.isEmpty()) {
            return quads;
        }
        if (quads.isEmpty()) {
            return baseQuads;
        }
        BakedQuad firstBase = baseQuads.get(0);
        if (mergedCache != null && mergedBaseSize == baseQuads.size() && mergedFirstBaseQuad == firstBase) {
            return mergedCache;                      // 命中缓存：不再分配、不再复制 ✓
        }
        List<BakedQuad> all = new ArrayList<>(baseQuads.size() + quads.size());
        all.addAll(baseQuads);
        all.addAll(quads);
        mergedCache = all;
        mergedFirstBaseQuad = firstBase;
        mergedBaseSize = baseQuads.size();
        return all;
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
