package com.pifu.mixin.client;

import com.pifu.client.model.PifuMeshModels;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.client.resources.model.ModelManager;
import net.minecraft.client.resources.model.ModelResourceLocation;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfoReturnable;

/**
 * 查表时补上自建几何（2026-11-28）。
 *
 * <p>戴在头上的帽子在世界里由原版 {@code CustomHeadLayer} 用 {@code #inventory} 变体绘制，
 * 那份模型是 vanilla 单独烘焙的实例，{@code modifyModelAfterBake} 里包不到它 —— 于是几何那半
 * 永远不画（天使黄鸭只剩小头 + 金环、冰冰冰只剩隐形锚点＝全空）。这里在
 * {@link ModelManager#getModel(ModelResourceLocation)} 返回处兜住：只要 id 在几何表里，
 * 就换成 {@code PifuMeshModel}（基座 + 几何），无论调用方要的是哪个变体。</p>
 *
 * <p>只影响几何表里那 24 个 id，其它模型原样返回；{@link PifuMeshModels#wrapLookup} 自己做缓存，
 * 每个 (id, vanilla 模型实例) 只包一次，每帧零分配。</p>
 */
@Mixin(ModelManager.class)
public abstract class ModelManagerMeshMixin {

    @Inject(
            method = "getModel(Lnet/minecraft/client/resources/model/ModelResourceLocation;)"
                    + "Lnet/minecraft/client/resources/model/BakedModel;",
            at = @At("RETURN"),
            cancellable = true)
    private void pifu$wrapGeometry(ModelResourceLocation location, CallbackInfoReturnable<BakedModel> cir) {
        BakedModel wrapped = PifuMeshModels.wrapLookup(location.id(), cir.getReturnValue());
        if (wrapped != null) {
            cir.setReturnValue(wrapped);
        }
    }
}
