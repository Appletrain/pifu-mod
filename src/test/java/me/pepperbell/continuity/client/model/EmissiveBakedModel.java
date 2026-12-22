package me.pepperbell.continuity.client.model;

import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.minecraft.client.resources.model.BakedModel;

/**
 * 仅用于单元测试的 Continuity 外层自发光包装桩件，验证反射重包与防重复包装逻辑。
 */
public final class EmissiveBakedModel extends ForwardingBakedModel {

    public EmissiveBakedModel(BakedModel wrapped) {
        this.wrapped = wrapped;
    }
}
