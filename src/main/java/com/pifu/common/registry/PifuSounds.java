package com.pifu.common.registry;

import net.minecraft.core.Registry;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;

/** pifu 模组服务端/客户端共用音效注册表。 */
public final class PifuSounds {
    public static final SoundEvent LAOWU_SCARF_HISS_1 = register("laowu_scarf/hiss_1");
    public static final SoundEvent LAOWU_SCARF_HISS_2 = register("laowu_scarf/hiss_2");
    public static final SoundEvent LAOWU_SCARF_HURT = register("laowu_scarf/hurt");

    private PifuSounds() {
    }

    private static SoundEvent register(String path) {
        ResourceLocation id = ResourceLocation.fromNamespaceAndPath("pifu", path);
        return Registry.register(BuiltInRegistries.SOUND_EVENT, id, SoundEvent.createVariableRangeEvent(id));
    }

    /** 触发静态初始化，在模组启动阶段完成全部 SoundEvent 注册。 */
    public static void register() {
        if (LAOWU_SCARF_HISS_1 == null || LAOWU_SCARF_HISS_2 == null || LAOWU_SCARF_HURT == null) {
            throw new IllegalStateException("PifuSounds failed to register");
        }
    }
}
