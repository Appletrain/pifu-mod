package com.pifu.mixin.habitskins;

import java.util.ArrayDeque;

import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Shadow;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

import net.minecraft.world.entity.LivingEntity;

/**
 * 防御：habitrain_skins 的 {@code ClawAnimation.end()} 会直接 {@code RENDERING.pop()}，
 * 若 {@code begin/end} 不配对（渲染中途提前返回、嵌套渲染等），栈已空就会抛
 * {@code java.util.NoSuchElementException} 并从实体渲染线程崩溃
 * （见 2026-10-22 的 crash-report：ClawAnimation.java:55 → ArrayDeque.pop）。
 *
 * <p>这里只在栈空时取消调用，正常配对时行为完全不变。</p>
 */
@Mixin(targets = "com.mike.habitrainskins.client.claw.ClawAnimation")
public abstract class ClawAnimationGuardMixin {

    @Shadow
    private static ArrayDeque<LivingEntity> RENDERING;

    @Inject(method = "end", at = @At("HEAD"), cancellable = true)
    private static void pifu$guardEmptyPop(LivingEntity entity, CallbackInfo ci) {
        if (RENDERING == null || RENDERING.isEmpty()) {
            ci.cancel();
        }
    }
}
