package com.pifu.knife.client.sound;

import com.pifu.Config;
import net.minecraft.client.Minecraft;
import net.minecraft.client.resources.sounds.SimpleSoundInstance;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.sounds.SoundEvent;
import net.minecraft.sounds.SoundSource;
import net.minecraft.util.RandomSource;
import net.minecraft.world.entity.Entity;

/**
 * 播放皮肤包动画里写死的音效关键帧。
 *
 * <p>TaCZ 的做法是自己实现一个 {@code SoundInstance} 直接从枪包目录流式读 ogg；我们走原版通道，
 * 因此皮肤包必须把 ogg 放在 {@code assets/<namespace>/sounds/<path>.ogg} 并给出
 * {@code assets/<namespace>/sounds.json}（见 pifu-df-pack 里的 {@code assets/katana/sounds.json}）。
 * 播放时用 {@link SoundEvent#createVariableRangeEvent(ResourceLocation)} 现场造事件，
 * 不依赖任何编译期注册表 —— 所以新增皮肤包只加资源、不用改代码。</p>
 *
 * <p><b>为什么不和原版刀音效打架</b>：原版刀（{@code item.knife.prepare} / {@code item.knife.stab}）
 * 由物品逻辑自己播，我们一条都不拦。这里只播皮肤包动画里的"出鞘 / 检视 / 挥砍"三类，
 * 并且三类的开关独立（{@code config/pifu.json → knifeSounds}），默认关掉挥砍音以免和
 * {@code item.knife.stab} 同时响。</p>
 */
public final class SoundPlayManager {

    private SoundPlayManager() {
    }

    public static void playClientSound(Entity entity, ResourceLocation soundName, float volume, float pitch,
                                       int distance) {
        if (soundName == null || !Config.knifeSounds) {
            return;
        }
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null || minecraft.getSoundManager() == null) {
            return;
        }
        float playVolume = volume * Config.knifeSoundVolume;
        if (playVolume <= 0.01f) {
            return;
        }
        SoundEvent event = SoundEvent.createVariableRangeEvent(soundName);
        double x = entity == null ? 0.0 : entity.getX();
        double y = entity == null ? 0.0 : entity.getY();
        double z = entity == null ? 0.0 : entity.getZ();
        minecraft.getSoundManager().play(new SimpleSoundInstance(event, SoundSource.PLAYERS, playVolume,
                pitch <= 0.0f ? 1.0f : pitch, RandomSource.create(), x, y, z));
    }
}
