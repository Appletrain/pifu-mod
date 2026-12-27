package com.pifu.client.render;

import com.mojang.blaze3d.vertex.PoseStack;
import com.mojang.math.Axis;
import com.pifu.Config;
import com.pifu.client.render.helper.HatAnchorHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.model.EntityModel;
import net.minecraft.client.model.HumanoidModel;
import net.minecraft.client.model.geom.ModelPart;
import net.minecraft.client.renderer.MultiBufferSource;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.entity.layers.RenderLayer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

/**
 * 背饰渲染层 —— 架构收敛（2026-10-07，服主批准）之后本模组**唯一**的渲染代码。
 *
 * <h2>为什么只有它</h2>
 * 收敛前同一顶帽子最多被三条线各画一次（主 mod 的物品管线 / 上游皮肤包与 SRE 的帽子层 /
 * 本模组自建的虚拟帽子层），只能靠一堆"谁画谁不画"的判定维持，越修越乱。收敛后：
 * <ul>
 *   <li><b>装备</b>：主 mod 的 {@code bridge/InventorySkinApplier} 把底物物品写进玩家背包槽位
 *       （帽子 = 头盔槽），{@code SkinStateCoordinator} 每个服务端 tick 用指纹重新断言；</li>
 *   <li><b>头饰 / 武器的世界渲染</b>：上游那条线（皮肤包 {@code HatPlayerLayer} 与原版
 *       {@code CustomHeadLayer}，主 mod 只负责换模型）。本模组<b>完全不参与</b>；</li>
 *   <li><b>背饰（{@code "hats:anchor": "body"}，8 顶）</b>：主 mod 的
 *       {@code SkinAnimation.Slot} 只有 {@code GUI/HELD/THROWN/FIXED/HEAD}，没有躯干概念，
 *       所以由本层画在 {@code humanoid.body} 上。服主已请主 mod 作者在上游支持躯干锚点，
 *       等那套 API 到位后整个类可以删掉。</li>
 * </ul>
 *
 * <h2>物品来源</h2>
 * 与上游那条渲染线<b>同源</b>（这是真机验证过的关键）：
 * {@code HostHatClientStack}（宿主客户端状态 {@code HatAppearanceResolver.virtualEntry +
 * HatClientState.renderStack}）→ 退回头部槽位 → 预览时读主 mod 屏幕状态
 * （{@code MainModPreview.previewedStack}）。
 * 早期版本读"我们自己的渲染状态"，那套状态已随收敛删除。
 */
public class HatRenderLayer<T extends LivingEntity, M extends EntityModel<T>> extends RenderLayer<T, M> {

   public HatRenderLayer(LivingEntityRenderer<T, M> parent) {
      super(parent);
   }

   public void render(
      PoseStack poseStack,
      MultiBufferSource buffer,
      int light,
      T entity,
      float limbSwing,
      float limbSwingAmount,
      float partialTicks,
      float ageInTicks,
      float netHeadYaw,
      float headPitch
   ) {
      // 帽子系统只服务玩家（Config.playerOnlyHats=false 可恢复旧行为）。
      if (Config.playerOnlyHats && !(entity instanceof Player)) {
         return;
      }

      boolean inWardrobePreview = com.pifu.client.compat.MainModPreview.isPreviewing(entity);

      // 隐身 / 旁观时不画任何皮肤挂件（衣柜预览除外）。
      // 与主 mod 的 BackSkinLayer（`if (player.isInvisible() || player.isSpectator()) return;`）行为一致；
      // 否则"隐身但对队友可见"的玩家身上仍会挂着帽子/背饰（MC 在这种情况下会照常调用各 FeatureRenderer）。
      if (!inWardrobePreview && (entity.isInvisible() || entity.isSpectator())) {
         return;
      }

      // 2026-12-01 与宿主 BackSkinLayer 对齐：对「当前观察者」隐身的人也不画。
      // 宿主新代码用的是 player.isInvisibleTo(viewer)，我们这条背饰线之前只判了自己的隐身标记。
      Player localViewer = net.minecraft.client.Minecraft.getInstance().player;
      if (!inWardrobePreview && localViewer != null && localViewer != entity && entity.isInvisibleTo(localViewer)) {
         return;
      }

      // 本能透视（杀手 / 多数中立的 Alt 本能）期间不画背饰：
      // 官方这时看到的是发光轮廓，皮肤细节看不清；本模组模型面数大，全体开本能是最卡的场景。
      // 判定走官方 SREClient.isInstinctEnabled()（开关：pifu.json 的 hideCosmeticsInInstinct）。
      if (!inWardrobePreview && com.pifu.compat.OfficialInstinctBridge.shouldSkipCosmetics()) {
         return;
      }

      // ---- 自定义摆放：额外挂的最多 2 件帽子/背饰（服主 2026-11-14 定的功能）----
      // 放在这里是因为本层对每个玩家每帧都会跑，而上面已经做完了隐身/旁观/本能透视过滤。
      // 2026-11-15：数据走 PlacementView —— 自己用本机草稿，别人用服务端广播下来的那份。
      if (entity instanceof Player placementPlayer) {
         try {
            com.pifu.placement.PlacementRenderer.render(poseStack, buffer, light, placementPlayer, this.getParentModel());
         } catch (RuntimeException ex) {
            // 摆放渲染失败绝不影响原有帽子/背饰
            com.pifu.Hats.LOGGER.warn("[pifu] 自定义摆放渲染失败：{}", ex.toString());
         }
      }

      // 「隐藏原装备」开关（服主 2026-11-15）：打开后正常装备的帽子/背饰不再画（衣柜预览除外）。
      // 必须放在上面「画摆件」之后 —— 提前 return 会把自定义摆放也吞掉。
      if (!inWardrobePreview && com.pifu.client.PlacementView.hidesEquipped(entity)) {
         return;
      }

      // 官方「隐藏帽子 / 仅显示自己」（服主 2026-12-01）：这条背饰线也停，
      // 和官方帽子链、我们自己的摆放、主 mod 的 back/<id> 线保持一致。
      if (!inWardrobePreview && com.pifu.compat.OfficialHatsConfig.hiddenFor(entity)) {
         return;
      }

      // ---- 物品来源：与上游那条渲染线同源 -------------------------------------
      ItemStack hat = ItemStack.EMPTY;
      String source = "空";
      if (entity instanceof net.minecraft.client.player.AbstractClientPlayer client) {
         hat = com.pifu.client.compat.HostHatClientStack.resolve(client);
         if (!hat.isEmpty()) {
            source = "宿主状态";
         }
      }
      if (hat.isEmpty()) {
         hat = entity.getItemBySlot(EquipmentSlot.HEAD);
         if (!hat.isEmpty()) {
            source = "头盔槽";
         }
      }
      if (hat.isEmpty() && entity == localViewer && isLocalEquippedLaowuScarf()) {
         hat = laowuScarfPreviewStack();
         if (!hat.isEmpty()) {
            source = "衣柜状态";
         }
      }
      if (inWardrobePreview) {
         ItemStack previewed = com.pifu.client.compat.MainModPreview.previewedStack(entity);
         if (!previewed.isEmpty()) {
            hat = previewed;
            source = "预览";
         }
      }

      // ---- 只画背饰，头饰/武器交给上游那条线 ---------------------------------
      boolean laowuScarf = isLaowuScarf(hat);
      boolean bodyAnchor = laowuScarf || (!hat.isEmpty()
              && HatAnchorHelper.BODY.equals(HatAnchorHelper.anchorFor(hat)));
      HatRenderDiagnostics.noteResolution(source, hat, bodyAnchor);
      // 背饰跟随换皮/变形（方案 C）：非本人显示时，画目标玩家的背饰；目标没有就不画。
      // 只替换"要画哪件物品"，pose 与显示上下文一律不动 → 现有背饰位置不受影响。
      if (bodyAnchor && entity instanceof net.minecraft.client.player.AbstractClientPlayer bodyPlayer) {
         // 渡鸦狩猎中不画背饰（对齐官方 RavenPlayerComponent.isHunting）
         if (com.pifu.compat.OfficialHatBridge.isRavenHunting(bodyPlayer)) {
            return;
         }
         ItemStack followed = com.pifu.compat.OfficialHatBridge.followedBackItem(bodyPlayer, hat);
         if (followed != null) {
            if (followed.isEmpty()) {
               return;
            }
            hat = followed;
            laowuScarf = isLaowuScarf(hat);
         }
      }
      if (!bodyAnchor) {
         return;
      }

      if (laowuScarf && this.getParentModel() instanceof net.minecraft.client.model.PlayerModel<?> playerModel) {
         float phaseSeed = (entity.getUUID().hashCode() & 0xFFFF) * 0.001f;
         float hissProgress = LaowuScarfAnimClient.getHissProgress(entity.getId());
         LaowuScarfModel.renderAnimated(
                 poseStack,
                 buffer.getBuffer(net.minecraft.client.renderer.RenderType.entityCutoutNoCull(LaowuScarfModel.TEXTURE)),
                 light,
                 OverlayTexture.NO_OVERLAY,
                 playerModel,
                 limbSwing,
                 limbSwingAmount,
                 ageInTicks,
                 phaseSeed,
                 hissProgress
         );
         return;
      }

      poseStack.pushPose();
      EntityModel<T> model = this.getParentModel();
      boolean applied = false;
      // 挂身体的背饰【只】走躯干，绝不放回头上：
      //   1) 原版人形模型 → humanoid.body（唯一无歧义的躯干部件）
      //   2) 别的模型（自定义玩家模型等）→ 反射找名字含 body/torso/chest/waist 的部件
      //   3) 都找不到 → 这一帧不画并记一次日志
      if (model instanceof HumanoidModel<?> humanoid) {
         humanoid.body.translateAndRotate(poseStack);
         applied = true;
      } else {
         ModelPart body = this.resolveBodyPart(model);
         if (body != null) {
            body.translateAndRotate(poseStack);
            applied = true;
         } else {
            logBodyAnchorMiss(model, hat);
         }
      }
      if (!applied) {
         poseStack.popPose();
         return;
      }

      applyPlayerPose(poseStack, entity);
      // 自己画背饰时也走 HEAD 上下文（拿的就是头部那套 display 变换），
      // 用这个开关让物品渲染入口的"背饰不许出现在头上"拦截让开我们自己这一份。
      com.pifu.compat.BackAccessoryHeadGuard.setRenderingOurselves(true);
      try {
         Minecraft.getInstance()
            .getItemRenderer()
            .renderStatic(entity, hat, ItemDisplayContext.HEAD, false, poseStack, buffer,
                    entity.level(), light, OverlayTexture.NO_OVERLAY, 0);
      } finally {
         com.pifu.compat.BackAccessoryHeadGuard.setRenderingOurselves(false);
      }
      poseStack.popPose();
   }

   /**
    * 玩家背饰的姿势（原 {@code helper/individual/PlayerHatHelper} 的数学，逐字保留）。
    *
    * <p>收敛时那 25 个逐实体 helper 已删除 —— 本层现在只为玩家画背饰，所以只留这一份。
    * 数值一个字都没改：先绕 X/Y 各翻 180°，再缩放（戴着头盔时 0.7，否则 0.62），最后 Y 偏移 0.42。</p>
    */
   private static void applyPlayerPose(PoseStack poseStack, LivingEntity entity) {
      if (!(entity instanceof Player player)) {
         return;
      }
      poseStack.mulPose(Axis.XP.rotationDegrees(180.0F));
      poseStack.mulPose(Axis.YP.rotationDegrees(180.0F));
      float scale = 0.62F;
      double yOffset = 0.42;
      ItemStack helmet = player.getItemBySlot(EquipmentSlot.HEAD);
      if (!helmet.isEmpty()) {
         scale = 0.7F;
         yOffset = 0.42;
      }
      poseStack.scale(scale, scale, scale);
      poseStack.translate(0.0, yOffset, 0.0);
   }

   private static ItemStack laowuPreviewCache = ItemStack.EMPTY;

   private static ItemStack laowuScarfPreviewStack() {
      if (laowuPreviewCache.isEmpty()) {
         try {
            ItemStack preview = com.habitrain.lottery.api.skin.SkinItems.preview("hat/" + com.pifu.laowu.LaowuScarfEvents.HAT_ID);
            if (preview != null && !preview.isEmpty()) {
               laowuPreviewCache = preview;
            }
         } catch (Throwable ignored) {
         }
      }
      return laowuPreviewCache;
   }

   private static boolean isLocalEquippedLaowuScarf() {
      try {
         var client = com.habitrain.lottery.api.skin.client.CustomSkinRenderPipeline.client();
         for (var entry : client.entries()) {
            if (entry.equipped() && "hat".equals(entry.type())
                    && com.pifu.laowu.LaowuScarfEvents.HAT_ID.equals(entry.id())) {
               return true;
            }
         }
      } catch (Throwable ignored) {
      }
      return false;
   }

   private static boolean isLaowuScarf(ItemStack stack) {
      if (stack == null || stack.isEmpty()) {
         return false;
      }
      if (com.pifu.laowu.LaowuScarfEvents.HAT_ITEM_ID.equals(
              net.minecraft.core.registries.BuiltInRegistries.ITEM.getKey(stack.getItem()))) {
         return true;
      }
      try {
         String entry = com.habitrain.lottery.api.skin.SkinItems.entryOf(stack);
         return ("hat/" + com.pifu.laowu.LaowuScarfEvents.HAT_ID).equals(entry);
      } catch (Throwable ignored) {
         return false;
      }
   }

   /** 背饰找不到躯干部件时只记一次，避免刷屏。 */
   private static final java.util.Set<String> BODY_ANCHOR_MISS_LOGGED =
           java.util.concurrent.ConcurrentHashMap.newKeySet();

   private static void logBodyAnchorMiss(EntityModel<?> model, ItemStack hat) {
      String key = hat.getItem().toString() + "|" + model.getClass().getName();
      if (BODY_ANCHOR_MISS_LOGGED.add(key)) {
         com.pifu.Hats.LOGGER.warn("[pifu] 背饰 {} 的模型 {} 上找不到躯干部件，这一帧不画"
                         + "（避免被错误地画到头上；如果这顶帽子看不到，请把这条日志发出来）",
                 hat.getItem(), model.getClass().getName());
      }
   }

   /**
    * 在非原版人形模型上找躯干部件：先看字段名（body/torso/chest/waist），
    * 再进模型树按部件名找（body/torso/chest/real_body/waist）。
    */
   private ModelPart resolveBodyPart(EntityModel<T> model) {
      // 性能：反射遍历字段 + 递归找部件是重活，模型实例的生命周期内结果不会变 → 按实例记忆。
      java.util.Optional<ModelPart> cached = BODY_PART_CACHE.get(model);
      if (cached != null) {
         return cached.orElse(null);
      }
      ModelPart found = resolveBodyPartRaw(model);
      BODY_PART_CACHE.put(model, java.util.Optional.ofNullable(found));
      return found;
   }

   private static final java.util.Map<Object, java.util.Optional<ModelPart>> BODY_PART_CACHE =
           java.util.Collections.synchronizedMap(new java.util.WeakHashMap<>());

   private ModelPart resolveBodyPartRaw(EntityModel<T> model) {
      if (model instanceof net.minecraft.client.model.QuadrupedModel<?> quadruped) return quadruped.body;
      if (model instanceof net.minecraft.client.model.HierarchicalModel<?> tree) {
         ModelPart body = findNamedBodyPart(tree.root(), new java.util.HashSet<>());
         if (body != null) return body;
      }
      // Custom model classes have no common torso contract. Never open private vanilla fields.
      Class<?> type = model.getClass();
      if (!type.getName().startsWith("net.minecraft.")) {
         for (java.lang.reflect.Field field : type.getFields()) {
            try {
               Object value = field.get(model);
               if (!(value instanceof ModelPart part)) {
                  continue;
               }
               ModelPart named = this.findNamedBodyPart(part, new java.util.HashSet<>());
               if (named != null) {
                  return named;
               }
               String name = field.getName().toLowerCase(java.util.Locale.ROOT);
               if (name.contains("body") || name.contains("torso") || name.contains("chest")
                       || name.contains("waist")) {
                  return part;
               }
            } catch (Throwable ignored) {
               // 反射失败就当这个字段不存在
            }
         }
      }
      return null;
   }

   private ModelPart findNamedBodyPart(ModelPart part, java.util.Set<ModelPart> visited) {
      if (!visited.add(part)) {
         return null;
      }
      for (String candidate : new String[] {"body", "torso", "chest", "real_body", "waist"}) {
         if (part.hasChild(candidate)) {
            return part.getChild(candidate);
         }
      }
      // 性能：原来用 getAllParts().toList() 每帧建一次列表 → 改成直接迭代 stream（不落 list）
      java.util.Iterator<ModelPart> iterator = part.getAllParts().iterator();
      while (iterator.hasNext()) {
         ModelPart child = iterator.next();
         if (child != part) {
            ModelPart nested = this.findNamedBodyPart(child, visited);
            if (nested != null) {
               return nested;
            }
         }
      }
      return null;
   }
}
