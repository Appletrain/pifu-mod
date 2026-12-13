package com.pifu.common.entity;

import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.Entity;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.level.Level;

/**
 * 樱花手雷特效实体：纯视觉，服务端 spawn 之后由客户端按 {@link #tickCount} 播放骨架动画，
 * 生命周期结束服务端 discard，客户端随实体移除而消失。
 *
 * <p>不做伤害、不做击退、不参与碰撞——伤害照旧由源 Mod 的原版手雷结算，
 * 这里只负责「原版爆炸粒子被皮肤特效 API 抑制之后」的那段演出。</p>
 */
public class SakuraBloomEntity extends Entity {

    /** 与 Defeat_Bloom 动画时长对齐：1.86 秒 = 37.2 tick，取 38。 */
    public static final int LIFETIME_TICKS = 38;

    public SakuraBloomEntity(EntityType<?> type, Level level) {
        super(type, level);
        this.noPhysics = true;
        this.setNoGravity(true);
    }

    @Override
    public void tick() {
        super.tick();
        if (!this.level().isClientSide && this.tickCount >= LIFETIME_TICKS) {
            this.discard();
        }
    }

    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        // 没有需要同步的状态：动画进度完全由服务端 tickCount 推出来，客户端保持一致。
    }

    @Override
    protected void readAdditionalSaveData(CompoundTag tag) {
        // 一次性特效，不落盘。
    }

    @Override
    protected void addAdditionalSaveData(CompoundTag tag) {
        // 一次性特效，不落盘。
    }

    @Override
    public boolean isPickable() {
        return false;
    }

    @Override
    public boolean shouldRenderAtSqrDistance(double distanceSqr) {
        // 1.5 格的演出，32 格内可见足够；再远看不见也无所谓。
        return distanceSqr < 32.0D * 32.0D;
    }
}
