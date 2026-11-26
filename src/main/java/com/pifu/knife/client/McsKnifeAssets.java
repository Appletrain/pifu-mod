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
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import net.minecraft.client.Minecraft;
import net.minecraft.client.renderer.block.model.ItemTransform;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.util.RandomSource;
import net.minecraft.world.item.ItemDisplayContext;
import net.minecraft.world.item.ItemStack;
import org.joml.Vector3f;

/**
 * MCS2 刀皮资源（作者 放弃思考の乔孙 的 mcs2knifepack）的客户端加载与缓存。
 *
 * <p>全部数据取自包内原值：geo 与作者原始文件 SHA256 一致，display 卡片逐字节复制，
 * 这里只做读取，不改任何数值。</p>
 */
public final class McsKnifeAssets {
    /**
     * tacz 类刀皮的物品条目前缀（物品条目形如 {@code knife/<id>}）：
     * <ul>
     *   <li>{@code knife/pifu_mcs_} —— MCS2 刀包（作者 放弃思考の乔孙）；</li>
     *   <li>{@code knife/pifu_df_} —— DeltaForce Melee Pack（私用，见 {@code skins_df.json}）；</li>
     *   <li>{@code bat/pifu_hs_} —— FMIC 包的重刀「掠颅者」（作者 SF-2403，见 {@code skins_hs.json}）。</li>
     * </ul>
     */
    public static final List<String> ENTRY_PREFIXES =
            List.of("knife/pifu_mcs_", "knife/pifu_df_", "bat/pifu_hs_", "bat/pifu_df_",
                    "revolver/pifu_yzm", "revolver/pifu_mcs_");


    private static final Gson GSON = new GsonBuilder()
            .registerTypeAdapter(CubesItem.class, new CubesItem.Deserializer())
            .registerTypeAdapter(AnimationKeyframes.class, new AnimationKeyframesSerializer())
            .registerTypeAdapter(SoundEffectKeyframes.class, new SoundEffectKeyframesSerializer())
            .create();

    private static final Map<String, Entry> CACHE = new HashMap<>();
    private static final Set<String> FAILED = new HashSet<>();

    /** geo+anim 的组合缓存：14 把刀只映射到 5 个 geo，模型不必各建一份。 */
    private static final Map<String, Loaded> LOADED = new HashMap<>();

    private static Map<String, String> geoBySkin;
    private static Map<String, String> animBySkin;
    private static Map<String, String> displayBySkin;
    /** 皮肤类型（knife / bat …），决定贴图目录。 */
    private static Map<String, String> typeBySkin;
    private static Map<String, String> modeBySkin;
    /** 枪皮自带的准星贴图（HUD 用）；只有 revolver 这类枪皮才有。 */
    private static Map<String, String> reticleBySkin;
    private static boolean manifestFailed;

    /** 皮肤清单：MCS2 刀包 + DeltaForce 刀包 + FMIC 重刀（后两份可缺，缺了就跳过）。 */
    private static final List<String> MANIFESTS =
            List.of("pifu:bedrock/skins.json", "pifu:bedrock/skins_df.json", "pifu:bedrock/skins_hs.json");

    private McsKnifeAssets() {
    }

    /** 物品是不是 tacz 类刀皮；是则返回皮肤 id，否则 null。 */
    public static String skinIdOf(ItemStack stack) {
        if (stack == null || stack.isEmpty()) {
            return null;
        }
        String entry = SkinItems.entryOf(stack);
        if (entry == null) {
            return null;
        }
        for (String prefix : ENTRY_PREFIXES) {
            if (entry.startsWith(prefix)) {
                // 条目形如 "<type>/<id>"，前缀里已经带了 type/，去掉它即可（不再写死 knife/）。
                return entry.substring(prefix.indexOf('/') + 1);
            }
        }
        return null;
    }

    /** 取（必要时加载）某个皮肤的模型资源；失败返回 null 并只记录一次日志。 */
    public static Entry entryOf(ItemStack stack) {
        String id = skinIdOf(stack);
        if (id == null) {
            return null;
        }
        Entry cached = CACHE.get(id);
        if (cached != null) {
            return cached;
        }
        if (FAILED.contains(id)) {
            return null;
        }
        loadManifest();
        if (manifestFailed || geoBySkin == null) {
            FAILED.add(id);
            return null;
        }
        String geo = geoBySkin.get(id);
        if (geo == null) {
            FAILED.add(id);
            return null;
        }
        try {
            Entry entry = load(id, geo, animBySkin.get(id), displayBySkin.get(id),
                    typeBySkin == null ? null : typeBySkin.get(id),
                    modeBySkin == null ? null : modeBySkin.get(id),
                    reticleBySkin == null ? null : reticleBySkin.get(id));
            CACHE.put(id, entry);
            KnifeLog.LOGGER.info("mcs knife loaded: {} (geo {}, anim {}, clips {})",
                    id, geo, animBySkin.get(id), entry.clipNames());
            return entry;
        } catch (Throwable throwable) {
            FAILED.add(id);
            KnifeLog.LOGGER.error("mcs knife load failed: {} (geo {}, anim {})",
                    id, geo, animBySkin.get(id), throwable);
            return null;
        }
    }

    private static void loadManifest() {
        if (geoBySkin != null || manifestFailed) {
            return;
        }
        try {
            Map<String, String> geo = new HashMap<>();
            Map<String, String> anim = new HashMap<>();
            Map<String, String> display = new HashMap<>();
            Map<String, String> type = new HashMap<>();
            Map<String, String> mode = new HashMap<>();
            Map<String, String> reticle = new HashMap<>();
            Set<ResourceLocation> manifests = new java.util.LinkedHashSet<>();
            for (String manifest : MANIFESTS) {
                manifests.add(ResourceLocation.parse(manifest));
            }
            // 皮肤包（第三方模组提供的私有刀包）会把自己的清单放在 pifu:bedrock/skins*.json，
            // 这里自动发现，避免以后每加一个包都要改这份硬编码列表。
            try {
                manifests.addAll(Minecraft.getInstance().getResourceManager()
                        .listResources("bedrock", id -> id.getPath().startsWith("bedrock/skins")
                                && id.getPath().endsWith(".json"))
                        .keySet());
            } catch (Throwable discoverFailed) {
                KnifeLog.LOGGER.warn("mcs knife manifest discovery skipped: {}", discoverFailed.toString());
            }
            for (ResourceLocation manifest : manifests) {
                var resource = Minecraft.getInstance().getResourceManager().getResource(manifest);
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
                    if (skin.has("geo")) {
                        geo.put(id, skin.get("geo").getAsString());
                    }
                    if (skin.has("anim")) {
                        anim.put(id, skin.get("anim").getAsString());
                    }
                    if (skin.has("display")) {
                        display.put(id, skin.get("display").getAsString());
                    }
                    if (skin.has("type")) {
                        type.put(id, skin.get("type").getAsString());
                    }
                    if (skin.has("thirdPerson")) {
                        mode.put(id, skin.get("thirdPerson").getAsString());
                    }
                    if (skin.has("reticle")) {
                        reticle.put(id, skin.get("reticle").getAsString());
                    }
                }
            }
            geoBySkin = geo;
            animBySkin = anim;
            displayBySkin = display;
            typeBySkin = type;
            modeBySkin = mode;
            reticleBySkin = reticle;
            KnifeLog.LOGGER.info("mcs knife manifest: {} skins", geo.size());
        } catch (Throwable throwable) {
            manifestFailed = true;
            KnifeLog.LOGGER.error("mcs knife manifest load failed", throwable);
        }
    }

    private static Entry load(String id, String geo, String anim, String display, String type, String mode,
            String reticle) throws Exception {
        String shortId = id.startsWith("pifu_mcs_") ? id.substring("pifu_mcs_".length())
                : id.startsWith("pifu_df_") ? id.substring("pifu_df_".length())
                : id.startsWith("pifu_hs_") ? id.substring("pifu_hs_".length()) : id;

        String cacheKey = geo + "|" + anim;
        Loaded loaded = LOADED.get(cacheKey);
        if (loaded == null) {
            BedrockModelPOJO pojo;
            try (Reader reader = open(ResourceLocation.parse("pifu:bedrock/geo/" + geo + ".json"))) {
                pojo = GSON.fromJson(reader, BedrockModelPOJO.class);
            }
            if (pojo == null) {
                throw new IllegalStateException("empty geo " + geo);
            }
            McsKnifeModel model = new McsKnifeModel(pojo);

            Map<String, ObjectAnimation> clips = new HashMap<>();
            if (anim != null) {
                BedrockAnimationFile file;
                try (Reader reader = open(ResourceLocation.parse("pifu:bedrock/anim/" + anim + ".animation.json"))) {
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
            LOADED.put(cacheKey, loaded);
        }

        Map<ItemDisplayContext, Transform> transforms = new HashMap<>();
        Map<ItemDisplayContext, Vector3f> taczScale = new HashMap<>();
        Vector3f displayOffset = null;
        String kind = type == null ? "knife" : type;
        String displayPath = display != null ? display : shortId;
        try (Reader reader = open(ResourceLocation.parse("pifu:bedrock/display/" + displayPath + ".json"))) {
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
            // TaCZ 枪格式的卡用的是 transform（单数）→ scale{thirdperson,ground,fixed}。
            // 这类皮肤没有 transforms，第三人称要走 thirdperson_hand 节点 + 这个缩放。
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
            // TaCZ 枪格式的卡片只有 transform（单数，scale 而已），没有 transforms。<br>
            // 但我们的物品模型自己带 display（原版会用的那份），所以第三人称回落到它 ——
            // 这样球棒和其它皮肤走同一条链，位置也直接由物品模型的 display 决定。
            readItemModelDisplay(kind, id, transforms);
        }

        // 2026-11-26 服主批准：tacz 皮的 3D 贴图移出 textures/item/ —— 原版 blocks 图集按目录扫描
        // （assets/*/textures/item/** 全收），放在那里会白白多占一份图集显存；改放 pifu3d/ 只由
        // entityCutout 独立加载。老路径保留兜底，第三方皮肤包（pifu-df-pack 等）仍放原处也能用。
        ResourceLocation texture = ResourceLocation.parse(
                "starrailexpress:textures/pifu3d/skins/" + kind + "/" + id + ".png");
        if (Minecraft.getInstance().getResourceManager().getResource(texture).isEmpty()) {
            texture = ResourceLocation.parse("starrailexpress:textures/item/skins/" + kind + "/" + id + ".png");
        }
        return new Entry(id, loaded.model(), transforms, taczScale, displayOffset, texture, loaded.clips(), mode,
                kind, reticle == null ? null : ResourceLocation.parse(reticle));
    }

    /**
     * 从本模组物品模型的 {@code display} 里读各槽位（原版就是这么读的）。
     * 只在 display 卡没有 {@code transforms} 时作为回落，目的是让"枪格式"的皮肤
     * 也能用物品模型自己的 display 调第三人称位置。
     */
    private static void readItemModelDisplay(String kind, String id, Map<ItemDisplayContext, Transform> out) {
        ResourceLocation location =
                ResourceLocation.parse("starrailexpress:models/item/skins/" + kind + "/" + id + ".json");
        try (Reader reader = open(location)) {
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

    private record Loaded(McsKnifeModel model, Map<String, ObjectAnimation> clips) {
    }

    private static JsonObject readJson(ResourceLocation location) throws Exception {
        try (Reader reader = open(location)) {
            return JsonParser.parseReader(reader).getAsJsonObject();
        }
    }

    private static Reader open(ResourceLocation location) throws Exception {
        return Minecraft.getInstance().getResourceManager().getResourceOrThrow(location).openAsReader();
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

    /** 一把刀的全部客户端资源。 */
    public static final class Entry {
        private final String id;
        private final McsKnifeModel model;
        private final Map<ItemDisplayContext, Transform> transforms;
        private final Map<ItemDisplayContext, Vector3f> taczScale;
        private final Vector3f displayOffset;
        private final ResourceLocation texture;
        private final Map<String, ObjectAnimation> clips;
        /** 清单里的 {@code thirdPerson} 覆盖值：{@code "node"} 走节点链，{@code "display"} 走 LR 链，null = 按 transforms 自动判定。 */
        private final String thirdPersonMode;
        /** 皮肤类别（{@code knife} / {@code bat} / …），决定动作触发规则。 */
        private final String type;
        /** 枪皮的准星贴图（清单里的 {@code reticle}）；没写就是 null，用原版准星。 */
        private final ResourceLocation reticle;

        private Entry(String id, McsKnifeModel model, Map<ItemDisplayContext, Transform> transforms,
                Map<ItemDisplayContext, Vector3f> taczScale, Vector3f displayOffset, ResourceLocation texture,
                Map<String, ObjectAnimation> clips, String thirdPersonMode, String type, ResourceLocation reticle) {
            this.type = type;
            this.id = id;
            this.model = model;
            this.transforms = transforms;
            this.taczScale = taczScale;
            this.displayOffset = displayOffset;
            this.texture = texture;
            this.clips = clips;
            this.thirdPersonMode = thirdPersonMode;
            this.reticle = reticle;
        }

        /** 枪皮自带的准星贴图；null 表示这把枪用原版准星。 */
        public ResourceLocation reticle() {
            return this.reticle;
        }

        /** 卡片里有没有 LR 那套 {@code transforms}（复数）；没有就是 TaCZ 枪格式，走节点定位。 */
        public boolean hasItemTransforms() {
            return !this.transforms.isEmpty();
        }

        /**
         * 清单里显式指定 {@code "thirdPerson": "node"} 时强制走节点链。
         *
         * <p>为什么需要这个覆盖：`hasItemTransforms()` 在卡片没有 `transforms` 时会回落到物品模型自己的
         * `display`（{@code readItemModelDisplay}），于是"本来没有作者位置"的皮肤也会被判定成"有"。
         * {@code pifu_hs_sabre}（heavy_sabre，枪卡）就属于这种，必须按节点摆。</p>
         */
        public boolean thirdPersonNode() {
            return "node".equalsIgnoreCase(this.thirdPersonMode);
        }

        /** 皮肤类别（清单里的 {@code type}）：{@code knife} / {@code bat} / … */
        public String type() {
            return this.type;
        }

        /** 球棒类：原版球棒只有左键攻击，所以右键/蓄力一律不放动作。 */
        public boolean isBat() {
            return "bat".equalsIgnoreCase(this.type);
        }

        /** TaCZ 枪格式卡片的 {@code transform.scale}；缺省按 TaCZ 默认（第三人称/地面 0.6、固定 1.2）。 */
        public Vector3f taczScale(ItemDisplayContext context) {
            Vector3f scale = this.taczScale.get(context);
            if (scale != null) {
                return scale;
            }
            return context == ItemDisplayContext.FIXED ? new Vector3f(1.2f, 1.2f, 1.2f)
                    : new Vector3f(0.6f, 0.6f, 0.6f);
        }

        public String id() {
            return this.id;
        }

        public McsKnifeModel model() {
            return this.model;
        }

        /** 包里可选的 {@code display_offset}（模型单位，1/16 格）；没有则为 null。 */
        public Vector3f displayOffset() {
            return this.displayOffset;
        }

        /**
         * 把包里 {@code transforms.<槽名>} 转成原版 {@link ItemTransform}，交给
         * {@link McsKnifeRenderer#applyWorldPose} 用（LR Tactical 的第三人称就是这么套的）。
         * 缺这个槽时返回 null —— 调用方就只做"抬到手持原点 + 绕 Z 180°"。
         */
        public ItemTransform itemTransform(ItemDisplayContext context) {
            Transform transform = this.transforms.get(context);
            if (transform == null) {
                return null;
            }
            // 原版 ItemTransform 的坐标系：translation 存的是**格**（JSON 里的 1/16 格要乘 0.0625），
            // 并且反序列化时会各自 clamp（translation ±5 格、scale ±4 倍）。这里照样做，
            // 才能和 LR Tactical / 原版物品模型读到的是同一个值。
            Vector3f translation = new Vector3f(transform.translation()).mul(0.0625f);
            translation.set(Mth.clamp(translation.x, -5.0f, 5.0f), Mth.clamp(translation.y, -5.0f, 5.0f),
                    Mth.clamp(translation.z, -5.0f, 5.0f));
            Vector3f scale = new Vector3f(transform.scale());
            scale.set(Mth.clamp(scale.x, -4.0f, 4.0f), Mth.clamp(scale.y, -4.0f, 4.0f),
                    Mth.clamp(scale.z, -4.0f, 4.0f));
            return new ItemTransform(new Vector3f(transform.rotation()), translation, scale);
        }

        public ResourceLocation texture() {
            return this.texture;
        }

        public ObjectAnimation clip(String name) {
            return this.clips.get(name);
        }

        /**
         * 按"形态"取 clip。带双形态的皮肤（目前是 DF 包的 {@code annihil}）把每段动画都存了两份：
         * {@code <name>} 与 {@code <name>_angel}，而"显不显示"是写在骨骼 scale 里的
         * （{@code devil} / {@code angel} 两根，一 1 一 0），所以只要换用 {@code _angel} 那套 clip，
         * 天使形态自己就会露出来 —— 不需要额外的网格/分组开关。
         */
        public ObjectAnimation clipForm(String name, boolean angel) {
            if (angel) {
                ObjectAnimation clip = this.clips.get(name + "_angel");
                if (clip != null) {
                    return clip;
                }
            }
            return this.clips.get(name);
        }

        /** 该皮肤是否带天使形态（包里存在 {@code static_idle_angel}）。 */
        public boolean hasAngelForm() {
            return this.clips.containsKey("static_idle_angel");
        }

        public List<String> clipNames() {
            List<String> names = new ArrayList<>(this.clips.keySet());
            names.sort(null);
            return names;
        }

        /**
         * 切刀动作的 clip 名。作者每个皮肤包用的 lua 状态机并不统一（见包内 {@code scripts/*.lua}）：
         * <ul>
         *   <li>{@code w3g6z9p}（l4r8f3q 用）：{@code draw}</li>
         *   <li>{@code w2g7e5}（h6n8l3）、{@code m8b4k7e}（n7x1d6v）：{@code draw1}</li>
         *   <li>{@code c2h5j8y}（5t9m2k）：{@code math.random() < 0.6} 取 {@code uvlx}，否则 {@code qtek}</li>
         * </ul>
         * 所以不能写死 {@code "draw"} —— 只按包里<b>真实存在</b>的名字挑，名字本身一个都不改。
         */
        public ObjectAnimation clipDraw(RandomSource random, boolean angel) {
            if (this.clips.containsKey("uvlx") && this.clips.containsKey("qtek")) {
                return this.clipForm(random.nextFloat() < 0.6f ? "uvlx" : "qtek", angel);
            }
            // DF 包：draw 与 draw_1 各一段，作者 lua 是 math.random(0,1) 二选一 → 这里等概率随机。
            List<ObjectAnimation> variants = this.clipVariants("draw", angel);
            if (!variants.isEmpty()) {
                return variants.get(random.nextInt(variants.size()));
            }
            return null;
        }

        /**
         * 收集"同一段动作的多个变体"：{@code base}、{@code base_1}…{@code base_3}，以及去掉下划线的写法
         * （DF 写 {@code draw} / {@code draw_1}，MCS2 写 {@code draw} / {@code draw1}）。
         * 只收包里<b>真实存在</b>的 clip，名字一个都不改、也不替作者编名字。
         */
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

        /**
         * 检视动作的 clip 名，同样来自作者的 lua：{@code inspect}（l4r8f3q）、{@code inspect1}
         * （h6n8l3 / n7x1d6v）、{@code math.random(1,3)} 取 {@code briv} / {@code dzoa} / {@code mkpe}
         * （5t9m2k）。
         */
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
            // DF 包：inspect 与 inspect_1 各一段（作者 lua 是 math.random(0,1)），MCS2 写 inspect/inspect1。
            // 以前这里按"inspect → inspect1 → inspect2"依次回退，导致只要有 inspect 就永远只播它。
            List<ObjectAnimation> clips = this.clipVariants("inspect", angel);
            if (!clips.isEmpty()) {
                return clips.get(random.nextInt(clips.size()));
            }
            return null;
        }

        /**
         * 左键挥砍用的 clip。MCS2 / DF 用 {@code melee_1} / {@code melee_2}（作者 lua 里 {@code attack_left}
         * 随机挑一段）；FMIC 的枪格式武器用 {@code attack_1} / {@code attack_2} / {@code attack_3}，
         * 服主 2026-11-09 定：这三段**依次轮播**（不是随机）。
         */
        public ObjectAnimation clipSwing(RandomSource random, boolean angel, int index) {
            List<String> attacks = new ArrayList<>(8);
            if (this.isBat()) {
                // 球棒类：包里可能给的是 melee_1..melee_N（BladeOfShadow 那批 6 段），
                // 也可能是 FMIC 枪格式的 attack_1/2/3（掠颅者）。两者都按"依次轮播"。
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
                // 球棒（FMIC 近战）：服主 2026-11-10 要"左键三段依次"，包里正好有 melee_1/2/3。
                for (String name : new String[] {"melee_1", "melee_2", "melee_3"}) {
                    if (this.clips.containsKey(name)) {
                        attacks.add(name);
                    }
                }
            }
            if (attacks.isEmpty() && this.id != null && this.id.startsWith("pifu_df_")) {
                // DeltaForce：作者 lua 的 attack_left 用 attack_index 在 melee_1 / melee_2 之间
                // **交替**（this.main_track_states.attack_index = (counter + 1) % 2），不是随机。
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

        /**
         * 右键松手那一记重击：只有作者包里真有 {@code melee_3} 的皮肤（MCS2 / DF）才有。
         * FMIC 这类枪格式武器（球棒）没有右键攻击 —— 服主 2026-11-09：{@code attack_1/2/3} 全部归左键。
         */
        public ObjectAnimation clipHeavy(boolean angel) {
            if (this.isBat()) {
                // 球棒没有右键攻击（服主 2026-11-11）：一律不出动作，避免右键松手时莫名其妙挥一下。
                return null;
            }
            return this.clipForm("melee_3", angel);
        }

        /** 该槽位的缩放；卡片里没有这个槽位时退回第三人称右手，再退回 1。 */
        public Vector3f scaleOf(ItemDisplayContext context) {
            Transform transform = this.transforms.get(context);
            if (transform == null) {
                transform = this.transforms.get(ItemDisplayContext.THIRD_PERSON_RIGHT_HAND);
            }
            if (transform == null) {
                return new Vector3f(1.0f, 1.0f, 1.0f);
            }
            return new Vector3f(transform.scale()[0], transform.scale()[1], transform.scale()[2]);
        }
    }
}
