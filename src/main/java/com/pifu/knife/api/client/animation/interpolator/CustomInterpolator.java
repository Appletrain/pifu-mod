package com.pifu.knife.api.client.animation.interpolator;

import com.pifu.knife.api.client.animation.AnimationChannelContent;
import com.pifu.knife.util.math.MathUtil;
import org.joml.Quaternionf;

/**
 * 零堆分配优化版动画插值器：每个通道独立持有一组复用 scratch 缓冲，消除每帧数百至数千次 float[]/Quaternionf 分配。
 */
public class CustomInterpolator implements Interpolator {
    private AnimationChannelContent content;
    private float[] out3 = new float[3];
    private float[] out4 = new float[4];
    private float[] tmpA = new float[4];
    private float[] tmpB = new float[4];
    private float[] tmpC = new float[4];
    private float[] tmpD = new float[4];
    private float[] s1Buf = new float[4];
    private float[] s2Buf = new float[4];
    private float[] slerp1Buf = new float[4];
    private float[] slerp2Buf = new float[4];
    private Quaternionf qTmp0 = new Quaternionf();
    private Quaternionf qTmp1 = new Quaternionf();
    private Quaternionf qTmp2 = new Quaternionf();
    private Quaternionf qConj0 = new Quaternionf();
    private Quaternionf qConj1 = new Quaternionf();
    private Quaternionf qLog0 = new Quaternionf();
    private Quaternionf qLog1 = new Quaternionf();
    private Quaternionf qExp = new Quaternionf();

    @Override
    public void compile(AnimationChannelContent content) {
        this.content = content;
    }

    @Override
    public float[] interpolate(int indexFrom, int indexTo, float alpha) {
        AnimationChannelContent.LerpMode fromLerpMode = this.content.lerpModes[indexFrom];
        AnimationChannelContent.LerpMode toLerpMode = this.content.lerpModes[indexTo];
        if (fromLerpMode == AnimationChannelContent.LerpMode.SPHERICAL_LINEAR
                && toLerpMode == AnimationChannelContent.LerpMode.SPHERICAL_LINEAR) {
            return this.doSphericalLinear(indexFrom, indexTo, alpha);
        }
        if (fromLerpMode == AnimationChannelContent.LerpMode.SPHERICAL_SQUAD
                || toLerpMode == AnimationChannelContent.LerpMode.SPHERICAL_SQUAD) {
            return this.doSphericalSquad(indexFrom, indexTo, alpha);
        }
        if (fromLerpMode == AnimationChannelContent.LerpMode.CATMULLROM
                || toLerpMode == AnimationChannelContent.LerpMode.CATMULLROM) {
            return this.doCatmullromLerp(indexFrom, indexTo, alpha);
        }
        return this.doOtherLerp(indexFrom, indexTo, alpha);
    }

    private float[] readRawIntoOut(int index, boolean needOffset) {
        float[] src = this.content.values[index];
        int len = src.length;
        boolean isQuat = (len == 4 || len == 8);
        int offset = needOffset ? (len == 8 ? 4 : (len == 6 ? 3 : 0)) : 0;
        if (isQuat) {
            this.out4[0] = src[offset];
            this.out4[1] = src[offset + 1];
            this.out4[2] = src[offset + 2];
            this.out4[3] = src[offset + 3];
            return this.out4;
        }
        this.out3[0] = src[offset];
        this.out3[1] = src[offset + 1];
        this.out3[2] = src[offset + 2];
        return this.out3;
    }

    private void readAsThreeAxis(int index, boolean needOffset, float[] dst) {
        float[] src = this.content.values[index];
        int len = src.length;
        int offset = needOffset ? (len == 8 ? 4 : (len == 6 ? 3 : 0)) : 0;
        if (len == 4 || len == 8) {
            this.tmpD[0] = src[offset];
            this.tmpD[1] = src[offset + 1];
            this.tmpD[2] = src[offset + 2];
            this.tmpD[3] = src[offset + 3];
            MathUtil.toEulerAngles(this.tmpD, dst);
        } else {
            dst[0] = src[offset];
            dst[1] = src[offset + 1];
            dst[2] = src[offset + 2];
        }
    }

    private void readAsQuaternion(int index, boolean needOffset, float[] dst) {
        float[] src = this.content.values[index];
        int len = src.length;
        int offset = needOffset ? (len == 8 ? 4 : (len == 6 ? 3 : 0)) : 0;
        if (len == 4 || len == 8) {
            dst[0] = src[offset];
            dst[1] = src[offset + 1];
            dst[2] = src[offset + 2];
            dst[3] = src[offset + 3];
        } else {
            MathUtil.toQuaternion(src[offset], src[offset + 1], src[offset + 2], dst);
        }
    }

    private float[] doOtherLerp(int indexFrom, int indexTo, float alpha) {
        if (indexFrom == indexTo) {
            return this.readRawIntoOut(indexTo, alpha > 0.0f);
        }
        this.readAsThreeAxis(indexFrom, true, this.tmpA);
        this.readAsThreeAxis(indexTo, false, this.tmpB);
        float inv = 1.0f - alpha;
        this.out3[0] = this.tmpA[0] * inv + this.tmpB[0] * alpha;
        this.out3[1] = this.tmpA[1] * inv + this.tmpB[1] * alpha;
        this.out3[2] = this.tmpA[2] * inv + this.tmpB[2] * alpha;
        return this.out3;
    }

    private float[] doCatmullromLerp(int indexFrom, int indexTo, float alpha) {
        int n = this.content.values.length;
        if (n == 1) {
            return this.readRawIntoOut(0, alpha > 0.0f);
        }
        int prev = indexFrom == 0 ? 0 : indexFrom - 1;
        int next = indexTo == n - 1 ? n - 1 : indexTo + 1;
        this.readAsThreeAxis(prev, true, this.tmpA);
        this.readAsThreeAxis(indexFrom, false, this.tmpB);
        this.readAsThreeAxis(indexTo, false, this.tmpC);
        this.readAsThreeAxis(next, false, this.tmpD);
        this.out3[0] = MathUtil.splineCurve(this.tmpA[0], this.tmpB[0], this.tmpC[0], this.tmpD[0], alpha);
        this.out3[1] = MathUtil.splineCurve(this.tmpA[1], this.tmpB[1], this.tmpC[1], this.tmpD[1], alpha);
        this.out3[2] = MathUtil.splineCurve(this.tmpA[2], this.tmpB[2], this.tmpC[2], this.tmpD[2], alpha);
        return this.out3;
    }

    private float[] doSphericalLinear(int indexFrom, int indexTo, float alpha) {
        if (this.content.values.length == 1) {
            this.readAsQuaternion(0, alpha > 0.0f, this.out4);
            return this.out4;
        }
        this.readAsQuaternion(indexFrom, true, this.tmpA);
        this.readAsQuaternion(indexTo, false, this.tmpB);
        MathUtil.slerp(this.tmpA, this.tmpB, alpha, this.out4);
        return this.out4;
    }

    private float[] doSphericalSquad(int indexFrom, int indexTo, float alpha) {
        int n = this.content.values.length;
        if (n == 1) {
            this.readAsQuaternion(0, alpha > 0.0f, this.out4);
            return this.out4;
        }
        int prev = indexFrom == 0 ? 0 : indexFrom - 1;
        int next = indexTo == n - 1 ? n - 1 : indexTo + 1;
        this.readAsQuaternion(prev, true, this.tmpA);
        this.readAsQuaternion(indexFrom, false, this.tmpB);
        this.readAsQuaternion(indexTo, false, this.tmpC);
        this.readAsQuaternion(next, false, this.tmpD);
        this.intermediateInto(this.tmpA, this.tmpB, this.tmpC, this.s1Buf);
        this.intermediateInto(this.tmpB, this.tmpC, this.tmpD, this.s2Buf);
        MathUtil.slerp(this.tmpB, this.tmpC, alpha, this.slerp1Buf);
        MathUtil.slerp(this.s1Buf, this.s2Buf, alpha, this.slerp2Buf);
        MathUtil.slerp(this.slerp1Buf, this.slerp2Buf, 2.0f * alpha * (1.0f - alpha), this.out4);
        return this.out4;
    }

    private void intermediateInto(float[] a, float[] b, float[] c, float[] dst) {
        this.qTmp0.set(a[0], a[1], a[2], a[3]);
        this.qTmp1.set(b[0], b[1], b[2], b[3]);
        this.qTmp2.set(c[0], c[1], c[2], c[3]);
        if (this.qTmp1.dot(this.qTmp0) < 0.0f) {
            this.qTmp0.mul(-1.0f);
        }
        if (this.qTmp1.dot(this.qTmp2) < 0.0f) {
            this.qTmp2.mul(-1.0f);
        }
        this.qTmp0.conjugate(this.qConj0).mul(this.qTmp1);
        this.qTmp1.conjugate(this.qConj1).mul(this.qTmp2);
        logInto(this.qConj0, this.qLog0);
        logInto(this.qConj1, this.qLog1);
        this.qLog1.mul(-1.0f);
        this.qLog0.add(this.qLog1).mul(0.25f);
        expInto(this.qLog0, this.qExp);
        this.qTmp1.mul(this.qExp);
        dst[0] = this.qTmp1.x;
        dst[1] = this.qTmp1.y;
        dst[2] = this.qTmp1.z;
        dst[3] = this.qTmp1.w;
    }

    private static void logInto(Quaternionf q, Quaternionf out) {
        double sin = Math.sqrt((double)q.x * q.x + (double)q.y * q.y + (double)q.z * q.z);
        double theta = Math.atan2(sin, q.w);
        out.set(q.x, q.y, q.z, 0.0f);
        if (sin > 5.0E-4) {
            float factor = (float)(theta / sin);
            out.x *= factor;
            out.y *= factor;
            out.z *= factor;
        }
    }

    private static void expInto(Quaternionf q, Quaternionf out) {
        double theta = Math.sqrt((double)q.x * q.x + (double)q.y * q.y + (double)q.z * q.z);
        double cos = Math.cos(theta);
        out.set(q.x, q.y, q.z, (float)cos);
        if (cos < 0.9995 && theta > 0.0) {
            float factor = (float)(Math.sin(theta) / theta);
            out.x *= factor;
            out.y *= factor;
            out.z *= factor;
        }
    }

    @Override
    public CustomInterpolator clone() {
        CustomInterpolator copy = new CustomInterpolator();
        copy.content = this.content;
        return copy;
    }
}
