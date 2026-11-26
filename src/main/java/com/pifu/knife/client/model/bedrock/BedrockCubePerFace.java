package com.pifu.knife.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pifu.knife.client.resource.pojo.model.FaceItem;
import com.pifu.knife.client.resource.pojo.model.FaceUVsItem;
import net.minecraft.core.Direction;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

/**
 * 逐面 UV 骨骼方块：
 * <ul>
 *   <li>构造期直接剔除 {@link FaceItem#EMPTY} 退化空面，减少 ~30% 无效顶点提交；</li>
 *   <li>支持将静态旋转方块预烘焙进父骨局部坐标系；</li>
 *   <li>{@link #compile} 零堆对象分配（直接使用 {@code addVertex(Matrix4f, x, y, z)} 与内联法线矩阵乘法）。</li>
 * </ul>
 */
public class BedrockCubePerFace implements BedrockCube {
    public final float minX;
    public final float minY;
    public final float minZ;
    public final float maxX;
    public final float maxY;
    public final float maxZ;
    private final BedrockPolygon[] polygons;

    public BedrockCubePerFace(float x, float y, float z, float width, float height, float depth,
                              float delta, float texWidth, float texHeight, FaceUVsItem faces) {
        this.minX = x;
        this.minY = y;
        this.minZ = z;
        this.maxX = x + width;
        this.maxY = y + height;
        this.maxZ = z + depth;
        float xEnd = x + width;
        float yEnd = y + height;
        float zEnd = z + depth;
        BedrockVertex vertex1 = new BedrockVertex(x -= delta, y -= delta, z -= delta, 0.0f, 0.0f);
        BedrockVertex vertex2 = new BedrockVertex(xEnd += delta, y, z, 0.0f, 8.0f);
        BedrockVertex vertex3 = new BedrockVertex(xEnd, yEnd += delta, z, 8.0f, 8.0f);
        BedrockVertex vertex4 = new BedrockVertex(x, yEnd, z, 8.0f, 0.0f);
        BedrockVertex vertex5 = new BedrockVertex(x, y, zEnd += delta, 0.0f, 0.0f);
        BedrockVertex vertex6 = new BedrockVertex(xEnd, y, zEnd, 0.0f, 8.0f);
        BedrockVertex vertex7 = new BedrockVertex(xEnd, yEnd, zEnd, 8.0f, 8.0f);
        BedrockVertex vertex8 = new BedrockVertex(x, yEnd, zEnd, 8.0f, 0.0f);

        BedrockPolygon[] temp = new BedrockPolygon[6];
        int count = 0;
        BedrockPolygon p;
        if ((p = buildQuad(vertex6, vertex2, vertex3, vertex7, texWidth, texHeight, Direction.EAST, faces)) != null) temp[count++] = p;
        if ((p = buildQuad(vertex1, vertex5, vertex8, vertex4, texWidth, texHeight, Direction.WEST, faces)) != null) temp[count++] = p;
        if ((p = buildQuad(vertex6, vertex5, vertex1, vertex2, texWidth, texHeight, Direction.DOWN, faces)) != null) temp[count++] = p;
        if ((p = buildQuad(vertex3, vertex4, vertex8, vertex7, texWidth, texHeight, Direction.UP, faces)) != null) temp[count++] = p;
        if ((p = buildQuad(vertex2, vertex1, vertex4, vertex3, texWidth, texHeight, Direction.NORTH, faces)) != null) temp[count++] = p;
        if ((p = buildQuad(vertex5, vertex6, vertex7, vertex8, texWidth, texHeight, Direction.SOUTH, faces)) != null) temp[count++] = p;

        if (count == 6) {
            this.polygons = temp;
        } else {
            this.polygons = new BedrockPolygon[count];
            System.arraycopy(temp, 0, this.polygons, 0, count);
        }
    }

    private static BedrockPolygon buildQuad(BedrockVertex v0, BedrockVertex v1, BedrockVertex v2, BedrockVertex v3,
                                            float texWidth, float texHeight, Direction direction, FaceUVsItem faces) {
        FaceItem face = faces.getFace(direction);
        if (face == null || face == FaceItem.EMPTY) {
            return null;
        }
        float u1 = face.getUv()[0];
        float v1Coord = face.getUv()[1];
        float u2 = u1 + face.getUvSize()[0];
        float v2Coord = v1Coord + face.getUvSize()[1];
        return new BedrockPolygon(new BedrockVertex[]{v0, v1, v2, v3}, u1, v1Coord, u2, v2Coord,
                texWidth, texHeight, false, direction);
    }

    public boolean isEmpty() {
        return this.polygons.length == 0;
    }

    /** 加载期将静态旋转方块的顶点与法线预烘焙进父骨局部坐标系。 */
    public void transformLocal(Matrix4f pose, Matrix3f normalMat) {
        for (int i = 0; i < this.polygons.length; i++) {
            this.polygons[i] = this.polygons[i].transformed(pose, normalMat);
        }
    }

    @Override
    public void compile(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay,
                        float red, float green, float blue, float alpha) {
        Matrix4f m = pose.pose();
        Matrix3f nm = pose.normal();
        float nm00 = nm.m00(), nm10 = nm.m10(), nm20 = nm.m20();
        float nm01 = nm.m01(), nm11 = nm.m11(), nm21 = nm.m21();
        float nm02 = nm.m02(), nm12 = nm.m12(), nm22 = nm.m22();
        for (BedrockPolygon polygon : this.polygons) {
            float px = polygon.nx;
            float py = polygon.ny;
            float pz = polygon.nz;
            float nx = nm00 * px + nm10 * py + nm20 * pz;
            float ny = nm01 * px + nm11 * py + nm21 * pz;
            float nz = nm02 * px + nm12 * py + nm22 * pz;
            for (BedrockVertex vertex : polygon.vertices) {
                consumer.addVertex(m, vertex.x, vertex.y, vertex.z)
                        .setColor(red, green, blue, alpha)
                        .setUv(vertex.u, vertex.v)
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(nx, ny, nz);
            }
        }
    }
}
