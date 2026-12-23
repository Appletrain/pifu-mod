package com.pifu.knife.client;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.habitrain.lottery.api.skin.SkinItems;
import com.pifu.knife.KnifeLog;
import com.pifu.knife.api.client.animation.Animations;
import com.pifu.knife.api.client.animation.ObjectAnimation;
import com.pifu.knife.client.resource.pojo.animation.bedrock.AnimationKeyframes;
import com.pifu.knife.client.resource.pojo.animation.bedrock.BedrockAnimationFile;
import com.pifu.knife.client.resource.pojo.animation.bedrock.SoundEffectKeyframes;
import com.pifu.knife.client.resource.pojo.model.BedrockModelPOJO;
import com.pifu.knife.client.resource.pojo.model.CubesItem;
import com.pifu.knife.client.resource.serialize.AnimationKeyframesSerializer;
import com.pifu.knife.client.resource.serialize.SoundEffectKeyframesSerializer;
import java.io.Reader;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.CompletableFuture;
import java.util.concurrent.Executor;
import net.fabricmc.fabric.api.resource.IdentifiableResourceReloadListener;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.RenderType;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.util.profiling.ProfilerFiller;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;

/**
 * 骨骼驱动武器（MCS2 / DeltaForce / FMIC / YZM-64）的客户端资源加载与缓存：
 * <ul>
 *   <li>接入 {@link IdentifiableResourceReloadListener}，启动与 F3+T 重载期在后台 Worker 线程异步解析 geo/anim/display，
 *       彻底消除对局中首次掏刀或遇到持刀玩家时的渲染线程同步 I/O 卡顿；</li>
 *   <li>3D 贴图优先读取 {@code pifu:textures/bedrock/<kind>/<id>.png}（脱离全局方块图集，消除双重显存），
 *       不存在时自动回退 {@code starrailexpress:textures/item/skins/<kind>/<id>.png} 以兼容外部私有皮肤包；</li>
 *   <li>加载期预计算 {@link ItemTransform}、{@link RenderType} 与常量缩放向量，渲染热路径零分配。</li>
 * </ul>
 */
public final class McsKnifeAssets {
    public static final List<String> ENTRY_PREFIXES =
            List.of("knife/pifu_mcs_", "knife/pifu_df_", "bat/pifu_hs_", "bat/pifu_df_",
                    "revolver/pifu_yzm", "revolver/pifu_rsh12", "revolver/pifu_mcs_");

    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(CubesItem.class, new CubesItem.Deserializer())
            .registerTypeAdapter(AnimationKeyframes.class, new AnimationKeyframesSerializer())
            .registerTypeAdapter(SoundEffectKeyframes.class, new SoundEffectKeyframesSerializer())
            .create();

    private static final List<String> MANIFESTS =
            List.of("pifu:bedrock/skins.json", "pifu:bedrock/skins_df.json", "pifu:bedrock/skins_hs.json");

    private static final Vector3f SCALE_FIXED_DEFAULT = new Vector3f(1.2f, 1.2f, 1.2f);
    private static final Vector3f SCALE_WORLD_DEFAULT = new Vector3f(0.6f, 0.6f, 0.6f);
    private static final Vector3f SCALE_UNIT = new Vector3f(1.0f, 1.0f, 1.0f);

    /** 原子发布的完整资源快照；重载完成后由游戏线程无锁切换。 */
    private static volatile Snapshot current = Snapshot.EMPTY;

    private McsKnifeAssets() {
    }

    /** 注册异步资源重载监听器（在 {@code ClientSetup#onInitializeClient} 调用）。 */
    public static void registerReloadListener() {
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                new IdentifiableResourceReloadListener() {
                    @Override
                    public ResourceLocation getFabricId() {
                        return ResourceLocation.fromNamespaceAndPath("pifu", "bedrock_weapons");
                    }

                    @Override
                    public CompletableFuture<Void> reload(
                            PreparationBarrier barrier,
                            ResourceManager manager,
                            ProfilerFiller prepareProfiler,
                            ProfilerFiller applyProfiler,
                            Executor backgroundExecutor,
                            Executor gameExecutor) {
                        return CompletableFuture
                                .supplyAsync(() -> prepareSnapshot(manager), backgroundExecutor)
                                .thenCompose(barrier::wait)
                                .thenAcceptAsync(snapshot -> {
                                    current = snapshot;
                                    KnifeLog.LOGGER.info("mcs knife async preload ready: {} entries ({} rigs)",
                                            snapshot.entries.size(), snapshot.rigsLoaded);
                                }, gameExecutor);
                    }
                });
    }

    /** 物品是不是 tacz 类骨骼武器皮肤；是则返回皮肤 id，否则 null。 */
    public static String skinIdOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String entry = SkinItems.entryOf(stack);
        if (entry == null) {
            return null;
        }
        for (int i = 0, n = ENTRY_PREFIXES.size(); i < n; i++) {
            String prefix = ENTRY_PREFIXES.get(i);
            if (entry.startsWith(prefix)) {
                return entry.substring(prefix.indexOf('/') + 1);
            }
        }
        return null;
    }

    /** 取某个皮肤的模型资源（已在重载期异步预加载完成；仅极端回退时按需同步加载）。 */
    public static Entry entryOf(ItemStack stack) {
        String id = skinIdOf(stack);
        if (id == null) {
            return null;
        }
        Snapshot snap = current;
        Entry cached = snap.entries.get(id);
        if (cached != null) {
            return cached;
        }
        if (snap.ready) {
            return null;
        }
        // 兜底：若尚未完成初次重载就被调用，同步构建一次快照
        snap = prepareSnapshot(Minecraft.getInstance().getResourceManager());
        current = snap;
        return snap.entries.get(id);
    }

    private static Snapshot prepareSnapshot(ResourceManager manager) {
        Map<String, String> geoBySkin = new HashMap<>();
        Map<String, String> animBySkin = new HashMap<>();
        Map<String, String> displayBySkin = new HashMap<>();
        Map<String, String> typeBySkin = new HashMap<>();
        Map<String, String> modeBySkin = new HashMap<>();
        Map<String, String> reticleBySkin = new HashMap<>();

        try {
            Set<ResourceLocation> manifests = new LinkedHashSet<>();
            for (String manifest : MANIFESTS) {
                manifests.add(ResourceLocation.parse(manifest));
            }
            try {
                manifests.addAll(manager.listResources("bedrock",
                        id -> id.getPath().startsWith("bedrock/skins") && id.getPath().endsWith(".json")).keySet());
            } catch (Throwable discoverFailed) {
                KnifeLog.LOGGER.warn("mcs knife manifest discovery skipped: {}", discoverFailed.toString());
            }
            for (ResourceLocation manifest : manifests) {
                var resource = manager.getResource(manifest);
                if (resource.isEmpty()) {
                    continue;
                }
                JsonObject root;
                try (Reader reader = resource.get().openAsReader()) {
                    root = JsonParser.parseReader(reader).getAsJsonObject();
                }
                if (!root.has("skins")) {
                    continue;
                }
                for (var element : root.getAsJsonArray("skins")) {
                    JsonObject skin = element.getAsJsonObject();
                    String id = skin.get("id").getAsString();
                    if (skin.has("geo")) geoBySkin.put(id, skin.get("geo").getAsString());
                    if (skin.has("anim")) animBySkin.put(id, skin.get("anim").getAsString());
                    if (skin.has("display")) displayBySkin.put(id, skin.get("display").getAsString());
                    if (skin.has("type")) typeBySkin.put(id, skin.get("type").getAsString());
                    if (skin.has("thirdPerson")) modeBySkin.put(id, skin.get("thirdPerson").getAsString());
                    if (skin.has("reticle")) reticleBySkin.put(id, skin.get("reticle").getAsString());
                }
            }
        } catch (Throwable throwable) {
            KnifeLog.LOGGER.error("mcs knife manifest load failed", throwable);
            return new Snapshot(Map.of(), 0, true);
        }

        Map<String, Loaded> loadedRigs = new HashMap<>();
        Map<String, Entry> entries = new HashMap<>(geoBySkin.size() * 2);
        for (Map.Entry<String, String> skinEntry : geoBySkin.entrySet()) {
            String id = skinEntry.getKey();
            String geo = skinEntry.getValue();
            String anim = animBySkin.get(id);
            try {
                Entry loaded = loadEntry(manager, loadedRigs, id, geo, anim,
                        displayBySkin.get(id), typeBySkin.get(id), modeBySkin.get(id), reticleBySkin.get(id));
                entries.put(id, loaded);
            } catch (Throwable throwable) {
                KnifeLog.LOGGER.error("mcs knife load failed: {} (geo {}, anim {})", id, geo, anim, throwable);
            }
        }
        return new Snapshot(Map.copyOf(entries), loadedRigs.size(), true);
    }

    private static Entry loadEntry(ResourceManager manager, Map<String, Loaded> loadedRigs,
            String id, String geo, String anim, String display, String type, String mode, String reticle) throws Exception {
        String shortId = id.startsWith("pifu_mcs_") ? id.substring("pifu_mcs_".length())
                : id.startsWith("pifu_df_") ? id.substring("pifu_df_".length())
                : id.startsWith("pifu_hs_") ? id.substring("pifu_hs_".length()) : id;

        String cacheKey = geo + "|" + anim;
        Loaded loaded = loadedRigs.get(cacheKey);
        if (loaded == null) {
            BedrockModelPOJO pojo;
            try (Reader reader = open(manager, ResourceLocation.parse("pifu:bedrock/geo/" + geo + ".json"))) {
                pojo = GSON.fromJson(reader, BedrockModelPOJO.class);
            }
            if (pojo == null) {
                throw new IllegalStateException("empty geo " + geo);
            }
            McsKnifeModel model = new McsKnifeModel(pojo);

            Map<String, ObjectAnimation> clips = new HashMap<>();
            if (anim != null) {
                BedrockAnimationFile file;
                try (Reader reader = open(manager, ResourceLocation.parse("pifu:bedrock/anim/" + anim + ".animation.json"))) {
                    file = GSON.fromJson(reader, BedrockAnimationFile.class);
                }
                if (file != null) {
                    for (ObjectAnimation clip : Animations.createAnimationFromBedrock(file)) {
                        clip.applyAnimationListeners(model);
                        clips.put(clip.name, clip);
                    }
                }
            }
            loaded = new Loaded(model, clips);
            loadedRigs.put(cacheKey, loaded);
        }

        EnumMap<ItemDisplayContext, Transform> transforms = new EnumMap<>(ItemDisplayContext.class);
        EnumMap<ItemDisplayContext, Vector3f> taczScale = new EnumMap<>(ItemDisplayContext.class);
        Vector3f displayOffset = null;
        String kind = type == null ? "knife" : type;
        String displayPath = display != null ? display : shortId;
        try (Reader reader = open(manager, ResourceLocation.parse("pifu:bedrock/display/" + displayPath + ".json"))) {
            JsonObject card = JsonParser.parseReader(reader).getAsJsonObject();
            if (card.has("display_offset") && card.get("display_offset").isJsonArray()) {
                float[] offset = Transform.floats(card, "display_offset", 0.0f);
                displayOffset = new Vector3f(offset[0], offset[1], offset[2]);
            }
            if (card.has("transforms")) {
                JsonObject raw = card.getAsJsonObject("transforms");
                for (ItemDisplayContext context : ItemDisplayContext.values()) {
                    String key = context.getSerializedName();
                    if (raw.has(key) && raw.get(key).isJsonObject()) {
                        transforms.put(context, Transform.read(raw.getAsJsonObject(key)));
                    }
                }
            }
            if (card.has("transform") && card.get("transform").isJsonObject()) {
                JsonObject raw = card.getAsJsonObject("transform");
                if (raw.has("scale") && raw.get("scale").isJsonObject()) {
                    JsonObject scale = raw.getAsJsonObject("scale");
                    putScale(taczScale, ItemDisplayContext.THIRD_PERSON_RIGHT_HAND, scale, "thirdperson");
                    putScale(taczScale, ItemDisplayContext.THIRD_PERSON_LEFT_HAND, scale, "thirdperson");
                    putScale(taczScale, ItemDisplayContext.GROUND, scale, "ground");
                    putScale(taczScale, ItemDisplayContext.FIXED, scale, "fixed");
                }
            }
        }

        if (transforms.isEmpty()) {
            readItemModelDisplay(manager, kind, id, transforms);
        }

        // 优先加载已迁出全局方块图集的独立骨骼贴图；若缺失则回退旧路径，确保外部私有皮肤包（pifu_df_* 等）完全兼容。
        // 我们自己的打包位置（2026-11-26 P1 迁出图集）优先，其次对方约定的 pifu 目录，最后回退旧路径。
        ResourceLocation ownTex = ResourceLocation.fromNamespaceAndPath("starrailexpress",
                "textures/pifu3d/skins/" + kind + "/" + id + ".png");
        ResourceLocation bedrockTex = ResourceLocation.fromNamespaceAndPath("pifu",
                "textures/bedrock/" + kind + "/" + id + ".png");
        ResourceLocation texture;
        if (manager.getResource(ownTex).isPresent()) {
            texture = ownTex;
        } else if (manager.getResource(bedrockTex).isPresent()) {
            texture = bedrockTex;
        } else {
            texture = ResourceLocation.parse("starrailexpress:textures/item/skins/" + kind + "/" + id + ".png");
        }

        return new Entry(id, loaded.model(), transforms, taczScale, displayOffset, texture, loaded.clips(), mode,
                kind, reticle == null ? null : ResourceLocation.parse(reticle));
    }

    private static void readItemModelDisplay(ResourceManager manager, String kind, String id,
            Map<ItemDisplayContext, Transform> out) {
        ResourceLocation location =
                ResourceLocation.parse("starrailexpress:models/item/skins/" + kind + "/" + id + ".json");
        try (Reader reader = open(manager, location)) {
            JsonObject model = JsonParser.parseReader(reader).getAsJsonObject();
            if (!model.has("display") || !model.get("display").isJsonObject()) {
                return;
            }
            JsonObject display = model.getAsJsonObject("display");
            for (ItemDisplayContext context : ItemDisplayContext.values()) {
                String key = context.getSerializedName();
                if (display.has(key) && display.get(key).isJsonObject()) {
                    out.put(context, Transform.read(display.getAsJsonObject(key)));
                }
            }
        } catch (Exception e) {
            KnifeLog.LOGGER.warn("mcs knife: item model display unavailable for {} ({})", id, e.toString());
        }
    }

    private static void putScale(Map<ItemDisplayContext, Vector3f> out, ItemDisplayContext context,
            JsonObject scale, String key) {
        if (scale.has(key) && scale.get(key).isJsonArray()) {
            float[] value = Transform.floats(scale, key, 1.0f);
            out.put(context, new Vector3f(value[0], value[1], value[2]));
        }
    }

    private static Reader open(ResourceManager manager, ResourceLocation location) throws Exception {
        return manager.getResourceOrThrow(location).openAsReader();
    }

    private record Loaded(McsKnifeModel model, Map<String, ObjectAnimation> clips) {
    }

    private static final class Snapshot {
        static final Snapshot EMPTY = new Snapshot(Map.of(), 0, false);
        final Map<String, Entry> entries;
        final int rigsLoaded;
        final boolean ready;

        Snapshot(Map<String, Entry> entries, int rigsLoaded, boolean ready) {
            this.entries = entries;
            this.rigsLoaded = rigsLoaded;
            this.ready = ready;
        }
    }

    /** display 卡片里的单个槽位（原值，不做任何换算）。 */
    public record Transform(float[] rotation, float[] translation, float[] scale) {
        static Transform read(JsonObject json) {
            return new Transform(
                    floats(json, "rotation", 0.0f),
                    floats(json, "translation", 0.0f),
                    floats(json, "scale", 1.0f));
        }

        private static float[] floats(JsonObject json, String key, float fallback) {
            float[] out = new float[] {fallback, fallback, fallback};
            if (json.has(key) && json.get(key).isJsonArray()) {
                var array = json.getAsJsonArray(key);
                for (int i = 0; i < Math.min(3, array.size()); i++) {
                    out[i] = array.get(i).getAsFloat();
                }
            }
            return out;
        }
    }

    /** 一把骨骼武器的全部客户端资源（预烘焙 Transform/Scale 常量，渲染热路径零分配）。 */
    public static final class Entry {
        private final String id;
        private final McsKnifeModel model;
        private final EnumMap<ItemDisplayContext, ItemTransform> bakedTransforms;
        private final EnumMap<ItemDisplayContext, Vector3f> bakedScales;
        private final EnumMap<ItemDisplayContext, Vector3f> taczScale;
        private final Vector3f displayOffset;
        private final ResourceLocation texture;
        private RenderType cachedRenderType;
        private final Map<String, ObjectAnimation> clips;
        private final String thirdPersonMode;
        private final String type;
        private final ResourceLocation reticle;

        private Entry(String id, McsKnifeModel model, EnumMap<ItemDisplayContext, Transform> transforms,
                EnumMap<ItemDisplayContext, Vector3f> taczScale, Vector3f displayOffset, ResourceLocation texture,
                Map<String, ObjectAnimation> clips, String thirdPersonMode, String type, ResourceLocation reticle) {
            this.type = type;
            this.id = id;
            this.model = model;
            this.bakedTransforms = new EnumMap<>(ItemDisplayContext.class);
            this.bakedScales = new EnumMap<>(ItemDisplayContext.class);
            for (Map.Entry<ItemDisplayContext, Transform> e : transforms.entrySet()) {
                Transform tr = e.getValue();
                Vector3f translation = new Vector3f(tr.translation()).mul(0.0625f);
                translation.set(Mth.clamp(translation.x, -5.0f, 5.0f), Mth.clamp(translation.y, -5.0f, 5.0f),
                        Mth.clamp(translation.z, -5.0f, 5.0f));
                Vector3f scale = new Vector3f(tr.scale());
                scale.set(Mth.clamp(scale.x, -4.0f, 4.0f), Mth.clamp(scale.y, -4.0f, 4.0f),
                        Mth.clamp(scale.z, -4.0f, 4.0f));
                this.bakedTransforms.put(e.getKey(), new ItemTransform(new Vector3f(tr.rotation()), translation, scale));
                this.bakedScales.put(e.getKey(), new Vector3f(tr.scale()[0], tr.scale()[1], tr.scale()[2]));
            }
            this.taczScale = taczScale;
            this.displayOffset = displayOffset;
            this.texture = texture;
            this.clips = clips;
            this.thirdPersonMode = thirdPersonMode;
            this.reticle = reticle;
        }

        public ResourceLocation reticle() {
            return this.reticle;
        }

        public boolean hasItemTransforms() {
            return !this.bakedTransforms.isEmpty();
        }

        public boolean thirdPersonNode() {
            return "node".equalsIgnoreCase(this.thirdPersonMode);
        }

        public String type() {
            return this.type;
        }

        public boolean isBat() {
            return "bat".equalsIgnoreCase(this.type);
        }

        public Vector3f taczScale(ItemDisplayContext context) {
            Vector3f scale = this.taczScale.get(context);
            if (scale != null) {
                return scale;
            }
            return context == ItemDisplayContext.FIXED ? SCALE_FIXED_DEFAULT : SCALE_WORLD_DEFAULT;
        }

        public String id() {
            return this.id;
        }

        public McsKnifeModel model() {
            return this.model;
        }

        public Vector3f displayOffset() {
            return this.displayOffset;
        }

        public ItemTransform itemTransform(ItemDisplayContext context) {
            return this.bakedTransforms.get(context);
        }

        public ResourceLocation texture() {
            return this.texture;
        }

        public RenderType renderType() {
            RenderType rt = this.cachedRenderType;
            if (rt == null) {
                rt = RenderType.entityCutout(this.texture);
                this.cachedRenderType = rt;
            }
            return rt;
        }

        public ObjectAnimation clip(String name) {
            return this.clips.get(name);
        }

        public ObjectAnimation clipForm(String name, boolean angel) {
            if (angel) {
                ObjectAnimation clip = this.clips.get(name + "_angel");
                if (clip != null) {
                    return clip;
                }
            }
            return this.clips.get(name);
        }

        public boolean hasAngelForm() {
            return this.clips.containsKey("static_idle_angel");
        }

        public List<String> clipNames() {
            List<String> names = new ArrayList<>(this.clips.keySet());
            names.sort(null);
            return names;
        }

        public ObjectAnimation clipDraw(RandomSource random, boolean angel) {
            if (this.clips.containsKey("uvlx") && this.clips.containsKey("qtek")) {
                return this.clipForm(random.nextFloat() < 0.6f ? "uvlx" : "qtek", angel);
            }
            List<ObjectAnimation> variants = this.clipVariants("draw", angel);
            if (!variants.isEmpty()) {
                return variants.get(random.nextInt(variants.size()));
            }
            return null;
        }

        public List<ObjectAnimation> clipVariants(String base, boolean angel) {
            String compact = base.replace("_", "");
            String[] names = {base, base + "_1", base + "_2", base + "_3", compact, compact + "1", compact + "2", compact + "3"};
            List<ObjectAnimation> out = new ArrayList<>(4);
            for (String name : names) {
                ObjectAnimation clip = this.clipForm(name, angel);
                if (clip != null && !out.contains(clip)) {
                    out.add(clip);
                }
            }
            return out;
        }

        public ObjectAnimation clipInspect(RandomSource random, boolean angel) {
            List<String> variants = new ArrayList<>(3);
            for (String name : new String[] {"briv", "dzoa", "mkpe"}) {
                if (this.clips.containsKey(name)) {
                    variants.add(name);
                }
            }
            if (!variants.isEmpty()) {
                return this.clipForm(variants.get(random.nextInt(variants.size())), angel);
            }
            List<ObjectAnimation> clips = this.clipVariants("inspect", angel);
            if (!clips.isEmpty()) {
                return clips.get(random.nextInt(clips.size()));
            }
            return null;
        }

        public ObjectAnimation clipSwing(RandomSource random, boolean angel, int index) {
            List<String> attacks = new ArrayList<>(8);
            if (this.isBat()) {
                for (int i = 1; i <= 8; i++) {
                    String name = "melee_" + i;
                    if (this.clips.containsKey(name)) {
                        attacks.add(name);
                    }
                }
                if (attacks.isEmpty()) {
                    for (String name : new String[] {"attack_1", "attack_2", "attack_3"}) {
                        if (this.clips.containsKey(name)) {
                            attacks.add(name);
                        }
                    }
                }
                if (!attacks.isEmpty()) {
                    return this.clipForm(attacks.get(Math.floorMod(index, attacks.size())), angel);
                }
                return this.clipForm("melee_1", angel);
            }
            for (String name : new String[] {"attack_1", "attack_2", "attack_3"}) {
                if (this.clips.containsKey(name)) {
                    attacks.add(name);
                }
            }
            if (attacks.isEmpty() && this.id != null && this.id.startsWith("pifu_hs_")) {
                for (String name : new String[] {"melee_1", "melee_2", "melee_3"}) {
                    if (this.clips.containsKey(name)) {
                        attacks.add(name);
                    }
                }
            }
            if (attacks.isEmpty() && this.id != null && this.id.startsWith("pifu_df_")) {
                for (String name : new String[] {"melee_1", "melee_2"}) {
                    if (this.clips.containsKey(name)) {
                        attacks.add(name);
                    }
                }
            }
            if (!attacks.isEmpty()) {
                return this.clipForm(attacks.get(Math.floorMod(index, attacks.size())), angel);
            }
            ObjectAnimation first = this.clipForm("melee_1", angel);
            ObjectAnimation second = this.clipForm("melee_2", angel);
            if (first != null && second != null && random.nextBoolean()) {
                return second;
            }
            return first != null ? first : second;
        }

        public ObjectAnimation clipHeavy(boolean angel) {
            if (this.isBat()) {
                return null;
            }
            return this.clipForm("melee_3", angel);
        }

        public ObjectAnimation clipReload(boolean angel) {
            ObjectAnimation clip = this.clipForm("reload", angel);
            if (clip != null) {
                return clip;
            }
            clip = this.clipForm("reload_empty", angel);
            return clip != null ? clip : this.clipForm("reload_tactical", angel);
        }

        public Vector3f scaleOf(ItemDisplayContext context) {
            Vector3f s = this.bakedScales.get(context);
            if (s == null) {
                s = this.bakedScales.get(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
            }
            return s != null ? s : SCALE_UNIT;
        }
    }
}
