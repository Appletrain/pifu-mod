/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.mojang.blaze3d.vertex.PoseStack$Pose
 *  com.mojang.blaze3d.vertex.VertexConsumer
 *  net.minecraft.core.Direction
 *  org.joml.Matrix3f
 *  org.joml.Matrix3fc
 *  org.joml.Matrix4f
 *  org.joml.Matrix4fc
 *  org.joml.Vector3f
 *  org.joml.Vector3fc
 *  org.joml.Vector4f
 */
package com.pifu.knife.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pifu.knife.client.model.bedrock.BedrockCube;
import com.pifu.knife.client.model.bedrock.BedrockPolygon;
import com.pifu.knife.client.model.bedrock.BedrockVertex;
import com.pifu.knife.client.resource.pojo.model.FaceItem;
import com.pifu.knife.client.resource.pojo.model.FaceUVsItem;
import net.minecraft.core.Direction;
import org.joml.Matrix3f;
import org.joml.Matrix3fc;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;
import org.joml.Vector4f;

public class BedrockCubePerFace
implements BedrockCube {
    private static final BedrockVertex EMPTY = new BedrockVertex(0.0f, 0.0f, 0.0f, 0.0f, 0.0f);
    private static final BedrockVertex[] EMPTY_VERTEX = new BedrockVertex[]{EMPTY, EMPTY, EMPTY, EMPTY};
    public final float minX;
    public final float minY;
    public final float minZ;
    public final float maxX;
    public final float maxY;
    public final float maxZ;
    private final BedrockPolygon[] polygons;

    public BedrockCubePerFace(float x, float y, float z, float width, float height, float depth, float delta, float texWidth, float texHeight, FaceUVsItem faces) {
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
        BedrockVertex vertex1 = new BedrockVertex(x -= delta, y -= delta, z -= delta, 0.0f, 0.0f);
        BedrockVertex vertex2 = new BedrockVertex(xEnd += delta, y, z, 0.0f, 8.0f);
        BedrockVertex vertex3 = new BedrockVertex(xEnd, yEnd += delta, z, 8.0f, 8.0f);
        BedrockVertex vertex4 = new BedrockVertex(x, yEnd, z, 8.0f, 0.0f);
        BedrockVertex vertex5 = new BedrockVertex(x, y, zEnd += delta, 0.0f, 0.0f);
        BedrockVertex vertex6 = new BedrockVertex(xEnd, y, zEnd, 0.0f, 8.0f);
        BedrockVertex vertex7 = new BedrockVertex(xEnd, yEnd, zEnd, 8.0f, 8.0f);
        BedrockVertex vertex8 = new BedrockVertex(x, yEnd, zEnd, 8.0f, 0.0f);
        this.polygons[2] = this.getTexturedQuad(new BedrockVertex[]{vertex6, vertex5, vertex1, vertex2}, texWidth, texHeight, Direction.DOWN, faces);
        this.polygons[3] = this.getTexturedQuad(new BedrockVertex[]{vertex3, vertex4, vertex8, vertex7}, texWidth, texHeight, Direction.UP, faces);
        this.polygons[1] = this.getTexturedQuad(new BedrockVertex[]{vertex1, vertex5, vertex8, vertex4}, texWidth, texHeight, Direction.WEST, faces);
        this.polygons[4] = this.getTexturedQuad(new BedrockVertex[]{vertex2, vertex1, vertex4, vertex3}, texWidth, texHeight, Direction.NORTH, faces);
        this.polygons[0] = this.getTexturedQuad(new BedrockVertex[]{vertex6, vertex2, vertex3, vertex7}, texWidth, texHeight, Direction.EAST, faces);
        this.polygons[5] = this.getTexturedQuad(new BedrockVertex[]{vertex5, vertex6, vertex7, vertex8}, texWidth, texHeight, Direction.SOUTH, faces);
    }

    private BedrockPolygon getTexturedQuad(BedrockVertex[] positionsIn, float texWidth, float texHeight, Direction direction, FaceUVsItem faces) {
        FaceItem face = faces.getFace(direction);
        float u1 = face.getUv()[0];
        float v1 = face.getUv()[1];
        float u2 = u1 + face.getUvSize()[0];
        float v2 = v1 + face.getUvSize()[1];
        if (face == FaceItem.EMPTY) {
            return new BedrockPolygon(EMPTY_VERTEX, u1, v1, u2, v2, texWidth, texHeight, false, direction);
        }
        return new BedrockPolygon(positionsIn, u1, v1, u2, v2, texWidth, texHeight, false, direction);
    }

    @Override
    public void compile(PoseStack.Pose pose, VertexConsumer consumer, int light, int overlay, float red, float green, float blue, float alpha) {
        Matrix4f matrix4f = pose.pose();
        Matrix3f matrix3f = pose.normal();
        for (BedrockPolygon polygon : this.polygons) {
            Vector3f vector3f = new Vector3f((Vector3fc)polygon.normal);
            vector3f.mul((Matrix3fc)matrix3f);
            float nx = vector3f.x();
            float ny = vector3f.y();
            float nz = vector3f.z();
            for (BedrockVertex vertex : polygon.vertices) {
                float x = vertex.pos.x() / 16.0f;
                float y = vertex.pos.y() / 16.0f;
                float z = vertex.pos.z() / 16.0f;
                Vector4f vector4f = new Vector4f(x, y, z, 1.0f);
                vector4f.mul((Matrix4fc)matrix4f);
                consumer.addVertex(vector4f.x(), vector4f.y(), vector4f.z())
                        .setColor(red, green, blue, alpha)
                        .setUv(vertex.u, vertex.v)
                        .setOverlay(overlay)
                        .setLight(light)
                        .setNormal(nx, ny, nz);
            }
        }
    }
}

