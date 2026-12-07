/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.mojang.blaze3d.vertex.PoseStack
 *  com.mojang.blaze3d.vertex.VertexConsumer
 *  javax.annotation.Nullable
 *  net.minecraft.client.Minecraft
 *  net.minecraft.client.renderer.MultiBufferSource$BufferSource
 *  net.minecraft.client.renderer.RenderType
 *  net.minecraft.world.item.ItemDisplayContext
 *  net.minecraft.world.phys.Vec2
 *  net.minecraft.world.phys.Vec3
 */
package com.pifu.knife.client.model.bedrock;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.blaze3d.vertex.VertexConsumer;
import com.pifu.knife.client.model.IFunctionalRenderer;
import com.pifu.knife.client.model.bedrock.BedrockCubeBox;
import com.pifu.knife.client.model.bedrock.BedrockCubePerFace;
import com.pifu.knife.client.model.bedrock.BedrockPart;
import com.pifu.knife.client.model.bedrock.ModelRendererWrapper;
import com.pifu.knife.client.resource.pojo.model.BedrockModelPOJO;
import com.pifu.knife.client.resource.pojo.model.BedrockVersion;
import com.pifu.knife.client.resource.pojo.model.BonesItem;
import com.pifu.knife.client.resource.pojo.model.CubesItem;
import com.pifu.knife.client.resource.pojo.model.Description;
import com.pifu.knife.client.resource.pojo.model.FaceUVsItem;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedList;
import java.util.List;
import java.util.Stack;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.phys.Vec2;
import net.minecraft.world.phys.Vec3;
import org.joml.Matrix3f;
import org.joml.Matrix4f;

public class BedrockModel {
    public static BedrockModel dummyModel = new BedrockModel();
    protected final HashMap<String, ModelRendererWrapper> modelMap = new HashMap();
    protected final HashMap<String, BonesItem> indexBones = new HashMap();
    protected final List<BedrockPart> shouldRender = new ArrayList<BedrockPart>();
    protected List<IFunctionalRenderer> delegateRenderers = new ArrayList<IFunctionalRenderer>();
    protected Vec3 offset = null;
    protected Vec2 size = null;

    public BedrockModel(BedrockModelPOJO pojo, BedrockVersion version) {
        if (version == BedrockVersion.LEGACY) {
            this.loadLegacyModel(pojo);
        }
        if (version == BedrockVersion.NEW) {
            this.loadNewModel(pojo);
        }
        for (ModelRendererWrapper rendererWrapper : this.modelMap.values()) {
            if (rendererWrapper.getModelRenderer().name == null || !rendererWrapper.getModelRenderer().name.endsWith("_illuminated")) continue;
            rendererWrapper.getModelRenderer().illuminated = true;
        }
        // 释放原始 Gson POJO 立方体树，仅保留顶层根骨的 BonesItem（仅用于 ModelTranslateListener / ConstraintObject 读 pivot）
        this.releaseBonePojos();
    }

    private void releaseBonePojos() {
        java.util.Set<String> rootNames = new java.util.HashSet<>();
        for (BedrockPart root : this.shouldRender) {
            if (root.name != null) {
                rootNames.add(root.name);
            }
        }
        var it = this.indexBones.entrySet().iterator();
        while (it.hasNext()) {
            var entry = it.next();
            BonesItem bone = entry.getValue();
            if (bone != null) {
                bone.clearCubes();
            }
            if (!rootNames.contains(entry.getKey())) {
                it.remove();
            }
        }
    }

    protected BedrockModel() {
    }

    public void delegateRender(IFunctionalRenderer renderer) {
        this.delegateRenderers.add(renderer);
    }

    private void setRotationAngle(BedrockPart modelRenderer, float x, float y, float z) {
        modelRenderer.xRot = x;
        modelRenderer.yRot = y;
        modelRenderer.zRot = z;
        modelRenderer.setInitRotationAngle(x, y, z);
    }

    protected void loadNewModel(BedrockModelPOJO pojo) {
        assert (pojo.getGeometryModelNew() != null);
        pojo.getGeometryModelNew().deco();
        if (pojo.getGeometryModelNew().getBones() == null) {
            return;
        }
        Description description = pojo.getGeometryModelNew().getDescription();
        int texWidth = description.getTextureWidth();
        int texHeight = description.getTextureHeight();
        List<Float> offset = description.getVisibleBoundsOffset();
        float offsetX = offset.get(0).floatValue();
        float offsetY = offset.get(1).floatValue();
        float offsetZ = offset.get(2).floatValue();
        this.offset = new Vec3((double)offsetX, (double)offsetY, (double)offsetZ);
        float width = description.getVisibleBoundsWidth() / 2.0f;
        float height = description.getVisibleBoundsHeight() / 2.0f;
        this.size = new Vec2(width, height);
        for (BonesItem bones : pojo.getGeometryModelNew().getBones()) {
            this.indexBones.putIfAbsent(bones.getName(), bones);
            this.modelMap.putIfAbsent(bones.getName(), new ModelRendererWrapper(new BedrockPart(bones.getName())));
        }
        for (BonesItem bones : pojo.getGeometryModelNew().getBones()) {
            String name = bones.getName();
            List<Float> rotation = bones.getRotation();
            String parent = bones.getParent();
            BedrockPart model = this.modelMap.get(name).getModelRenderer();
            model.mirror = bones.isMirror();
            model.setPos(this.convertPivot(bones, 0), this.convertPivot(bones, 1), this.convertPivot(bones, 2));
            if (rotation != null) {
                this.setRotationAngle(model, this.convertRotation(rotation.get(0).floatValue()), this.convertRotation(rotation.get(1).floatValue()), this.convertRotation(rotation.get(2).floatValue()));
            }
            if (parent != null) {
                BedrockPart parentPart = this.modelMap.get(parent).getModelRenderer();
                parentPart.addChild(model);
                model.parent = parentPart;
            } else {
                this.shouldRender.add(model);
                model.parent = null;
            }
            if (bones.getCubes() == null) continue;
            Matrix4f localPose = new Matrix4f();
            Matrix3f localNormal = new Matrix3f();
            for (CubesItem cube : bones.getCubes()) {
                List<Float> uv = cube.getUv();
                FaceUVsItem faceUv = cube.getFaceUv();
                List<Float> size = cube.getSize();
                List<Float> cubeRotation = cube.getRotation();
                boolean mirror = cube.isMirror();
                float inflate = cube.getInflate();
                if (cubeRotation == null) {
                    if (faceUv == null) {
                        model.cubes.add(new BedrockCubeBox(uv.get(0).floatValue(), uv.get(1).floatValue(), this.convertOrigin(bones, cube, 0), this.convertOrigin(bones, cube, 1), this.convertOrigin(bones, cube, 2), size.get(0).floatValue(), size.get(1).floatValue(), size.get(2).floatValue(), inflate, mirror, texWidth, texHeight));
                        continue;
                    }
                    BedrockCubePerFace perFace = new BedrockCubePerFace(this.convertOrigin(bones, cube, 0), this.convertOrigin(bones, cube, 1), this.convertOrigin(bones, cube, 2), size.get(0).floatValue(), size.get(1).floatValue(), size.get(2).floatValue(), inflate, texWidth, texHeight, faceUv);
                    if (!perFace.isEmpty()) {
                        model.cubes.add(perFace);
                    }
                    continue;
                }
                // 静态旋转方块预烘焙进父骨：永不参与动画，直接把顶点与法线变换到父骨局部坐标并合入 model.cubes，
                // 消除数百个静态子 BedrockPart 的压栈/出栈与四元数乘法开销。
                float px = this.convertPivot(bones, cube, 0) * 0.0625f;
                float py = this.convertPivot(bones, cube, 1) * 0.0625f;
                float pz = this.convertPivot(bones, cube, 2) * 0.0625f;
                float rx = this.convertRotation(cubeRotation.get(0).floatValue());
                float ry = this.convertRotation(cubeRotation.get(1).floatValue());
                float rz = this.convertRotation(cubeRotation.get(2).floatValue());
                localPose.translation(px, py, pz).rotateZ(rz).rotateY(ry).rotateX(rx);
                localNormal.identity().rotateZ(rz).rotateY(ry).rotateX(rx);
                if (faceUv == null) {
                    BedrockCubeBox box = new BedrockCubeBox(uv.get(0).floatValue(), uv.get(1).floatValue(), this.convertOrigin(cube, 0), this.convertOrigin(cube, 1), this.convertOrigin(cube, 2), size.get(0).floatValue(), size.get(1).floatValue(), size.get(2).floatValue(), inflate, mirror, texWidth, texHeight);
                    box.transformLocal(localPose, localNormal);
                    model.cubes.add(box);
                } else {
                    BedrockCubePerFace perFace = new BedrockCubePerFace(this.convertOrigin(cube, 0), this.convertOrigin(cube, 1), this.convertOrigin(cube, 2), size.get(0).floatValue(), size.get(1).floatValue(), size.get(2).floatValue(), inflate, texWidth, texHeight, faceUv);
                    if (!perFace.isEmpty()) {
                        perFace.transformLocal(localPose, localNormal);
                        model.cubes.add(perFace);
                    }
                }
            }
        }
    }

    protected void loadLegacyModel(BedrockModelPOJO pojo) {
        assert (pojo.getGeometryModelLegacy() != null);
        pojo.getGeometryModelLegacy().deco();
        if (pojo.getGeometryModelLegacy().getBones() == null) {
            return;
        }
        int texWidth = pojo.getGeometryModelLegacy().getTextureWidth();
        int texHeight = pojo.getGeometryModelLegacy().getTextureHeight();
        List<Float> offset = pojo.getGeometryModelLegacy().getVisibleBoundsOffset();
        float offsetX = offset.get(0).floatValue();
        float offsetY = offset.get(1).floatValue();
        float offsetZ = offset.get(2).floatValue();
        this.offset = new Vec3((double)offsetX, (double)offsetY, (double)offsetZ);
        float width = pojo.getGeometryModelLegacy().getVisibleBoundsWidth() / 2.0f;
        float height = pojo.getGeometryModelLegacy().getVisibleBoundsHeight() / 2.0f;
        this.size = new Vec2(width, height);
        for (BonesItem bones : pojo.getGeometryModelLegacy().getBones()) {
            this.indexBones.putIfAbsent(bones.getName(), bones);
            this.modelMap.putIfAbsent(bones.getName(), new ModelRendererWrapper(new BedrockPart(bones.getName())));
        }
        for (BonesItem bones : pojo.getGeometryModelLegacy().getBones()) {
            String name = bones.getName();
            List<Float> rotation = bones.getRotation();
            String parent = bones.getParent();
            BedrockPart model = this.modelMap.get(name).getModelRenderer();
            model.mirror = bones.isMirror();
            model.setPos(this.convertPivot(bones, 0), this.convertPivot(bones, 1), this.convertPivot(bones, 2));
            if (rotation != null) {
                this.setRotationAngle(model, this.convertRotation(rotation.get(0).floatValue()), this.convertRotation(rotation.get(1).floatValue()), this.convertRotation(rotation.get(2).floatValue()));
            }
            if (parent != null) {
                this.modelMap.get(parent).getModelRenderer().addChild(model);
            } else {
                this.shouldRender.add(model);
            }
            if (bones.getCubes() == null) continue;
            for (CubesItem cube : bones.getCubes()) {
                List<Float> uv = cube.getUv();
                List<Float> size = cube.getSize();
                boolean mirror = cube.isMirror();
                float inflate = cube.getInflate();
                model.cubes.add(new BedrockCubeBox(uv.get(0).floatValue(), uv.get(1).floatValue(), this.convertOrigin(bones, cube, 0), this.convertOrigin(bones, cube, 1), this.convertOrigin(bones, cube, 2), size.get(0).floatValue(), size.get(1).floatValue(), size.get(2).floatValue(), inflate, mirror, texWidth, texHeight));
            }
        }
    }

    protected float convertPivot(BonesItem bones, int index) {
        if (bones.getParent() != null) {
            if (index == 1) {
                return this.indexBones.get(bones.getParent()).getPivot().get(index).floatValue() - bones.getPivot().get(index).floatValue();
            }
            return bones.getPivot().get(index).floatValue() - this.indexBones.get(bones.getParent()).getPivot().get(index).floatValue();
        }
        if (index == 1) {
            return 24.0f - bones.getPivot().get(index).floatValue();
        }
        return bones.getPivot().get(index).floatValue();
    }

    protected float convertPivot(BonesItem parent, CubesItem cube, int index) {
        assert (cube.getPivot() != null);
        if (index == 1) {
            return parent.getPivot().get(index).floatValue() - cube.getPivot().get(index).floatValue();
        }
        return cube.getPivot().get(index).floatValue() - parent.getPivot().get(index).floatValue();
    }

    protected float convertOrigin(BonesItem bone, CubesItem cube, int index) {
        if (index == 1) {
            return bone.getPivot().get(index).floatValue() - cube.getOrigin().get(index).floatValue() - cube.getSize().get(index).floatValue();
        }
        return cube.getOrigin().get(index).floatValue() - bone.getPivot().get(index).floatValue();
    }

    protected float convertOrigin(CubesItem cube, int index) {
        assert (cube.getPivot() != null);
        if (index == 1) {
            return cube.getPivot().get(index).floatValue() - cube.getOrigin().get(index).floatValue() - cube.getSize().get(index).floatValue();
        }
        return cube.getOrigin().get(index).floatValue() - cube.getPivot().get(index).floatValue();
    }

    protected float convertRotation(float degree) {
        return (float)((double)degree * Math.PI / 180.0);
    }

    public BedrockPart getNode(String nodeName) {
        ModelRendererWrapper rendererWrapper = this.modelMap.get(nodeName);
        if (rendererWrapper != null) {
            return rendererWrapper.getModelRenderer();
        }
        return null;
    }

    public BonesItem getBone(String name) {
        return this.indexBones.get(name);
    }

    protected MultiBufferSource activeBufferSource;

    public MultiBufferSource activeBufferSource() {
        return this.activeBufferSource;
    }

    public void render(PoseStack matrixStack, ItemDisplayContext transformType, RenderType renderType, int light, int overlay) {
        this.render(matrixStack, null, transformType, renderType, light, overlay, 1.0f, 1.0f, 1.0f, 1.0f);
    }

    public void render(PoseStack matrixStack, MultiBufferSource bufferSource, ItemDisplayContext transformType, RenderType renderType, int light, int overlay) {
        this.render(matrixStack, bufferSource, transformType, renderType, light, overlay, 1.0f, 1.0f, 1.0f, 1.0f);
    }

    public void render(PoseStack matrixStack, ItemDisplayContext transformType, RenderType renderType, int light, int overlay, float red, float green, float blue, float alpha) {
        this.render(matrixStack, null, transformType, renderType, light, overlay, red, green, blue, alpha);
    }

    public void render(PoseStack matrixStack, MultiBufferSource bufferSource, ItemDisplayContext transformType, RenderType renderType, int light, int overlay, float red, float green, float blue, float alpha) {
        MultiBufferSource effectiveSource = bufferSource != null
                ? bufferSource
                : Minecraft.getInstance().renderBuffers().bufferSource();
        VertexConsumer builder = effectiveSource.getBuffer(renderType);
        matrixStack.pushPose();
        try {
            for (int i = 0, n = this.shouldRender.size(); i < n; i++) {
                this.shouldRender.get(i).render(matrixStack, transformType, builder, light, overlay, red, green, blue, alpha);
            }
        } catch (Throwable error) {
            this.delegateRenderers.clear();
            throw error;
        } finally {
            matrixStack.popPose();
        }
        if (!this.delegateRenderers.isEmpty()) {
            if (effectiveSource instanceof MultiBufferSource.BufferSource batchSource) {
                batchSource.endBatch(renderType);
            }
            MultiBufferSource previousSource = this.activeBufferSource;
            this.activeBufferSource = effectiveSource;
            try {
                for (int i = 0, n = this.delegateRenderers.size(); i < n; i++) {
                    this.delegateRenderers.get(i).render(matrixStack, builder, transformType, light, overlay);
                }
            } finally {
                this.activeBufferSource = previousSource;
                this.delegateRenderers.clear();
            }
        }
    }

    protected List<BedrockPart> getPath(ModelRendererWrapper rendererWrapper) {
        if (rendererWrapper == null) {
            return null;
        }
        BedrockPart part = rendererWrapper.getModelRenderer();
        ArrayList<BedrockPart> path = new ArrayList<BedrockPart>();
        Stack<BedrockPart> stack = new Stack<BedrockPart>();
        do {
            stack.push(part);
        } while ((part = part.getParent()) != null);
        while (!stack.isEmpty()) {
            part = (BedrockPart)stack.pop();
            path.add(part);
        }
        return path;
    }

    public Vec3 getOffset() {
        return this.offset;
    }

    public Vec2 getSize() {
        return this.size;
    }

    public List<BedrockPart> getShouldRender() {
        return this.shouldRender;
    }

    public HashMap<String, BonesItem> getIndexBones() {
        return this.indexBones;
    }
}

