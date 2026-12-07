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
        // 断线释放客户端玩家级缓存，杜绝长跑内存泄漏与切服状态串号
        net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            com.pifu.client.compat.HostHatClientStack.clearCache();
            com.pifu.compat.OfficialHatBridge.clearCaches();
            com.pifu.compat.OfficialHatsConfig.clearCache();
            com.pifu.compat.HostIdentityBridge.clearCache();
            com.pifu.client.PlacementVisibility.clearCache();
            com.pifu.knife.client.McsKnifeRenderer.clearTracks();
        });
        SkinModelDiagnostic.register();
    }
}
