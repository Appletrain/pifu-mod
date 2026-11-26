/*
 * Decompiled with CFR 0.152.
 * 
 * Could not load the following classes:
 *  com.google.gson.JsonParser
 *  net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier
 *  net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin
 *  net.minecraft.net.minecraft.client.renderer.texture.TextureAtlasSprite
 *  net.minecraft.net.minecraft.client.resources.model.BakedModel
 *  net.minecraft.net.minecraft.core.Direction
 *  net.minecraft.net.minecraft.world.level.block.state.BlockState
 *  net.minecraft.net.minecraft.resources.ResourceLocation
 *  net.minecraft.net.minecraft.util.RandomSource
 *  net.minecraft.net.minecraft.client.renderer.block.model.BakedQuad
 *  net.minecraft.net.minecraft.client.renderer.block.model.ItemOverrides
 *  net.minecraft.net.minecraft.client.renderer.block.model.ItemTransforms
 *  org.joml.Matrix3f
 *  org.joml.Matrix4f
 *  org.joml.Matrix4fc
 *  org.joml.Vector3f
 *  org.joml.Vector3fc
 */
package com.pifu.client.tacz;

import com.google.gson.JsonParser;
import org.slf4j.LoggerFactory;

import com.pifu.client.tacz.PifuTaczSkins;
import com.pifu.client.tacz.McsKnifeRig;
import com.pifu.client.tacz.McsKnifeTimeline;
import com.pifu.client.tacz.UspRig;
import java.io.BufferedReader;
import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.CompletableFuture;
import net.fabricmc.fabric.api.client.model.loading.v1.ModelModifier;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.minecraft.client.renderer.texture.TextureAtlasSprite;
import net.minecraft.client.resources.model.BakedModel;
import net.minecraft.core.Direction;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.RandomSource;
import net.minecraft.client.renderer.block.model.BakedQuad;
import net.minecraft.client.renderer.block.model.ItemOverrides;
import net.minecraft.client.renderer.block.model.ItemTransforms;
import org.joml.Matrix3f;
import org.joml.Matrix4f;
import org.joml.Matrix4fc;
import org.joml.Vector3f;
import org.joml.Vector3fc;

public final class McsKnifeModels
implements net.minecraft.client.resources.model.BakedModel {
    private static final org.slf4j.Logger LOGGER = org.slf4j.LoggerFactory.getLogger("pifu/tacz");
    private static volatile Map<String, McsKnifeRig> rigs = Map.of();
    private final net.minecraft.client.resources.model.BakedModel base;
    private final List<net.minecraft.client.renderer.block.model.BakedQuad> quads;

    private static long lastLogTick;
    private static String lastLogId;

    /** 第一人称接管时打一条（每 5 秒最多一条，避免刷屏）。 */
    public static void logFirstPerson(String id) {
        long now = System.currentTimeMillis();
        if (now - lastLogTick < 5000L && id.equals(lastLogId)) {
            return;
        }
        lastLogTick = now;
        lastLogId = id;
        LOGGER.info("tacz: firstperson {}", id);
    }

    public static McsKnifeRig rig(String id) {
        return id == null ? null : rigs.get(id);
    }

    public static void register() {
        LOGGER.info("tacz: register() ids={}", PifuTaczSkins.IDS.size());
        PreparableModelLoadingPlugin.register((resources, executor) -> CompletableFuture.supplyAsync(() -> {
            HashMap<String, McsKnifeRig> loaded = new HashMap<String, McsKnifeRig>();
            for (String id : PifuTaczSkins.IDS) {
                try {
                    BufferedReader reader = resources.openAsReader(net.minecraft.resources.ResourceLocation.fromNamespaceAndPath((String)"pifu", (String)("tacz/knife/" + id + ".json")));
                    try {
                        loaded.put(id, new McsKnifeRig(JsonParser.parseReader((Reader)reader).getAsJsonObject()));
                    }
                    finally {
                        if (reader == null) continue;
                        reader.close();
                    }
                }
                catch (Exception failure) {
                    LOGGER.error("Cannot load MCS2 knife rig {}", (Object)id, (Object)failure);
                }
            }
            return Map.copyOf(loaded);
        }, executor), (loaded, context) -> {
            rigs = loaded;
            LOGGER.info("tacz: rigs loaded {}/{}", loaded.size(), PifuTaczSkins.IDS.size());
            context.modifyModelAfterBake().register(ModelModifier.WRAP_PHASE, (model, bake) -> {
                net.minecraft.resources.ResourceLocation location = bake.resourceId();
                if (model == null || location == null || !location.getNamespace().equals("starrailexpress")) {
                    return model;
                }
                for (String id : PifuTaczSkins.IDS) {
                    // 走 SBM 链路的那几把由 SbmItemRendererMixin 画，这里不能再包一层静态烘焙模型，
                    // 否则第三/第一人称会画出两份刀（一份不动、一份跟着骨骼动）。
                    if (com.pifu.client.sbm.SbmKnifeModels.isSbm(id)) continue;
                    String path = "item/skins/knife/" + id;
                    if (!location.getPath().equals(path) && !location.getPath().equals(path + "_in_hand") || !loaded.containsKey(id)) continue;
                    LOGGER.info("tacz: wrap {}", location);
                    return new McsKnifeModels(model, (McsKnifeRig)loaded.get(id));
                }
                return model;
            });
        });
    }

    private McsKnifeModels(net.minecraft.client.resources.model.BakedModel base, McsKnifeRig rig) {
        this.base = base;
        Matrix4f[] pose = rig.pose(McsKnifeTimeline.Frame.IDLE);
        net.minecraft.client.renderer.texture.TextureAtlasSprite sprite = base.getParticleIcon();
        ArrayList<net.minecraft.client.renderer.block.model.BakedQuad> baked = new ArrayList<net.minecraft.client.renderer.block.model.BakedQuad>();
        for (int i = 0; i < rig.source().bones().size(); ++i) {
            UspRig.Bone bone = rig.source().bones().get(i);
            if (!rig.source().visible(bone)) {
                continue;
            }
            Matrix4f transform = rig.itemBasis().mul((Matrix4fc)pose[i]);
            Matrix3f normals = transform.normal(new Matrix3f());
            for (UspRig.Face face : bone.faces()) {
                Vector3f normal = normals.transform(new Vector3f((Vector3fc)face.normal())).normalize();
                int packed = Math.round(normal.x * 127.0f) & 0xFF | (Math.round(normal.y * 127.0f) & 0xFF) << 8 | (Math.round(normal.z * 127.0f) & 0xFF) << 16;
                int[] vertices = new int[32];
                for (int v = 0; v < 4; ++v) {
                    float[] source = face.vertices()[v];
                    Vector3f point = transform.transformPosition(new Vector3f(source[0], source[1], source[2])).div(16.0f);
                    vertices[v * 8] = Float.floatToRawIntBits(point.x);
                    vertices[v * 8 + 1] = Float.floatToRawIntBits(point.y);
                    vertices[v * 8 + 2] = Float.floatToRawIntBits(point.z);
                    vertices[v * 8 + 3] = -1;
                    vertices[v * 8 + 4] = Float.floatToRawIntBits(sprite.getU(source[3]));
                    vertices[v * 8 + 5] = Float.floatToRawIntBits(sprite.getV(source[4]));
                    vertices[v * 8 + 7] = packed;
                }
                baked.add(new net.minecraft.client.renderer.block.model.BakedQuad(vertices, -1, net.minecraft.core.Direction.getNearest((float)normal.x, (float)normal.y, (float)normal.z), sprite, true));
            }
        }
        this.quads = List.copyOf(baked);
    }

    /**
     * The plain (non-bone) model underneath -- it carries the item-generated icon, which is what the
     * inventory and the wardrobe should draw (see {@code McsGuiIconMixin}).
     */
    public net.minecraft.client.resources.model.BakedModel base() {
        return this.base;
    }

    public List<net.minecraft.client.renderer.block.model.BakedQuad> getQuads(net.minecraft.world.level.block.state.BlockState state, net.minecraft.core.Direction side, net.minecraft.util.RandomSource random) {
        return side == null ? this.quads : List.of();
    }

    public boolean useAmbientOcclusion() {
        return false;
    }

    public boolean isGui3d() {
        return true;
    }

    public boolean usesBlockLight() {
        return this.base.usesBlockLight();
    }

    public boolean isCustomRenderer() {
        return false;
    }

    public net.minecraft.client.renderer.texture.TextureAtlasSprite getParticleIcon() {
        return this.base.getParticleIcon();
    }

    public net.minecraft.client.renderer.block.model.ItemTransforms getTransforms() {
        return this.base.getTransforms();
    }

    public net.minecraft.client.renderer.block.model.ItemOverrides getOverrides() {
        return this.base.getOverrides();
    }
}

