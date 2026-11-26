package com.pifu.client.mcs;

import com.pifu.client.model.PifuQuadMath;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Function;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.Material;
import net.minecraft.core.Direction;

/**
 * 把 {@link McsGeo}（骨骼 + cube）和 {@link McsAnim}（关键帧）合成"某一时刻的一堆四边形"。
 *
 * <p>矩阵约定与 bedrock / 本项目的 display 一致：{@code R = Rz·Ry·Rx}（先绕 X，再 Y，再 Z），
 * 骨骼局部变换 = {@code T(pivot+position)·R(rotation)·S(scale)·T(-pivot)}，
 * 世界矩阵逐级左乘父骨骼。</p>
 *
 * <p>输出直接是 {@link net.minecraft.client.renderer.block.model.BakedQuad}：顶点打包方式与
 * {@code PifuMeshModel} 完全一致（每顶点 8 个 int，位置除以 16），所以光照/染色行为相同。</p>
 */
public final class McsRig {

    /** 一次采样出的姿势（按需重建四边形）。 */
    public record Pose(String clip, float time, Map<String, float[][]> matrices) {
    }

    private final McsGeo geo;
    private final Map<String, McsAnim.Clip> clips;
    private final Map<String, int[]> faceQuads = new LinkedHashMap<>();
    /** 归一化矩阵：把 bedrock 模型搬到"物品模型"的 0 中心、16 像素高的空间里（lazily 算一次）。 */
    private float[][] normalizing;

    public McsRig(McsGeo geo, Map<String, McsAnim.Clip> clips) {
        this.geo = geo;
        this.clips = clips;
    }

    public McsGeo geo() {
        return this.geo;
    }

    public McsAnim.Clip clip(String name) {
        return name == null ? null : this.clips.get(name);
    }

    public java.util.Set<String> clipNames() {
        return this.clips.keySet();
    }

    /** 计算某个动画时刻的骨骼世界矩阵。{@code clip} 为 null 表示静止姿势。 */
    public Pose pose(String clipName, float time) {
        McsAnim.Clip clip = clip(clipName);
        float wrapped = clip == null ? 0.0F : clip.wrap(time);
        Map<String, float[][]> matrices = new LinkedHashMap<>();
        for (McsGeo.Bone bone : this.geo.order()) {
            float[][] parent = bone.parent() == null ? null : matrices.get(bone.parent());
            float[] pivot = bone.pivot();
            float[] rotation = bone.rot() == null ? new float[] {0.0F, 0.0F, 0.0F} : bone.rot().clone();
            float[] position = new float[] {0.0F, 0.0F, 0.0F};
            float[] scale = new float[] {1.0F, 1.0F, 1.0F};
            if (clip != null) {
                McsAnim.BoneMotion motion = clip.bones().get(bone.name());
                if (motion != null) {
                    if (motion.rotation() != null) {
                        float[] animated = motion.rotation().at(wrapped);
                        rotation[0] += animated[0];
                        rotation[1] += animated[1];
                        rotation[2] += animated[2];
                    }
                    if (motion.position() != null) {
                        position = motion.position().at(wrapped);
                    }
                    if (motion.scale() != null) {
                        scale = motion.scale().at(wrapped);
                    }
                }
            }
            float[][] local = local(pivot, rotation, position, scale);
            matrices.put(bone.name(), parent == null ? local : multiply(parent, local));
        }
        return new Pose(clipName, wrapped, matrices);
    }

    /** 生成姿势下的全部四边形。{@code sprite} 用来取 UV。 */
    public List<net.minecraft.client.renderer.block.model.BakedQuad> quads(Pose pose, TextureAtlasSprite sprite) {
        List<net.minecraft.client.renderer.block.model.BakedQuad> out = new ArrayList<>();
        float[][] normalize = this.normalizing();
        for (McsGeo.Bone bone : this.geo.drawn()) {
            float[][] matrix = pose.matrices().get(bone.name());
            if (matrix == null) {
                continue;
            }
            matrix = multiply(normalize, matrix);
            for (McsGeo.Cube cube : bone.cubes()) {
                for (McsGeo.Face face : cube.faces()) {
                    int index = faceIndex(face.key());
                    if (index < 0) {
                        continue;
                    }
                    float[] rotation = cube.rot() == null ? new float[] {0.0F, 0.0F, 0.0F} : cube.rot();
                    float[] origin = cube.pivot() == null ? new float[] {0.0F, 0.0F, 0.0F} : cube.pivot();
                    float[][] corners = PifuQuadMath.quad(index, cube.from(), cube.to(), rotation, origin);
                    float[][] plain = PifuQuadMath.corners(index, cube.from(), cube.to());
                    boolean swapped = !same(corners[1], PifuQuadMath.rotate(plain[1], rotation, origin));
                    // UV：把四个角投到该面的两个切向上再归一到 [0,1]，然后套到 uv 矩形上
                    // （bedrock 的逐面 UV 是"这个矩形里朝外看的那一块"，不能靠固定角序猜）
                    float[] axes = faceAxes(face.key());
                    float[] uvRect = faceRect(face);
                    float[] cornerU = new float[4];
                    float[] cornerV = new float[4];
                    float uMin = Float.MAX_VALUE, uMax = -Float.MAX_VALUE;
                    float vMin = Float.MAX_VALUE, vMax = -Float.MAX_VALUE;
                    boolean rotated = rotation[0] != 0.0F || rotation[1] != 0.0F || rotation[2] != 0.0F;
                    float[][] plainRot = new float[4][];
                    for (int corner = 0; corner < 4; corner++) {
                        float[] p = plain[corner];
                        if (swapped && corner == 1) {
                            p = plain[3];
                        } else if (swapped && corner == 3) {
                            p = plain[1];
                        }
                        plainRot[corner] = rotated ? PifuQuadMath.rotate(p, rotation, origin) : p;
                        cornerU[corner] = plainRot[corner][0] * axes[0] + plainRot[corner][1] * axes[1]
                                + plainRot[corner][2] * axes[2];
                        cornerV[corner] = plainRot[corner][0] * axes[3] + plainRot[corner][1] * axes[4]
                                + plainRot[corner][2] * axes[5];
                        uMin = Math.min(uMin, cornerU[corner]);
                        uMax = Math.max(uMax, cornerU[corner]);
                        vMin = Math.min(vMin, cornerV[corner]);
                        vMax = Math.max(vMax, cornerV[corner]);
                    }
                    float uSpan = Math.max(1.0E-4F, uMax - uMin);
                    float vSpan = Math.max(1.0E-4F, vMax - vMin);
                    for (int corner = 0; corner < 4; corner++) {
                        corners[corner] = transform(matrix, corners[corner]);
                    }
                    float[] normal = PifuQuadMath.normal(corners);
                    int packedNormal = PifuQuadMath.packNormal(normal);

                    int[] vertices = new int[32];
                    for (int corner = 0; corner < 4; corner++) {
                        float fu = (cornerU[corner] - uMin) / uSpan;
                        float fv = (cornerV[corner] - vMin) / vSpan;
                        float u = uvRect[2] >= 0.0F ? uvRect[0] + uvRect[2] * fu : uvRect[0] + uvRect[2] * (1.0F - fu);
                        float v = uvRect[3] >= 0.0F ? uvRect[1] + uvRect[3] * fv : uvRect[1] + uvRect[3] * (1.0F - fv);
                        int offset = corner * 8;
                        vertices[offset] = Float.floatToRawIntBits(corners[corner][0] / 16.0F);
                        vertices[offset + 1] = Float.floatToRawIntBits(corners[corner][1] / 16.0F);
                        vertices[offset + 2] = Float.floatToRawIntBits(corners[corner][2] / 16.0F);
                        vertices[offset + 3] = -1;
                        // getU/getV 收 0..1 的比例（像素 / 贴图宽度），不是 16 空间
                        vertices[offset + 4] = Float.floatToRawIntBits(sprite.getU(u / Math.max(1.0F, geo.texWidth())));
                        vertices[offset + 5] = Float.floatToRawIntBits(sprite.getV(v / Math.max(1.0F, geo.texHeight())));
                        vertices[offset + 6] = 0;
                        vertices[offset + 7] = packedNormal;
                    }
                    out.add(new net.minecraft.client.renderer.block.model.BakedQuad(
                            vertices, -1, direction(index), sprite, true));
                }
            }
        }
        return out;
    }

    // ---------------------------------------------------------------- 矩阵

    /**
     * 把 bedrock 模型搬到物品空间：包围盒中心移到原点，最长边缩到 16 像素。
     *
     * <p>bedrock 建模器的原点在模型中间偏下，而 MC 的物品 display 是围绕「模型中心 = 原点、
     * 16 像素 = 1 格」标定的（原版刀那套数值也是照这个标定的）。不归一化直接套 display，
     * 拿在手里就会整体偏移、还会因为尺寸过大穿出屏幕。</p>
     */
    public float[][] normalizing() {
        if (this.normalizing != null) {
            return this.normalizing;
        }
        float minX = Float.MAX_VALUE;
        float minY = Float.MAX_VALUE;
        float minZ = Float.MAX_VALUE;
        float maxX = -Float.MAX_VALUE;
        float maxY = -Float.MAX_VALUE;
        float maxZ = -Float.MAX_VALUE;
        for (McsGeo.Bone bone : this.geo.drawn()) {
            for (McsGeo.Cube cube : bone.cubes()) {
                for (int axis = 0; axis < 3; axis++) {
                    float low = Math.min(cube.from()[axis], cube.to()[axis]);
                    float high = Math.max(cube.from()[axis], cube.to()[axis]);
                    if (axis == 0) {
                        minX = Math.min(minX, low);
                        maxX = Math.max(maxX, high);
                    } else if (axis == 1) {
                        minY = Math.min(minY, low);
                        maxY = Math.max(maxY, high);
                    } else {
                        minZ = Math.min(minZ, low);
                        maxZ = Math.max(maxZ, high);
                    }
                }
            }
        }
        float[][] matrix = identity();
        if (minX > maxX) {
            this.normalizing = matrix;
            return matrix;
        }
        float extent = Math.max(maxX - minX, Math.max(maxY - minY, maxZ - minZ));
        float scale = extent <= 1.0E-3F ? 1.0F : 16.0F / extent;
        matrix[0][0] = scale;
        matrix[1][1] = scale;
        matrix[2][2] = scale;
        matrix[0][3] = -(minX + maxX) * 0.5F * scale;
        matrix[1][3] = -(minY + maxY) * 0.5F * scale;
        matrix[2][3] = -(minZ + maxZ) * 0.5F * scale;
        this.normalizing = matrix;
        return matrix;
    }

    private static float[][] local(float[] pivot, float[] rotationDegrees, float[] position, float[] scale) {
        float[][] translate = identity();
        translate[0][3] = pivot[0] + position[0];
        translate[1][3] = pivot[1] + position[1];
        translate[2][3] = pivot[2] + position[2];
        float[][] rotate = rotation(rotationDegrees);
        float[][] scaleMatrix = identity();
        scaleMatrix[0][0] = scale[0];
        scaleMatrix[1][1] = scale[1];
        scaleMatrix[2][2] = scale[2];
        float[][] back = identity();
        back[0][3] = -pivot[0];
        back[1][3] = -pivot[1];
        back[2][3] = -pivot[2];
        return multiply(multiply(multiply(translate, rotate), scaleMatrix), back);
    }

    /** R = Rz·Ry·Rx（与 MC 的 display 顺序一致，本项目实测过）。 */
    static float[][] rotation(float[] degrees) {
        double rx = Math.toRadians(degrees[0]);
        double ry = Math.toRadians(degrees[1]);
        double rz = Math.toRadians(degrees[2]);
        float[][] x = identity();
        x[1][1] = (float) Math.cos(rx);
        x[1][2] = (float) -Math.sin(rx);
        x[2][1] = (float) Math.sin(rx);
        x[2][2] = (float) Math.cos(rx);
        float[][] y = identity();
        y[0][0] = (float) Math.cos(ry);
        y[0][2] = (float) Math.sin(ry);
        y[2][0] = (float) -Math.sin(ry);
        y[2][2] = (float) Math.cos(ry);
        float[][] z = identity();
        z[0][0] = (float) Math.cos(rz);
        z[0][1] = (float) -Math.sin(rz);
        z[1][0] = (float) Math.sin(rz);
        z[1][1] = (float) Math.cos(rz);
        return multiply(multiply(z, y), x);
    }

    static float[][] identity() {
        return new float[][] {
            {1.0F, 0.0F, 0.0F, 0.0F},
            {0.0F, 1.0F, 0.0F, 0.0F},
            {0.0F, 0.0F, 1.0F, 0.0F},
            {0.0F, 0.0F, 0.0F, 1.0F},
        };
    }

    static float[][] multiply(float[][] a, float[][] b) {
        float[][] out = new float[4][4];
        for (int row = 0; row < 4; row++) {
            for (int column = 0; column < 4; column++) {
                float sum = 0.0F;
                for (int k = 0; k < 4; k++) {
                    sum += a[row][k] * b[k][column];
                }
                out[row][column] = sum;
            }
        }
        return out;
    }

    static float[] transform(float[][] matrix, float[] point) {
        return new float[] {
            matrix[0][0] * point[0] + matrix[0][1] * point[1] + matrix[0][2] * point[2] + matrix[0][3],
            matrix[1][0] * point[0] + matrix[1][1] * point[1] + matrix[1][2] * point[2] + matrix[1][3],
            matrix[2][0] * point[0] + matrix[2][1] * point[1] + matrix[2][2] * point[2] + matrix[2][3],
        };
    }

    private static boolean same(float[] a, float[] b) {
        return Math.abs(a[0] - b[0]) < 1.0E-4F && Math.abs(a[1] - b[1]) < 1.0E-4F && Math.abs(a[2] - b[2]) < 1.0E-4F;
    }

    /**
     * 每个面的 UV 切向：{u 方向(3), v 方向(3)}。bedrock/Blockbench 的"朝外看"约定 ——
     * u 向右、v 向下，同一块贴图在不同面上转法不同，必须按面分别投影。
     */
    private static float[] faceAxes(String key) {
        return switch (key) {
            case "north" -> new float[] {-1.0F, 0.0F, 0.0F, 0.0F, -1.0F, 0.0F};
            case "south" -> new float[] {1.0F, 0.0F, 0.0F, 0.0F, -1.0F, 0.0F};
            case "west" -> new float[] {0.0F, 0.0F, 1.0F, 0.0F, -1.0F, 0.0F};
            case "east" -> new float[] {0.0F, 0.0F, -1.0F, 0.0F, -1.0F, 0.0F};
            case "up" -> new float[] {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, 1.0F};
            default -> new float[] {1.0F, 0.0F, 0.0F, 0.0F, 0.0F, -1.0F};
        };
    }

    /** 面的 uv 矩形（像素空间）：{u, v, 宽(带符号), 高(带符号)}。 */
    private static float[] faceRect(McsGeo.Face face) {
        return new float[] {face.u1(), face.v1(), face.u2() - face.u1(), face.v2() - face.v1()};
    }

    static int faceIndex(String key) {        return switch (key) {
            case "north" -> PifuQuadMath.NORTH;
            case "south" -> PifuQuadMath.SOUTH;
            case "west" -> PifuQuadMath.WEST;
            case "east" -> PifuQuadMath.EAST;
            case "up" -> PifuQuadMath.UP;
            case "down" -> PifuQuadMath.DOWN;
            default -> -1;
        };
    }

    static Direction direction(int face) {
        return switch (face) {
            case PifuQuadMath.NORTH -> Direction.NORTH;
            case PifuQuadMath.SOUTH -> Direction.SOUTH;
            case PifuQuadMath.WEST -> Direction.WEST;
            case PifuQuadMath.EAST -> Direction.EAST;
            case PifuQuadMath.UP -> Direction.UP;
            default -> Direction.DOWN;
        };
    }

    /** 贴图精灵（bake 时解析一次）。 */
    public static Function<Material, TextureAtlasSprite> unused() {
        return null;
    }
}
