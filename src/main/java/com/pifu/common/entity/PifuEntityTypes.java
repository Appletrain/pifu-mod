package com.pifu.common.entity;

import com.pifu.Hats;
import net.fabricmc.fabric.api.object.builder.v1.entity.FabricEntityTypeBuilder;
import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.EntityDimensions;
import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.MobCategory;

/**
 * 本模组自有的实体类型。目前只有樱花手雷特效一个。
 *
 * <p>用 Fabric 的 {@link FabricEntityTypeBuilder} 而不是直接 {@code EntityType.Builder}，
 * 是因为 1.21.1 的 vanilla builder 对 {@code build(String)} 的签名在多个版本间反复改过，
 * Fabric 封装更稳，且这里本来就在 Fabric 环境。</p>
 */
public final class PifuEntityTypes {

    public static final EntityType<SakuraBloomEntity> SAKURA_BLOOM = Registry.register(
            BuiltInRegistries.ENTITY_TYPE,
            ResourceLocation.fromNamespaceAndPath(Hats.MODID, "sakura_bloom"),
            FabricEntityTypeBuilder.create(MobCategory.MISC, SakuraBloomEntity::new)
                    .dimensions(EntityDimensions.fixed(1.0F, 1.0F))
                    .trackRangeBlocks(10)
                    .trackedUpdateRate(1)
                    .build());

    private PifuEntityTypes() {
    }

    public static void register() {
        // 静态字段初始化即完成注册；保留方法是为了让入口点的调用顺序显式可读。
    }
}
