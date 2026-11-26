package com.pifu.mixin.client;

import com.pifu.client.tacz.GunReticleHud;
import net.minecraft.client.DeltaTracker;
import net.minecraft.client.gui.Gui;
import net.minecraft.client.gui.GuiGraphics;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/**
 * 带准星的枪皮自己在 {@link GunReticleHud} 里画准星，原版准星要让位，否则两个十字叠在一起。
 */
@Mixin(Gui.class)
public abstract class CrosshairMixin {

    @Inject(method = "renderCrosshair", at = @At("HEAD"), cancellable = true)
    private void pifu$noVanillaCrosshair(GuiGraphics graphics, DeltaTracker deltaTracker, CallbackInfo ci) {
        if (GunReticleHud.suppressesVanillaCrosshair()) {
            ci.cancel();
        }
    }
}
