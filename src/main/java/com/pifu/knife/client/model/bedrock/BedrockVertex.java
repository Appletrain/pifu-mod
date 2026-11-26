package com.pifu.knife.client.model.bedrock;

import org.joml.Matrix4f;
import org.joml.Vector3f;

/**
 * 骨骼顶点：坐标在构造期即预除以 16（以方块为单位存储原始 float），
 * 消除渲染热路径中每顶点除 16 与 Vector4f 堆分配。
 */
public class BedrockVertex {
    public final float x;
    public final float y;
    public final float z;
    public final float u;
    public final float v;

    /** 从模型像素单位（1/16 格）构造，构造时直接换算为方块单位。 */
    public BedrockVertex(float x, float y, float z, float u, float v) {
        this.x = x * 0.0625f;
        this.y = y * 0.0625f;
        this.z = z * 0.0625f;
        this.u = u;
        this.v = v;
    }

    public BedrockVertex(Vector3f pos, float u, float v) {
        this(pos.x(), pos.y(), pos.z(), u, v);
    }

    private BedrockVertex(float scaledX, float scaledY, float scaledZ, float u, float v, boolean scaled) {
        this.x = scaledX;
        this.y = scaledY;
        this.z = scaledZ;
        this.u = u;
        this.v = v;
    }

    public static BedrockVertex fromScaled(float x, float y, float z, float u, float v) {
        return new BedrockVertex(x, y, z, u, v, true);
    }

    public BedrockVertex remap(float u, float v) {
        return new BedrockVertex(this.x, this.y, this.z, u, v, true);
    }

    /** 将顶点按局部刚体变换矩阵预烘焙到父骨局部坐标系（返回新实例，不共享可变状态）。 */
    public BedrockVertex transform(Matrix4f m) {
        float tx = m.m00() * this.x + m.m10() * this.y + m.m20() * this.z + m.m30();
        float ty = m.m01() * this.x + m.m11() * this.y + m.m21() * this.z + m.m31();
        float tz = m.m02() * this.x + m.m12() * this.y + m.m22() * this.z + m.m32();
        return new BedrockVertex(tx, ty, tz, this.u, this.v, true);
    }
}
