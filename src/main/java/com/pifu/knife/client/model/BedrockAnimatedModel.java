/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  javax.annotation.Nonnull
 *  javax.annotation.Nullable
 *  org.joml.Quaternionf
 */
package com.pifu.knife.client.model;

import com.pifu.knife.api.client.animation.AnimationListener;
import com.pifu.knife.api.client.animation.AnimationListenerSupplier;
import com.pifu.knife.api.client.animation.ObjectAnimationChannel;
import com.pifu.knife.client.model.FunctionalBedrockPart;
import com.pifu.knife.client.model.IFunctionalRenderer;
import com.pifu.knife.client.model.bedrock.BedrockModel;
import com.pifu.knife.client.model.bedrock.BedrockPart;
import com.pifu.knife.client.model.bedrock.ModelRendererWrapper;
import com.pifu.knife.client.model.listener.camera.CameraAnimationObject;
import com.pifu.knife.client.model.listener.constraint.ConstraintObject;
import com.pifu.knife.client.model.listener.model.ModelRotateListener;
import com.pifu.knife.client.model.listener.model.ModelScaleListener;
import com.pifu.knife.client.model.listener.model.ModelTranslateListener;
import com.pifu.knife.client.resource.pojo.model.BedrockModelPOJO;
import com.pifu.knife.client.resource.pojo.model.BedrockVersion;
import com.pifu.knife.client.resource.pojo.model.BonesItem;
import java.util.List;
import java.util.function.Function;
import org.joml.Quaternionf;

public class BedrockAnimatedModel
extends BedrockModel
implements AnimationListenerSupplier {
    public static final String CAMERA_NODE_NAME = "camera";
    public static final String CONSTRAINT_NODE = "constraint";
    private final CameraAnimationObject cameraAnimationObject = new CameraAnimationObject();
    protected List<BedrockPart> constraintPath;
    private ConstraintObject constraintObject;

    public BedrockAnimatedModel(BedrockModelPOJO pojo, BedrockVersion version) {
        super(pojo, version);
        ModelRendererWrapper cameraRendererWrapper = (ModelRendererWrapper)this.modelMap.get(CAMERA_NODE_NAME);
        if (cameraRendererWrapper != null) {
            this.cameraAnimationObject.cameraRenderer = cameraRendererWrapper;
        }
        this.constraintPath = this.getPath((ModelRendererWrapper)this.modelMap.get(CONSTRAINT_NODE));
        if (this.constraintPath != null) {
            this.constraintObject = new ConstraintObject();
            BedrockPart constraintNode = this.constraintPath.get(this.constraintPath.size() - 1);
            if (this.shouldRender.contains(constraintNode)) {
                this.constraintObject.bonesItem = (BonesItem)this.indexBones.get(CONSTRAINT_NODE);
            } else {
                this.constraintObject.node = constraintNode;
            }
        }
    }

    public List<BedrockPart> getConstraintPath() {
        return this.constraintPath;
    }

    public void cleanAnimationTransform() {
        for (ModelRendererWrapper rendererWrapper : this.modelMap.values()) {
            rendererWrapper.setOffsetX(0.0f);
            rendererWrapper.setOffsetY(0.0f);
            rendererWrapper.setOffsetZ(0.0f);
            rendererWrapper.getAdditionalQuaternion().set(0.0f, 0.0f, 0.0f, 1.0f);
            rendererWrapper.setScaleX(1.0f);
            rendererWrapper.setScaleY(1.0f);
            rendererWrapper.setScaleZ(1.0f);
        }
        if (this.constraintObject != null) {
            this.constraintObject.rotationConstraint.set(0.0f, 0.0f, 0.0f);
            this.constraintObject.translationConstraint.set(0.0f, 0.0f, 0.0f);
        }
    }

    public void cleanCameraAnimationTransform() {
        this.cameraAnimationObject.rotationQuaternion = new Quaternionf(0.0f, 0.0f, 0.0f, 1.0f);
    }

    public void setFunctionalRenderer(String node, Function<BedrockPart, IFunctionalRenderer> function) {
        ModelRendererWrapper wrapper = (ModelRendererWrapper)this.modelMap.get(node);
        if (wrapper == null) {
            FunctionalBedrockPart functionalPart = new FunctionalBedrockPart(function, node);
            this.modelMap.put(node, new ModelRendererWrapper(functionalPart));
        } else {
            BedrockPart bedrockPart = wrapper.getModelRenderer();
            if (bedrockPart instanceof FunctionalBedrockPart) {
                FunctionalBedrockPart functionalPart = (FunctionalBedrockPart)bedrockPart;
                functionalPart.functionalRenderer = function;
            }
        }
    }

    public CameraAnimationObject getCameraAnimationObject() {
        return this.cameraAnimationObject;
    }

    public ConstraintObject getConstraintObject() {
        return this.constraintObject;
    }

    @Override
    protected void loadNewModel(BedrockModelPOJO pojo) {
        assert (pojo.getGeometryModelNew() != null);
        pojo.getGeometryModelNew().deco();
        if (pojo.getGeometryModelNew().getBones() == null) {
            return;
        }
        for (BonesItem bones : pojo.getGeometryModelNew().getBones()) {
            FunctionalBedrockPart bedrockPart = new FunctionalBedrockPart(null, bones.getName());
            this.modelMap.putIfAbsent(bones.getName(), new ModelRendererWrapper(bedrockPart));
        }
        super.loadNewModel(pojo);
    }

    @Override
    protected void loadLegacyModel(BedrockModelPOJO pojo) {
        assert (pojo.getGeometryModelLegacy() != null);
        pojo.getGeometryModelLegacy().deco();
        if (pojo.getGeometryModelLegacy().getBones() == null) {
            return;
        }
        for (BonesItem bones : pojo.getGeometryModelLegacy().getBones()) {
            FunctionalBedrockPart bedrockPart = new FunctionalBedrockPart(null, bones.getName());
            this.modelMap.putIfAbsent(bones.getName(), new ModelRendererWrapper(bedrockPart));
        }
        super.loadLegacyModel(pojo);
    }

    @Override
    public AnimationListener supplyListeners(String nodeName, ObjectAnimationChannel.ChannelType type) {
        AnimationListener constraintListener;
        ModelRendererWrapper model = (ModelRendererWrapper)this.modelMap.get(nodeName);
        if (model == null) {
            return null;
        }
        AnimationListener cameraListener = this.cameraAnimationObject.supplyListeners(nodeName, type);
        if (cameraListener != null) {
            return cameraListener;
        }
        if (this.constraintObject != null && (constraintListener = this.constraintObject.supplyListeners(nodeName, type)) != null) {
            return constraintListener;
        }
        if (type.equals((Object)ObjectAnimationChannel.ChannelType.TRANSLATION)) {
            return new ModelTranslateListener(this, model, nodeName);
        }
        if (type.equals((Object)ObjectAnimationChannel.ChannelType.ROTATION)) {
            return new ModelRotateListener(model);
        }
        if (type.equals((Object)ObjectAnimationChannel.ChannelType.SCALE)) {
            return new ModelScaleListener(model);
        }
        return null;
    }
}

