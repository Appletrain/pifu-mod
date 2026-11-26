/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  org.joml.Quaternionf
 */
package com.pifu.knife.client.model.listener.camera;

import com.pifu.knife.api.client.animation.AnimationListener;
import com.pifu.knife.api.client.animation.AnimationListenerSupplier;
import com.pifu.knife.api.client.animation.ObjectAnimationChannel;
import com.pifu.knife.client.model.bedrock.ModelRendererWrapper;
import com.pifu.knife.client.model.listener.camera.CameraRotateListener;
import org.joml.Quaternionf;

public class CameraAnimationObject
implements AnimationListenerSupplier {
    public Quaternionf rotationQuaternion = new Quaternionf(0.0f, 0.0f, 0.0f, 1.0f);
    public ModelRendererWrapper cameraRenderer;

    @Override
    public AnimationListener supplyListeners(String nodeName, ObjectAnimationChannel.ChannelType type) {
        if (!nodeName.equals("camera")) {
            return null;
        }
        if (type.equals((Object)ObjectAnimationChannel.ChannelType.ROTATION)) {
            return new CameraRotateListener(this);
        }
        return null;
    }
}

