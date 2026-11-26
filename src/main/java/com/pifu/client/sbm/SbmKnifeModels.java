package com.pifu.client.sbm;

import com.github.mcmodderanchor.simplebedrockmodel.v1.client.bedrock.BedrockModelUtil;
import com.github.mcmodderanchor.simplebedrockmodel.v1.client.model.HandedBedrockModel;
import com.github.mcmodderanchor.simplebedrockmodel.v1.client.model.TransformScale;
import com.github.mcmodderanchor.simplebedrockmodel.v1.common.resource.pojo.BedrockModelPOJO;
import com.google.gson.Gson;
import com.pifu.client.tacz.PifuTaczSkins;
import java.io.BufferedReader;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import net.fabricmc.fabric.api.client.event.lifecycle.v1.ClientTickEvents;
import net.minecraft.client.Minecraft;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.Resource;
import net.minecraft.world.item.ItemStack;

/**
 * 走 SimpleBedrockModel（SBM）官方链路的 MCS2 刀皮肤。
 *
 * <p>数据是包里<b>原样的 bedrock geometry</b>（{@code assets/pifu/bedrock/geo/<geo>.json}），
 * 不做任何坐标换算 —— 皮肤在模型里的握持位置由 geo 自带的骨骼
 * （{@code thirdperson_hand} / {@code idle_view} / {@code fixed} / {@code ground}）决定，
 * 这正是 TaCZ 的做法（{@code GunItemRenderer#applyPositioningNodeTransform}、
 * {@code FirstPersonRenderGunEvent#getPositioningNodeInverse}）。</p>
 *
 * <p>两个必须踩准的点：</p>
 * <ul>
 *   <li>解析<b>必须</b>用 {@link BedrockModelUtil#GSON}：MCS2 的 cube 用的是 per-face UV
 *       （{@code "uv": {"north": {...}}}），裸 {@code new Gson()} 会按 {@code float[]} 读而抛
 *       {@code Expected BEGIN_ARRAY but was BEGIN_OBJECT}，整个 geo 报废 → 渲染时 model 为 null → 什么都不画。</li>
 *   <li>第一人称<b>不能</b>靠 SBM 的 {@code firstperson_hand} 骨：MCS2 的 5 个 geo 都没有这根骨
 *       （只有 {@code views → idle_view/iron_view}），SBM 找不到就只乘缩放、零位移 → 刀画在相机原点上。
 *       第一人称要走 {@link SbmKnifeGeoRenderer} 里 TaCZ 那条 {@code idle_view} 反解。</li>
 * </ul>
 */
public final class SbmKnifeModels {
    /**
     * 走 SBM 链路的皮肤清单，来自 {@code config/pifu.json} 的 {@code sbmKnifeSkins}。
     *
     * <p>2026-11-07 起改成<b>配置驱动</b>：默认空 = 全部走作者渲染器（带动作）；把
     * {@code "sbmKnifeSkins": ["pifu_mcs_e7m5v3d"]} 写进配置再用 SBM 那一路做位置对照，
     * 不用重新构建。</p>
     */
    /**
     * 这个整合包里到底装没装 SimpleBedrockModel。
     *
     * <p><b>为什么必须挡在最前面</b>：{@code McsKnifeModels} 的烘焙回调对每把刀都会调
     * {@link #isSbm(String)} —— 只要这里放行，调用方就会走进 SBM 分支，从而加载
     * {@code BedrockModelUtil} / {@code HandedBedrockModel} 这些类。整合包里没有 SBM 时
     * 那就是 {@code NoClassDefFoundError}，它会在<b>模型烘焙的 CompletableFuture 里</b>抛出，
     * 结果不是"少画一把刀"，而是原版整段
     * {@code Caught error loading resourcepacks, removing all selected resourcepacks}：
     * 客户端把资源包全部卸掉再重载一次，SRE 的加载界面就永远停在 96%（2026-11-07 实机就是这个症状）。</p>
     */
    private static final boolean SBM_PRESENT =
            net.fabricmc.loader.api.FabricLoader.getInstance().isModLoaded("simplebedrockmodel");

    public static boolean isAvailable() {
        return SBM_PRESENT;
    }

    public static boolean isSbm(String id) {
        return SBM_PRESENT && id != null && com.pifu.Config.sbmKnifeSkins.contains(id);
    }

    /**
     * 解析器必须用 SBM 的 {@link BedrockModelUtil#GSON}（带 {@code CubesItem.Deserializer}，
     * 也就是 per-face UV 的正解）。这里做成懒加载而不是静态字段：类初始化时不能碰 SBM 的类。
     */
    private static Gson gson;

    private static Gson gson() {
        if (gson == null) {
            gson = BedrockModelUtil.GSON;
        }
        return gson;
    }

    private static final Map<String, HandedBedrockModel> MODELS = new HashMap<>();
    private static final Map<String, String> GEO_OF_SKIN = new HashMap<>();
    private static boolean manifestLoaded;
    private static boolean manifestWarned;

    private SbmKnifeModels() {
    }

    /** 皮肤 id（pifu_mcs_xxx）→ bedrock geo id，来自 assets/pifu/bedrock/skins.json。 */
    public static void register() {
        ensureManifest();
        ClientTickEvents.END_CLIENT_TICK.register(client -> ensureManifest());
    }

    /** 资源管理器在客户端入口点执行时还不存在，所以清单是懒加载 + 每 tick 重试。 */
    public static void ensureManifest() {
        if (manifestLoaded) {
            return;
        }
        Minecraft mc = Minecraft.getInstance();
        if (mc == null || mc.getResourceManager() == null) {
            return;
        }
        try {
            ResourceLocation manifest = ResourceLocation.fromNamespaceAndPath("pifu", "bedrock/skins.json");
            Optional<Resource> res = mc.getResourceManager().getResource(manifest);
            if (res.isEmpty()) {
                if (!manifestWarned) {
                    manifestWarned = true;
                    System.out.println("[pifu] sbm: skins.json missing");
                }
                manifestLoaded = true;
                return;
            }
            try (BufferedReader reader = res.get().openAsReader()) {
                SbmManifest parsed = gson().fromJson(reader, SbmManifest.class);
                if (parsed != null && parsed.skins != null) {
                    for (SbmManifest.Entry entry : parsed.skins) {
                        if (entry.id != null && entry.geo != null) {
                            GEO_OF_SKIN.put(entry.id, entry.geo);
                        }
                    }
                }
            }
            manifestLoaded = true;
            System.out.println("[pifu] sbm: manifest skins=" + GEO_OF_SKIN.size());
        } catch (Exception e) {
            System.out.println("[pifu] sbm: manifest retry failed " + e);
        }
    }

    /** 这一叠物品是不是"由 SBM 链路接管"的皮肤。 */
    public static boolean isSbmStack(ItemStack stack) {
        return sbmId(stack) != null;
    }

    /** 皮肤 id，但只在它属于配置里的 {@code sbmKnifeSkins} 时返回。 */
    public static String sbmId(ItemStack stack) {
        String id = PifuTaczSkins.id(stack);
        if (!isSbm(id)) {
            return null;
        }
        return id;
    }

    public static HandedBedrockModel modelFor(ItemStack stack) {
        String skin = sbmId(stack);
        if (skin == null) {
            return null;
        }
        ensureManifest();
        String geo = GEO_OF_SKIN.get(skin);
        if (geo == null) {
            return null;
        }
        return MODELS.computeIfAbsent(geo, SbmKnifeModels::load);
    }

    private static HandedBedrockModel load(String geo) {
        try {
            ResourceLocation loc = ResourceLocation.fromNamespaceAndPath("pifu", "bedrock/geo/" + geo + ".json");
            Optional<Resource> res = Minecraft.getInstance().getResourceManager().getResource(loc);
            if (res.isEmpty()) {
                System.out.println("[pifu] sbm: geo missing " + geo);
                return null;
            }
            BedrockModelPOJO pojo;
            try (BufferedReader reader = res.get().openAsReader()) {
                pojo = gson().fromJson(reader, BedrockModelPOJO.class);
            }
            HandedBedrockModel model = new HandedBedrockModel(pojo, new TransformScale());
            System.out.println("[pifu] sbm: loaded geo " + geo + " bones=" + model.getBoneMap().size());
            return model;
        } catch (Throwable e) {
            // 连 NoClassDefFoundError 一起吞掉：这条链路绝不能把异常抛进模型烘焙的 future。
            System.out.println("[pifu] sbm: geo error " + geo + " -> " + e);
            return null;
        }
    }

    public static ResourceLocation textureOf(ItemStack stack) {
        String skin = sbmId(stack);
        if (skin == null) {
            return null;
        }
        return ResourceLocation.fromNamespaceAndPath("starrailexpress", "textures/item/skins/knife/" + skin + ".png");
    }

    public static ResourceLocation iconOf(ItemStack stack) {
        String skin = sbmId(stack);
        if (skin == null) {
            return null;
        }
        return ResourceLocation.fromNamespaceAndPath("starrailexpress", "textures/item/skins/knife/" + skin + "_icon.png");
    }

    /** assets/pifu/bedrock/skins.json 的最小视图。 */
    private static final class SbmManifest {
        List<Entry> skins;

        private static final class Entry {
            String id;
            String geo;
        }
    }
}
