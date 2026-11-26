package com.pifu.client.mcs;

import java.util.List;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;

/**
 * 一个 MCS 刀皮肤的 baked model：物品栏/手里的四边形全部来自 {@link McsSkin} 的当帧姿势。
 *
 * <p>基座（{@code item/generated} 的图标）只在<b>非满屏物品渲染</b>时使用；手里/地上/展示框
 * 一律用骨骼动画四边形，避免"图标和模型叠在一起"。</p>
 */
public final class McsKnifeModel implements BakedModel {

    private final BakedModel base;
    private final McsSkin skin;

    public McsKnifeModel(BakedModel base, McsSkin skin) {
        this.base = base;
        this.skin = skin;
    }

    public McsSkin skin() {
        return this.skin;
    }

    private static float partialTick() {
        Minecraft minecraft = Minecraft.getInstance();
        if (minecraft.level == null) {
            return 0.0F;
        }
        return minecraft.getTimer().getGameTimeDeltaPartialTick(false);
    }

    @Override
    public List<BakedQuad> getQuads(BlockState state, Direction face, RandomSource random) {
        if (face != null) {
            return List.of();
        }
        return this.skin.quads(partialTick());
    }

    @Override
    public boolean useAmbientOcclusion() {
        return false;
    }

    @Override
    public boolean isGui3d() {
        return true;
    }

    @Override
    public boolean usesBlockLight() {
        return true;
    }

    @Override
    public boolean isCustomRenderer() {
        return false;
    }

    @Override
    public TextureAtlasSprite getParticleIcon() {
        return this.base.getParticleIcon();
    }

    @Override
    public ItemTransforms getTransforms() {
        return this.base.getTransforms();
    }

    @Override
    public ItemOverrides getOverrides() {
        return this.base.getOverrides();
    }
}
