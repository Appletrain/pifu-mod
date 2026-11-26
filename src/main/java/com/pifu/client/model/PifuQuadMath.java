package com.pifu.client.model;

/**
 * 自建几何的纯数学部分：<b>不引用任何 Minecraft 类</b>，因此可以被离线单元测试直接跑
 * （见 {@code tools/geometry-test/PifuQuadMathTest.java} 与 {@code tools/Test-PifuQuadMath.ps1}）。
 *
 * <p>面顺序与 {@link PifuMeshModel} 一致：{@code north, south, west, east, up, down}。</p>
 *
 * <p>约定（与项目里的离线预览渲染器一致，预览已用真投稿核对过纹理对位）：</p>
 * <ul>
 *   <li>角 0↔UV 的 (u1,v2)、1↔(u2,v2)、2↔(u2,v1)、3↔(u1,v1)；</li>
 *   <li>Euler 旋转按 {@code R = Rx·Ry·Rz} 施加，绕元素的 {@code origin}；单轴时与顺序无关；</li>
 *   <li><b>缠绕方向按"旋转后的外法线"校正</b>：先把面的原始朝向也一起旋转，再要求
 *       {@code cross(p1-p0, p2-p0)} 与它同向。早期版本拿<b>未旋转</b>的朝向去比，
 *       元素一旦转 90°/180°（或任意角度）法线就会朝里，光照与背面剔除都会不对。</li>
 * </ul>
 */
public final class PifuQuadMath {

    public static final int NORTH = 0;
    public static final int SOUTH = 1;
    public static final int WEST = 2;
    public static final int EAST = 3;
    public static final int UP = 4;
    public static final int DOWN = 5;

    private static final float[] NO_ORIGIN = {0.0F, 0.0F, 0.0F};

    private PifuQuadMath() {
    }

    /** 面的原始外法线（未旋转）。 */
    public static float[] faceDirection(int face) {
        return switch (face) {
            case NORTH -> new float[]{0.0F, 0.0F, -1.0F};
            case SOUTH -> new float[]{0.0F, 0.0F, 1.0F};
            case WEST -> new float[]{-1.0F, 0.0F, 0.0F};
            case EAST -> new float[]{1.0F, 0.0F, 0.0F};
            case UP -> new float[]{0.0F, 1.0F, 0.0F};
            default -> new float[]{0.0F, -1.0F, 0.0F};
        };
    }

    /** 面的 4 个角（未旋转，顺序固定）。 */
    public static float[][] corners(int face, float[] low, float[] high) {
        float x0 = low[0];
        float y0 = low[1];
        float z0 = low[2];
        float x1 = high[0];
        float y1 = high[1];
        float z1 = high[2];
        return switch (face) {
            case NORTH -> new float[][]{{x0, y0, z0}, {x1, y0, z0}, {x1, y1, z0}, {x0, y1, z0}};
            case SOUTH -> new float[][]{{x1, y0, z1}, {x0, y0, z1}, {x0, y1, z1}, {x1, y1, z1}};
            case WEST -> new float[][]{{x0, y0, z0}, {x0, y0, z1}, {x0, y1, z1}, {x0, y1, z0}};
            case EAST -> new float[][]{{x1, y0, z1}, {x1, y0, z0}, {x1, y1, z0}, {x1, y1, z1}};
            case UP -> new float[][]{{x0, y1, z0}, {x1, y1, z0}, {x1, y1, z1}, {x0, y1, z1}};
            default -> new float[][]{{x0, y0, z1}, {x1, y0, z1}, {x1, y0, z0}, {x0, y0, z0}};
        };
    }

    /** 每面的 4 个角对应 UV 矩形的哪一角：0 = u1/v1 端，1 = u2/v2 端。 */
    public static int[][] uvCorners(int face) {
        return switch (face) {
            case NORTH, SOUTH -> new int[][]{{0, 1}, {1, 1}, {1, 0}, {0, 0}};
            case WEST, EAST -> new int[][]{{1, 1}, {0, 1}, {0, 0}, {1, 0}};
            default -> new int[][]{{0, 0}, {1, 0}, {1, 1}, {0, 1}};
        };
    }

    /** 面内 UV 的 0/90/180/270 旋转（与 vanilla {@code BlockFaceUV} 的步进语义一致）。 */
    public static int[] rotateUvCorner(int[] corner, int rotationDegrees) {
        int u = corner[0];
        int v = corner[1];
        return switch (((rotationDegrees % 360) + 360) % 360) {
            case 90 -> new int[]{v, 1 - u};
            case 180 -> new int[]{1 - u, 1 - v};
            case 270 -> new int[]{1 - v, u};
            default -> new int[]{u, v};
        };
    }

    /** 预计算的 3×3 Euler 旋转矩阵（R = Rz·Ry·Rx），供单个元素的全部 6 个面复用，避免每面重复计算 36 次三角函数。 */
    public static final class RotationMatrix {
        public final boolean identity;
        private final double m00, m01, m02;
        private final double m10, m11, m12;
        private final double m20, m21, m22;

        private RotationMatrix(boolean identity,
                               double m00, double m01, double m02,
                               double m10, double m11, double m12,
                               double m20, double m21, double m22) {
            this.identity = identity;
            this.m00 = m00; this.m01 = m01; this.m02 = m02;
            this.m10 = m10; this.m11 = m11; this.m12 = m12;
            this.m20 = m20; this.m21 = m21; this.m22 = m22;
        }

        public static RotationMatrix of(float[] rotation) {
            if (rotation[0] == 0.0F && rotation[1] == 0.0F && rotation[2] == 0.0F) {
                return IDENTITY;
            }
            double rx = Math.toRadians(rotation[0]);
            double ry = Math.toRadians(rotation[1]);
            double rz = Math.toRadians(rotation[2]);
            double cx = Math.cos(rx), sx = Math.sin(rx);
            double cy = Math.cos(ry), sy = Math.sin(ry);
            double cz = Math.cos(rz), sz = Math.sin(rz);
            // Matches rotate(): Rx then Ry then Rz:
            // y1 = y*cx - z*sx,  z1 = y*sx + z*cx
            // x2 = x*cy + z1*sy = x*cy + y*(sx*sy) + z*(cx*sy)
            // z2 = -x*sy + z1*cy = -x*sy + y*(sx*cy) + z*(cx*cy)
            // x3 = x2*cz - y1*sz = x*(cy*cz) + y*(sx*sy*cz - cx*sz) + z*(cx*sy*cz + sx*sz)
            // y3 = x2*sz + y1*cz = x*(cy*sz) + y*(sx*sy*sz + cx*cz) + z*(cx*sy*sz - sx*cz)
            return new RotationMatrix(
                    false,
                    cy * cz, sx * sy * cz - cx * sz, cx * sy * cz + sx * sz,
                    cy * sz, sx * sy * sz + cx * cz, cx * sy * sz - sx * cz,
                    -sy,     sx * cy,                cx * cy
            );
        }

        public static final RotationMatrix IDENTITY = new RotationMatrix(
                true, 1, 0, 0, 0, 1, 0, 0, 0, 1);

        public float[] apply(float[] point, float[] origin) {
            if (identity) {
                return new float[]{point[0], point[1], point[2]};
            }
            double x = point[0] - origin[0];
            double y = point[1] - origin[1];
            double z = point[2] - origin[2];
            return new float[]{
                    (float) (m00 * x + m01 * y + m02 * z) + origin[0],
                    (float) (m10 * x + m11 * y + m12 * z) + origin[1],
                    (float) (m20 * x + m21 * y + m22 * z) + origin[2]
            };
        }

        public float[] applyDirection(float[] dir) {
            if (identity) {
                return new float[]{dir[0], dir[1], dir[2]};
            }
            double x = dir[0], y = dir[1], z = dir[2];
            return new float[]{
                    (float) (m00 * x + m01 * y + m02 * z),
                    (float) (m10 * x + m11 * y + m12 * z),
                    (float) (m20 * x + m21 * y + m22 * z)
            };
        }
    }

    /** 复用预计算旋转矩阵生成单面四角，同时将是否交换过角 1/3 写入 {@code swappedOut[0]}。 */
    public static float[][] quad(int face, float[] low, float[] high, RotationMatrix matrix, float[] origin,
                                 boolean[] swappedOut) {
        float[][] corners = corners(face, low, high);
        if (!matrix.identity) {
            for (int index = 0; index < 4; index++) {
                corners[index] = matrix.apply(corners[index], origin);
            }
        }
        float[] expected = matrix.applyDirection(faceDirection(face));
        boolean swapped = dot(normal(corners), expected) < 0.0F;
        if (swapped) {
            float[] tmp = corners[1];
            corners[1] = corners[3];
            corners[3] = tmp;
        }
        if (swappedOut != null && swappedOut.length > 0) {
            swappedOut[0] = swapped;
        }
        return corners;
    }

    /** 把点按 Euler（度）绕 origin 旋转：R = Rz·Ry·Rx（与 Minecraft/Blockbench 的 rotationXYZ 一致）。 */
    public static float[] rotate(float[] point, float[] rotation, float[] origin) {
        double x = point[0] - origin[0];
        double y = point[1] - origin[1];
        double z = point[2] - origin[2];
        if (rotation[0] == 0.0F && rotation[1] == 0.0F && rotation[2] == 0.0F) {
            return new float[]{point[0], point[1], point[2]};
        }
        double radiansX = Math.toRadians(rotation[0]);
        double radiansY = Math.toRadians(rotation[1]);
        double radiansZ = Math.toRadians(rotation[2]);
        // 先绕 X（MC 的 rotationXYZ 就是"X 先转"；单轴时与顺序无关，双轴/三轴必须一致）
        double cx = Math.cos(radiansX);
        double sx = Math.sin(radiansX);
        double y1 = y * cx - z * sx;
        double z1 = y * sx + z * cx;
        // 再绕 Y
        double cy = Math.cos(radiansY);
        double sy = Math.sin(radiansY);
        double x2 = x * cy + z1 * sy;
        double z2 = -x * sy + z1 * cy;
        // 最后绕 Z
        double cz = Math.cos(radiansZ);
        double sz = Math.sin(radiansZ);
        double x3 = x2 * cz - y1 * sz;
        double y3 = x2 * sz + y1 * cz;
        return new float[]{(float) x3 + origin[0], (float) y3 + origin[1], (float) z2 + origin[2]};
    }

    /**
     * 生成一个面的 4 个角：先旋转，再按<b>旋转后</b>的外法线校正缠绕方向（必要时交换角 1 与角 3）。
     * 返回值与 {@link #uvCorners} 的顺序对应。
     */
    public static float[][] quad(int face, float[] low, float[] high, float[] rotation, float[] origin) {
        float[][] corners = corners(face, low, high);
        for (int index = 0; index < 4; index++) {
            corners[index] = rotate(corners[index], rotation, origin);
        }
        float[] expected = rotate(faceDirection(face), rotation, NO_ORIGIN);
        if (dot(normal(corners), expected) < 0.0F) {
            float[] swapped = corners[1];
            corners[1] = corners[3];
            corners[3] = swapped;
        }
        return corners;
    }

    /** 四边形的法线方向：cross(p1-p0, p2-p0)，已归一化。 */
    public static float[] normal(float[][] corners) {
        return normalize(cross(sub(corners[1], corners[0]), sub(corners[2], corners[0])));
    }

    public static float[] sub(float[] a, float[] b) {
        return new float[]{a[0] - b[0], a[1] - b[1], a[2] - b[2]};
    }

    public static float[] cross(float[] a, float[] b) {
        return new float[]{a[1] * b[2] - a[2] * b[1], a[2] * b[0] - a[0] * b[2], a[0] * b[1] - a[1] * b[0]};
    }

    public static float dot(float[] a, float[] b) {
        return a[0] * b[0] + a[1] * b[1] + a[2] * b[2];
    }

    public static float[] normalize(float[] vector) {
        float length = (float) Math.sqrt(dot(vector, vector));
        if (length < 1.0E-6F) {
            return new float[]{0.0F, 1.0F, 0.0F};
        }
        return new float[]{vector[0] / length, vector[1] / length, vector[2] / length};
    }

    /** 法线打包成顶点数据里的 int（与皮肤包 ClawMeshModel 的写法一致）。 */
    public static int packNormal(float[] normal) {
        return (Math.round(normal[0] * 127.0F) & 255)
                | (Math.round(normal[1] * 127.0F) & 255) << 8
                | (Math.round(normal[2] * 127.0F) & 255) << 16;
    }
}
