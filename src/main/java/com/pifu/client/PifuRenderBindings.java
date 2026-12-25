package com.pifu.client;

import com.habitrain.lottery.api.bridge.LotteryPublicQueryAndSkinApi;
import com.habitrain.lottery.api.skin.client.CustomSkinRenderPipeline;
import com.habitrain.lottery.api.skin.client.SkinSoundPreferences;
import com.pifu.Config;
import com.pifu.client.compat.HostHatClientStack;
import com.pifu.client.compat.MainModPreview;
import com.pifu.client.gui.PifuStyleButton;
import com.pifu.client.model.PifuMeshModels;
import com.pifu.client.render.CatMaidOutfitModel;
import com.pifu.client.render.HatRenderLayer;
import com.pifu.client.tacz.FirstPersonArms;
import com.pifu.client.tacz.GunReticleHud;
import com.pifu.compat.BackAccessoryHeadGuard;
import com.pifu.compat.HatFade;
import com.pifu.compat.OfficialHatsConfig;
import com.pifu.compat.OfficialInstinctBridge;
import com.pifu.knife.client.McsKnifeAssets;
import com.pifu.knife.client.McsKnifeRenderer;
import com.pifu.placement.PlacementSnapshot;
import io.wifi.starrailexpress.contract.client.HudVisibilityGate;
import io.wifi.starrailexpress.contract.client.PlayerPoseRenderRegistry;
import net.fabricmc.fabric.api.client.rendering.v1.LivingEntityFeatureRendererRegistrationCallback;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.AbstractClientPlayer;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.entity.LivingEntityRenderer;
import net.minecraft.client.renderer.texture.OverlayTexture;
import net.minecraft.client.resources.PlayerSkin;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.network.chat.Component;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.entity.EquipmentSlot;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;

import java.util.Optional;

/** Both skin packs share the same head, back, item and hand dispatch points. */
final class PifuRenderBindings {
    private PifuRenderBindings() {}

    @SuppressWarnings({"unchecked", "rawtypes"})
    static void register() {
        LivingEntityFeatureRendererRegistrationCallback.EVENT.register((type, renderer, helper, context) ->
                helper.register(new HatRenderLayer((LivingEntityRenderer) renderer)));
        CustomSkinRenderPipeline.MESH.register(com.pifu.client.model.PifuOnDemandMeshLoader::renderMesh);
        CustomSkinRenderPipeline.MODEL.register((id, original) -> {
            var meshProxy = com.pifu.client.model.PifuOnDemandMeshLoader.wrapLookup(id, original);
            if (meshProxy != null) return meshProxy;
            var rawHatProxy = wrapRawHatOnDemand(id, original);
            if (rawHatProxy != null) return rawHatProxy;
            return PifuMeshModels.wrapLookup(id, original);
        });
        CustomSkinRenderPipeline.HIDE_BACK.register(entity -> {
            if (!(entity instanceof AbstractClientPlayer player)) return false;
            if (MainModPreview.isPreviewing(player)) {
                String preview = MainModPreview.previewEntry(player);
                if (preview == null || preview.startsWith("back/")) return false;
            }
            return suppressed(player);
        });
        CustomSkinRenderPipeline.HIDE_VIRTUAL_HAT.register(entity -> {
            if (!(entity instanceof AbstractClientPlayer player) || MainModPreview.isPreviewing(player)) return false;
            ItemStack stack = HostHatClientStack.resolve(player);
            return invisible(player, stack) || suppressed(player) || HatFade.hideForHeadItem(player)
                    || BackAccessoryHeadGuard.isBodyAccessoryEntity(player) || BackAccessoryHeadGuard.isBodyAccessory(stack);
        });
        CustomSkinRenderPipeline.HIDE_HEAD_ITEM.register(entity -> {
            ItemStack stack = entity.getItemBySlot(EquipmentSlot.HEAD);
            if (!PlacementView.isEquippedSkinHat(stack)) return false;
            if (BackAccessoryHeadGuard.isOwnHatInHeadSlot(entity)) return true;
            return !MainModPreview.isPreviewing(entity) && (invisible(entity, stack) || suppressed(entity));
        });
        CustomSkinRenderPipeline.HOLDER.register((entity, stack, draw) -> {
            var previous = McsKnifeRenderer.animator();
            McsKnifeRenderer.setAnimator(entity);
            try { draw.run(); } finally { McsKnifeRenderer.setAnimator(previous); }
        });
        CustomSkinRenderPipeline.ITEM.register((renderer, stack, context, left, poses, buffers, light, overlay, model) -> {
            if ((context == ItemDisplayContext.HEAD || context == ItemDisplayContext.FIXED && MainModPreview.isOpen())
                    && com.pifu.Config.hideBackAccessoriesOnHead && isHat(stack)
                    && !BackAccessoryHeadGuard.isRenderingOurselves() && BackAccessoryHeadGuard.isBodyAccessory(stack)) return true;
            try {
                return McsKnifeRenderer.renderWorld(stack, context, poses, buffers, light, overlay);
            } catch (RuntimeException | LinkageError failure) {
                warnOnce(failure);
                return false;
            }
        });
        CustomSkinRenderPipeline.HAND.register((player, partial, pitch, hand, swing, stack, equip, poses, buffers, light) -> {
            try {
                var main = player.getMainHandItem();
                if (McsKnifeAssets.skinIdOf(main) == null) {
                    if (hand == InteractionHand.MAIN_HAND) {
                        McsKnifeRenderer.notifySwitchedAway(player);
                    }
                    return false;
                }
                return hand == InteractionHand.MAIN_HAND
                        ? McsKnifeRenderer.renderFirstPerson(main, poses, buffers, light, partial)
                        : stack.isEmpty() && McsKnifeAssets.entryOf(main) != null;
            } catch (RuntimeException | LinkageError failure) {
                warnOnce(failure);
                return false;
            }
        });
        CustomSkinRenderPipeline.HIDE_ARM.register(entity -> McsKnifeAssets.skinIdOf(entity.getMainHandItem()) != null
                && McsKnifeAssets.entryOf(entity.getMainHandItem()) != null);
        PlayerPoseRenderRegistry.AFTER_SETUP.register((model, entity, walk, speed, age, yaw, pitch) -> {
            if (hideBodyArms(entity)) {
                model.leftArm.visible = model.rightArm.visible = false;
                model.leftSleeve.visible = model.rightSleeve.visible = false;
            } else {
                com.pifu.knife.client.RevolverThirdPersonPose.apply(model, entity);
            }
        });
        PlayerPoseRenderRegistry.HELD_ITEM.register((model, entity, stack, context, arm, pose, buffers, light) ->
                hideBodyArms(entity) && McsKnifeAssets.skinIdOf(stack) != null);
        HudVisibilityGate.register(layer -> layer == HudVisibilityGate.Layer.CROSSHAIR && GunReticleHud.suppressesVanillaCrosshair());
        CustomSkinRenderPipeline.registerBackRenderer("back/pifu_cat_maid_outfit",
                (model, poses, buffers, light, player, limbSwing, limbSwingAmount, partialTick, ageInTicks, netHeadYaw, headPitch) -> {
                    var vc = buffers.getBuffer(RenderType.entityCutoutNoCull(CatMaidOutfitModel.TEXTURE));
                    boolean slimArms = player.getSkin().model() == PlayerSkin.Model.SLIM;
                    CatMaidOutfitModel.renderAnimated(
                            poses, vc, light, OverlayTexture.NO_OVERLAY,
                            model, limbSwing, limbSwingAmount, ageInTicks, player.getId() * 1.37f, slimArms);
                    return true;
                });
        LotteryPublicQueryAndSkinApi.registerWardrobeActionWidget(context -> {
            String path = context.selectedSkinId().getPath();
            if ("revolver/pifu_rsh12".equals(path)) {
                return Optional.of(new PifuStyleButton(0, 0, 128, 20,
                        rsh12ModeLabel(),
                        button -> {
                            Config.rsh12SoundMode = (Config.rsh12SoundMode + 1) % 3;
                            Config.save();
                            try {
                                SkinSoundPreferences.requestEnabled("revolver", "pifu_rsh12", Config.rsh12SoundMode != 0);
                            } catch (Throwable ignored) {
                            }
                            button.setMessage(rsh12ModeLabel());
                        }).withTooltip(Component.translatable("pifu.gun_sound.mode.tooltip")));
            }
            if (!path.startsWith("hat/") && !path.startsWith("back/")) return Optional.empty();
            return Optional.of(new PifuStyleButton(0, 0, 104, 20, Component.translatable("pifu.placement.open"),
                    button -> PlacementClient.open()).withTooltip(Component.translatable(
                    "pifu.placement.open.tooltip", PlacementSnapshot.SLOT_COUNT)));
        });
    }

    private static Component rsh12ModeLabel() {
        return Component.translatable("pifu.gun_sound.mode." + Math.floorMod(Config.rsh12SoundMode, 3));
    }

    private static boolean warned;
    private static void warnOnce(Throwable failure) {
        if (warned) return;
        warned = true;
        com.pifu.knife.KnifeLog.LOGGER.error("MCS knife render failed", failure);
    }
    private static boolean hideBodyArms(LivingEntity entity) {
        return entity instanceof AbstractClientPlayer player && FirstPersonArms.isFirstPersonBodyPass(player)
                && (McsKnifeAssets.skinIdOf(player.getMainHandItem()) != null
                    || McsKnifeAssets.skinIdOf(player.getOffhandItem()) != null);
    }
    private static boolean suppressed(LivingEntity entity) {
        return OfficialInstinctBridge.shouldSkipCosmetics() || OfficialHatsConfig.hiddenFor(entity)
                || PlacementView.hidesEquipped(entity);
    }
    private static boolean isHat(ItemStack stack) {
        return !stack.isEmpty() && "hats".equals(BuiltInRegistries.ITEM.getKey(stack.getItem()).getNamespace());
    }
    private static final ThreadLocal<Boolean> RESOLVING_RAW_HAT = ThreadLocal.withInitial(() -> Boolean.FALSE);

    private static net.minecraft.client.resources.model.BakedModel wrapRawHatOnDemand(
            net.minecraft.resources.ResourceLocation id,
            net.minecraft.client.resources.model.BakedModel original) {
        if (id == null || original == null
                || !com.habitrain.lottery.api.skin.client.asset.SkinAssetApi.isOnDemandEnabled()) {
            return null;
        }
        if (original instanceof com.habitrain.lottery.api.skin.client.asset.SkinBoundsProvider) {
            return null;
        }
        if (!"hats".equals(id.getNamespace()) || id.getPath().indexOf('/') >= 0) {
            return null;
        }
        String name = id.getPath();
        if (com.pifu.compat.PifuSkinRegistrar.HAT_BLACKLIST.contains(name)) {
            return null;
        }
        if (Boolean.TRUE.equals(RESOLVING_RAW_HAT.get())) {
            return null;
        }
        RESOLVING_RAW_HAT.set(Boolean.TRUE);
        try {
            ItemStack preview = com.habitrain.lottery.api.skin.SkinItems.preview("hat/" + name);
            if (preview == null || preview.isEmpty()) {
                return null;
            }
            var resolved = CustomSkinRenderPipeline.client().model(preview, false, original);
            return resolved == original ? null : resolved;
        } catch (Throwable ignored) {
            return null;
        } finally {
            RESOLVING_RAW_HAT.set(Boolean.FALSE);
        }
    }

    private static boolean invisible(LivingEntity entity, ItemStack stack) {
        var viewer = Minecraft.getInstance().player;
        return entity.isSpectator() || viewer != null && entity.isInvisibleTo(viewer) || isHat(stack) && entity.isInvisible();
    }
}
