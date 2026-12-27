package com.pifu;

import com.pifu.common.hat.HatRarityLoader;
import com.pifu.common.registry.HatItemRegistry;
import com.pifu.compat.CratePoolAutoConfig;
import com.mojang.logging.LogUtils;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.server.MinecraftServer;
import org.slf4j.Logger;

/**
 * pifu 模组主入口（通用侧，客户端与服务端都会执行）。
 *
 * <p>本模组 = Astryxion's Hats 的 Fabric 1.21.1 移植 + 哈比列车抽奖补齐
 * 皮肤 API v3 适配。帽子物品仍然是 {@code hats:<id>}，皮肤注册在
 * {@link com.pifu.compat.PifuSkinRegistrar}（{@code habitrain_lottery_skins} 入口点）。</p>
 *
 * <p>与旧版（1.1.18 / 皮肤 API v2）相比，这里删除了「抽奖帽子池自动写入」
 * （旧的 {@code LotteryAutoConfig}）与「抽奖界面图标桥接」——宿主 1.1.43 已把
 * {@code LotteryConfigService} / {@code PoolConfigModels} / {@code SkinsQualityConfig} /
 * {@code LotteryManagerBridge} / {@code PoolCoverLookup} 全部移除，并把
 * {@code pools.json}、{@code skins_quality.json} 列为过期文件在开服时删除。</p>
 */
public class Hats implements ModInitializer {
   public static final String MODID = "pifu";
   public static final Logger LOGGER = LogUtils.getLogger();

   public void onInitialize() {
      Config.load();
      HatItemRegistry.register();
      com.pifu.common.registry.PifuSounds.register();
      // 樱花手雷特效实体类型（2026-12-13）：服务端/客户端都要注册，纯视觉实体。
      com.pifu.common.entity.PifuEntityTypes.register();
      HatRarityLoader.load();
      // 开服时把本模组的帽子/皮肤自动写进哈比列车的开箱奖池（只增不改，见 CratePoolAutoConfig）
      CratePoolAutoConfig.register();
      // 背饰存档迁移：老玩家存在 hat/<id> 名下的解锁与装备状态，搬到官方 back/<id>（只增不改、幂等）。
      // 主 mod <1.1.51 时这 11 顶仍以 hat 注册，迁移自动不生效。
      net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents.END_SERVER_TICK
              .register(com.pifu.compat.BackSkinMigration::tick);
      net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents.DISCONNECT
              .register((handler, server) -> com.pifu.compat.BackSkinMigration.forget(handler.getPlayer().getUUID()));
      ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
         com.pifu.compat.BackSkinMigration.clear();
         CratePoolAutoConfig.resetForServerStop();
         com.pifu.placement.PlacementServer.resetForServerStop();
         com.pifu.laowu.LaowuScarfEvents.resetForServerStop();
      });
      ServerLifecycleEvents.SERVER_STARTING.register(this::onServerStarting);
      // 自定义摆放的网络类型与服务端接收器（独立服务端及单人/局域网集成服务端均启用）
      com.pifu.placement.net.PlacementNet.registerPayloads();
      com.pifu.knife.net.RevolverShotNet.registerPayload();
      com.pifu.knife.RevolverShotEvents.register();
      com.pifu.laowu.LaowuScarfHissNet.registerPayload();
      com.pifu.laowu.LaowuScarfEvents.register();
      // 服务端配置（config/pifu-server.json，2026-11-20）：先加载一次，文件不存在就写默认值，
      // 这样服主开服后能直接看到要改哪个键。
      com.pifu.compat.ServerConfig.load();
      com.pifu.placement.PlacementServer.register();
      LOGGER.info("pifu 自定义摆放：服务端同步已启用（数据存 world/data/pifu_placements.dat）。");
      LOGGER.info("pifu 服务端配置：placementUncapped={}（config/pifu-server.json）",
              com.pifu.compat.ServerConfig.placementUncapped());
      // 2026-10-07 架构收敛：自家那套"第二套机制"已整批删除 ——
      //   自家网络通道、自家渲染状态（HatPart*）、衣柜镜像（HabiEquipBridge）、自家存档与解锁、
      //   登录回灌/重生复制、自建帽子界面、SRE 桥（SreHatRules/HatHidingSwitch/…）。
      // 装备与解锁现在完全走主 mod：HabiSkinPlayerApi.equip/unlock → bridge/InventorySkinApplier
      // 写背包槽位，SkinStateCoordinator 每服务端 tick 重新断言；世界渲染由上游那条线负责
      // （皮肤包 HatPlayerLayer / 原版 CustomHeadLayer），本模组只画"背饰（hats:anchor=body）"。
      LOGGER.info("pifu common setup complete (Hats port, skin API v3, main-mod-driven).");
   }

   private void onServerStarting(MinecraftServer server) {
      LOGGER.info("pifu server starting (Hats port).");
   }
}
