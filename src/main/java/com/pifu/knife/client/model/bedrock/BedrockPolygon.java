package com.pifu.knife.client.model.bedrock;

import net.minecraft.core.Direction;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Vector3f;

public class BedrockPolygon {
    public final BedrockVertex[] vertices;
    public final float nx;
    public final float ny;
    public final float nz;

    public BedrockPolygon(BedrockVertex[] vertices, float u1, float v1, float u2, float v2,
                          float texWidth, float texHeight, boolean mirror, Direction direction) {
        this.vertices = vertices;
        vertices[0] = vertices[0].remap(u2 / texWidth, v1 / texHeight);
        vertices[1] = vertices[1].remap(u1 / texWidth, v1 / texHeight);
        vertices[2] = vertices[2].remap(u1 / texWidth, v2 / texHeight);
        vertices[3] = vertices[3].remap(u2 / texWidth, v2 / texHeight);
        if (mirror) {
            int i = vertices.length;
            for (int j = 0; j < i / 2; ++j) {
                BedrockVertex bedrockVertex = vertices[j];
                vertices[j] = vertices[i - 1 - j];
                vertices[i - 1 - j] = bedrockVertex;
            }
        }
        Vector3f step = direction.step();
        this.nx = mirror ? -step.x() : step.x();
        this.ny = step.y();
        this.nz = step.z();
    }

    private BedrockPolygon(BedrockVertex[] vertices, float nx, float ny, float nz) {
        this.vertices = vertices;
        this.nx = nx;
        this.ny = ny;
        this.nz = nz;
    }

    /** 将本面的顶点和法线预烘焙到父骨局部坐标系。 */
    public BedrockPolygon transformed(Matrix4f pose, Matrix3f normalMat) {
        BedrockVertex[] out = new BedrockVertex[this.vertices.length];
        for (int i = 0; i < this.vertices.length; i++) {
            out[i] = this.vertices[i].transform(pose);
        }
        float tnx = normalMat.m00() * this.nx + normalMat.m10() * this.ny + normalMat.m20() * this.nz;
        float tny = normalMat.m01() * this.nx + normalMat.m11() * this.ny + normalMat.m21() * this.nz;
        float tnz = normalMat.m02() * this.nx + normalMat.m12() * this.ny + normalMat.m22() * this.nz;
        return new BedrockPolygon(out, tnx, tny, tnz);
    }
}
