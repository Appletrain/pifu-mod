package com.pifu.knife.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import net.minecraft.core.Direction;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public class BedrockCubeBox implements BedrockCube {
    public final float minX;
    public final float minY;
    public final float minZ;
    public final float maxX;
    public final float maxY;
    public final float maxZ;
    private final BedrockPolygon[] polygons;

    public BedrockCubeBox(float texOffX, float texOffY, float x, float y, float z,
                          float width, float height, float depth, float delta, boolean mirror,
                          float texWidth, float texHeight) {
        this.minX = x;
        this.minY = y;
        this.minZ = z;
        this.maxX = x + width;
        this.maxY = y + height;
        this.maxZ = z + depth;
        this.polygons = new BedrockPolygon[6];
        float xEnd = x + width;
        float yEnd = y + height;
        float zEnd = z + depth;
        x -= delta;
        y -= delta;
        z -= delta;
        xEnd += delta;
        yEnd += delta;
        zEnd += delta;
        if (mirror) {
            float tmp = xEnd;
            xEnd = x;
            x = tmp;
        }
        BedrockVertex vertex1 = new BedrockVertex(x, y, z, 0.0f, 0.0f);
        BedrockVertex vertex2 = new BedrockVertex(xEnd, y, z, 0.0f, 8.0f);
        BedrockVertex vertex3 = new BedrockVertex(xEnd, yEnd, z, 8.0f, 8.0f);
        BedrockVertex vertex4 = new BedrockVertex(x, yEnd, z, 8.0f, 0.0f);
        BedrockVertex vertex5 = new BedrockVertex(x, y, zEnd, 0.0f, 0.0f);
        BedrockVertex vertex6 = new BedrockVertex(xEnd, y, zEnd, 0.0f, 8.0f);
        BedrockVertex vertex7 = new BedrockVertex(xEnd, yEnd, zEnd, 8.0f, 8.0f);
        BedrockVertex vertex8 = new BedrockVertex(x, yEnd, zEnd, 8.0f, 0.0f);
        int dx = (int)width;
        int dy = (int)height;
        int dz = (int)depth;
        float p1 = texOffX + (float)dz;
        float p2 = texOffX + (float)dz + (float)dx;
        float p3 = texOffX + (float)dz + (float)dx + (float)dx;
        float p4 = texOffX + (float)dz + (float)dx + (float)dz;
        float p5 = texOffX + (float)dz + (float)dx + (float)dz + (float)dx;
        float p6 = texOffY + (float)dz;
        float p7 = texOffY + (float)dz + (float)dy;
        float p8 = texOffY;
        float p9 = texOffX;
        this.polygons[2] = new BedrockPolygon(new BedrockVertex[]{vertex6, vertex5, vertex1, vertex2}, p1, p8, p2, p6, texWidth, texHeight, mirror, Direction.DOWN);
        this.polygons[3] = new BedrockPolygon(new BedrockVertex[]{vertex3, vertex4, vertex8, vertex7}, p2, p6, p3, p8, texWidth, texHeight, mirror, Direction.UP);
        this.polygons[1] = new BedrockPolygon(new BedrockVertex[]{vertex1, vertex5, vertex8, vertex4}, p9, p6, p1, p7, texWidth, texHeight, mirror, Direction.WEST);
        this.polygons[4] = new BedrockPolygon(new BedrockVertex[]{vertex2, vertex1, vertex4, vertex3}, p1, p6, p2, p7, texWidth, texHeight, mirror, Direction.NORTH);
        this.polygons[0] = new BedrockPolygon(new BedrockVertex[]{vertex6, vertex2, vertex3, vertex7}, p2, p6, p4, p7, texWidth, texHeight, mirror, Direction.EAST);
        this.polygons[5] = new BedrockPolygon(new BedrockVertex[]{vertex5, vertex6, vertex7, vertex8}, p4, p6, p5, p7, texWidth, texHeight, mirror, Direction.SOUTH);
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
