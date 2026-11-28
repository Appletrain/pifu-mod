package com.pifu.client;

import com.pifu.client.model.PifuMeshModels;
import com.pifu.compat.SkinModelDiagnostic;
import net.fabricmc.api.ClientModInitializer;

/**
 * pifu client entrypoint.
 *
 * <ul>
 *   <li>PifuMeshModels - custom geometry (author values verbatim).</li>
 *   <li>SkinModelDiagnostic - diagnostics only.</li>
 * </ul>
 *
 * <p>tacz 类刀皮（MCS2 刀包）已改用 TaCZ 自身渲染链路：代码在 {@code com.pifu.knife.*}，
 * 由 {@code client.McsKnifeItemRendererMixin} / {@code client.McsKnifeInHandMixin} 按物品 id 接管，
 * 不需要在这里注册。作者渲染器链路（{@code com.pifu.client.tacz.*}）不再启用。</p>
 */
public final class ClientSetup implements ClientModInitializer {

    @Override
    public void onInitializeClient() {
        PifuMeshModels.register();
        com.pifu.knife.client.McsKnifeAssets.registerReloadListener();
        com.pifu.compat.FirstPersonModelBridge.register();
        com.pifu.client.tacz.GunReticleHud.register();
        com.pifu.client.TweakCommand.register();
        com.pifu.client.PlacementClient.register();
        // 自定义摆放的客户端接收端（v2 二进制增量同步）
        com.pifu.client.PlacementNetClient.register();
        // 断线释放客户端玩家级缓存，杜绝长跑内存泄漏
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            com.pifu.client.compat.HostHatClientStack.clearCache();
            com.pifu.compat.OfficialHatBridge.clearCaches();
        });
        SkinModelDiagnostic.register();
        // 一次性诊断（2026-11-26，天使黄鸭/几何帽"基座那半看不见"）：启动后第 300 tick 打印每个
        // 被接管模型的「基座四边形数 / 几何四边形数」，以及 ModelManager 实际发给渲染器的模型类名。
        net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents.END_CLIENT_TICK.register(client -> {
            if (client.level == null || DIAG_TICKS < 0) {
                return;
            }
            if (++DIAG_TICKS < 300) {
                return;
            }
            DIAG_TICKS = -1;
            com.pifu.client.model.PifuMeshModels.wrapped().forEach((id, model) -> {
                net.minecraft.client.resources.model.BakedModel served = client.getModelManager()
                        .getModel(new net.minecraft.client.resources.model.ModelResourceLocation(id, "inventory"));
                com.pifu.Hats.LOGGER.info(
                        "[pifu] 接管诊断 {}：基座 {} 面 / 几何 {} 面；ModelManager#{} 给的是 {}",
                        id, model.baseQuadCount(), model.quadCount(),
                        served == model ? "同一个实例" : "另一个实例",
                        served.getClass().getSimpleName());
            });
        });
    }

    private static int DIAG_TICKS = 0;
}
