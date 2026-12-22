package com.pifu.client.model;

import com.pifu.client.model.PifuGeometry.Element;
import com.pifu.client.model.PifuGeometry.Face;
import com.pifu.client.model.PifuGeometry.Mesh;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.function.Function;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.texture.TextureAtlas;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;
import net.minecraft.resources.ResourceLocation;

/**
 * 同一资源周期内可跨模型包装实例共享的已烘焙自建几何面片集合。
 *
 * <p>{@link List#copyOf} 仅保护面片列表结构不可变；其中每个 {@link BakedQuad} 及其内部 {@code int[32]}
 * 顶点数组同样必须按只读数据使用，任何需要改写顶点数据的渲染路径都应先自行复制。</p>
 */
public record PifuBakedGeometry(List<BakedQuad> quads, int skippedFaces) {

    public PifuBakedGeometry {
        Objects.requireNonNull(quads, "quads");
        if (skippedFaces < 0) {
            throw new IllegalArgumentException("skippedFaces must be >= 0");
        }
        quads = List.copyOf(quads);
    }

    /** 已烘焙的自建四边形数量。 */
    public int quadCount() {
        return quads.size();
    }

    /** 使用默认方块图集与原始网格贴图定义烘焙几何面片。 */
    public static PifuBakedGeometry bake(Mesh mesh, Function<Material, TextureAtlasSprite> textureGetter) {
        return bake(mesh, TextureAtlas.LOCATION_BLOCKS, Map.of(), textureGetter);
    }

    /**
     * 按给定图集上下文与可选材质覆写烘焙整份网格。
     *
     * <p>保留原有 UV、Euler 旋转（{@link PifuQuadMath}）、法线打包、缠绕校正、光照朝向与纹理解析算法。
     * 若 {@code textureGetter} 抛出运行时异常则直接向外传播，交由调用方执行回退与重试控制；
     * 若贴图尚未就绪返回 {@code null}，则计入 {@link #skippedFaces()}。</p>
     */
    public static PifuBakedGeometry bake(
            Mesh mesh,
            ResourceLocation atlasLocation,
            Map<ResourceLocation, Material> materialOverrides,
            Function<Material, TextureAtlasSprite> textureGetter) {
        Objects.requireNonNull(mesh, "mesh");
        Objects.requireNonNull(atlasLocation, "atlasLocation");
        Objects.requireNonNull(textureGetter, "textureGetter");

        Map<ResourceLocation, Material> overrides = materialOverrides == null ? Map.of() : materialOverrides;
        List<BakedQuad> bakedQuads = new ArrayList<>();
        int skipped = 0;
        boolean[] swappedFlag = new boolean[1];

        for (Element element : mesh.elements()) {
            PifuQuadMath.RotationMatrix rotMatrix = PifuQuadMath.RotationMatrix.of(element.rotation());
            for (Map.Entry<Direction, Face> entry : element.faces().entrySet()) {
                BakedQuad quad = bakeFace(
                        element,
                        rotMatrix,
                        swappedFlag,
                        entry.getKey(),
                        entry.getValue(),
                        atlasLocation,
                        overrides,
                        textureGetter);
                if (quad != null) {
                    bakedQuads.add(quad);
                } else {
                    skipped++;
                }
            }
        }
        return new PifuBakedGeometry(bakedQuads, skipped);
    }

    static Material resolveFaceMaterial(
            ResourceLocation faceTexture,
            ResourceLocation atlasLocation,
            Map<ResourceLocation, Material> materialOverrides) {
        if (materialOverrides != null && !materialOverrides.isEmpty()) {
            Material overridden = materialOverrides.get(faceTexture);
            if (overridden != null) {
                return overridden;
            }
        }
        return new Material(atlasLocation, faceTexture);
    }

    private static BakedQuad bakeFace(
            Element element,
            PifuQuadMath.RotationMatrix rotMatrix,
            boolean[] swappedFlag,
            Direction direction,
            Face face,
            ResourceLocation atlasLocation,
            Map<ResourceLocation, Material> materialOverrides,
            Function<Material, TextureAtlasSprite> textureGetter) {
        Material material = resolveFaceMaterial(face.texture(), atlasLocation, materialOverrides);
        TextureAtlasSprite sprite = textureGetter.apply(material);
        if (sprite == null) {
            return null;
        }

        int index = faceIndex(direction);
        float[][] corners = PifuQuadMath.quad(
                index, element.from(), element.to(), rotMatrix, element.origin(), swappedFlag);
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
}
