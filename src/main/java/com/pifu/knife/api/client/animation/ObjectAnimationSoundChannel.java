/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  net.minecraft.client.Minecraft
 *  net.minecraft.client.player.LocalPlayer
 *  net.minecraft.resources.ResourceLocation
 *  net.minecraft.world.entity.Entity
 */
package com.pifu.knife.api.client.animation;

import com.pifu.knife.api.client.animation.AnimationSoundChannelContent;
import com.pifu.knife.client.sound.SoundPlayManager;
import java.util.Arrays;
import net.minecraft.client.Minecraft;
import net.minecraft.client.player.LocalPlayer;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.entity.Entity;

public class ObjectAnimationSoundChannel {
    public AnimationSoundChannelContent content;

    public ObjectAnimationSoundChannel() {
    }

    public ObjectAnimationSoundChannel(AnimationSoundChannelContent content) {
        this.content = content;
    }

    public void playSound(double fromTimeS, double toTimeS, Entity entity, int distance, float volume, float pitch) {
        if (this.content == null) {
            return;
        }
        if (fromTimeS == toTimeS) {
            return;
        }
        if (fromTimeS > toTimeS && fromTimeS <= this.getEndTimeS()) {
            this.playSound(0.0, toTimeS, entity, distance, volume, pitch);
            toTimeS = this.getEndTimeS();
        }
        int to = this.computeIndex(toTimeS, false);
        int from = this.computeIndex(fromTimeS, true);
        float mixVolume = volume;
        LocalPlayer player = Minecraft.getInstance().player;
        if (player != null) {
            mixVolume *= 1.0f - Math.min(1.0f, (float)Math.sqrt(player.distanceToSqr(entity.position())) / (float)distance);
            mixVolume *= mixVolume;
        }
        for (int i = from + 1; i <= to; ++i) {
            ResourceLocation name = this.content.keyframeSoundName[i];
            SoundPlayManager.playClientSound(entity, name, mixVolume, pitch, distance);
        }
    }

    public double getEndTimeS() {
        return this.content.keyframeTimeS[this.content.keyframeTimeS.length - 1];
    }

    private int computeIndex(double timeS, boolean open) {
        int index = Arrays.binarySearch(this.content.keyframeTimeS, timeS);
        if (index >= 0) {
            return open ? index - 1 : index;
        }
        return -index - 2;
    }
}

