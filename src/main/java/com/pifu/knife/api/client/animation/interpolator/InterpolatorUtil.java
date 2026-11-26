/*
 * Decompiled with CFR 0.152.
 */
package com.pifu.knife.api.client.animation.interpolator;

import com.pifu.knife.api.client.animation.interpolator.Interpolator;
import com.pifu.knife.api.client.animation.interpolator.Linear;
import com.pifu.knife.api.client.animation.interpolator.SLerp;
import com.pifu.knife.api.client.animation.interpolator.Spline;
import com.pifu.knife.api.client.animation.interpolator.Step;

public class InterpolatorUtil {
    public static Interpolator fromInterpolation(InterpolatorType interpolation) {
        switch (interpolation) {
            case SPLINE: {
                return new Spline();
            }
            case STEP: {
                return new Step();
            }
            case SLERP: {
                return new SLerp();
            }
        }
        return new Linear();
    }

    public static enum InterpolatorType {
        LINEAR,
        SLERP,
        SPLINE,
        STEP;

    }
}

