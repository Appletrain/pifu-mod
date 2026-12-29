package com.pifu.compat;

import com.habitrain.lottery.api.skin.HabiSkinApi;
import com.habitrain.lottery.api.skin.SkinDefinition;
import com.habitrain.lottery.api.skin.SkinEffects;
import com.habitrain.lottery.api.skin.SkinItems;
import com.habitrain.lottery.api.skin.SkinQuality;
import com.habitrain.lottery.api.skin.SkinRegistrar;
import com.pifu.Hats;
import com.pifu.common.hat.HatRarity;
import com.pifu.common.hat.HatRarityLoader;
import com.pifu.common.registry.ModResources;
import net.minecraft.resources.ResourceLocation;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.Set;
import java.util.function.Predicate;
import java.util.stream.Stream;

/**
 * 哈比列车抽奖补齐（habitrain_lottery）<b>皮肤 API v3</b> 的入口点实现：一份代码注册两类内容。
 *
 * <h2>注册了什么</h2>
 * <ol>
 *   <li><b>全部帽子</b>（{@code assets/hats/models/item/*.json}，349 顶）→ 类型 {@code hat}，
 *       模型 {@code hats:item/<id>}，品质取自 {@code data/hats/rarity/hat_rarity.json}。
 *       并逐顶 {@code SkinItems.bindItem}（把帽子物品登记成 hat 类型的底物）与
 *       {@code SkinEffects.restrictToItems}（把该皮肤限定在自己的那顶帽子上，
 *       否则装备任意一顶帽子会把背包里所有帽子刷成同款外观）。</li>
 *   <li><b>Efikt 投稿的武器皮肤</b>（{@code assets/starrailexpress/models/item/skins/<类型>/*.json}，
 *       刀/枪/棍/手雷 共 33 套，实际注册 32 套）→ 模型 {@code starrailexpress:item/skins/<类型>/<id>}。</li>
 * </ol>
 *
 * <h2>v2 → v3 的差异（为什么旧代码要改）</h2>
 * <ul>
 *   <li>v3 的 {@link SkinDefinition} 是 {@code (type, id, color, model, quality)}：奖池字段与
 *       {@code addToPool} / {@code includeInDefaultPools} 都被移除。本类本来就不声明奖池，
 *       所以只是把「颜色」升级成真正的 {@link SkinQuality}（否则 349 顶帽子在衣柜/仓库里
 *       全被当成白色）。</li>
 *   <li>v3 的模型默认命名空间是 {@code habitrain_lottery}，仓库里没有对应资源 → 必须显式
 *       {@code .model(命名空间, 路径)}，否则衣柜显示「缺失资源」并禁止装备。</li>
 *   <li>v3 的注册失败会<b>回滚整个 provider</b>（{@code SkinContentBootstrap} 捕获
 *       {@code Throwable} 后调 {@code removeProvider}）。因此这里逐个 try/catch：
 *       万一某顶帽子与别的皮肤包撞 id，只丢那一顶并打 ERROR，不让 349 顶一起消失。</li>
 * </ul>
 *
 * <h2>两端一致性（硬要求）</h2>
 * {@code registerSkins()} 在物理客户端与物理服务端各执行一次，宿主按 provider mod id 排序
 * 依次调用。所以这里只做声明式注册：不读世界、不读配置、不读玩家数据；
 * 名单只来自本模组自己的 jar，并且显式排序，保证两端注册顺序逐字节一致。
 *
 * <h2>资源来源</h2>
 * 目录一律通过 {@code FabricLoader.getModContainer("pifu").findPath(...)} 从<b>本模组自己的 jar</b>
 * 里解析，不走 classloader：武器皮肤的目录名 {@code assets/starrailexpress/...} 与哈比列车本体
 * 的官方皮肤同命名同路径，classpath 全扫会把官方那 320 条当成本包内容注册（旧工程踩过这个坑）。
 * 顺带也完全不需要自己开关 zipfs（Fabric 持有的那份实例不能关闭，这里一个都不碰）。
 */
public final class PifuSkinRegistrar implements SkinRegistrar {

    /** 本模组的 mod id。 */
    public static final String MOD_ID = "pifu";

    // ---------------------------------------------------------------- 帽子

    /** 帽子物品与模型的命名空间（沿用移植版的资源布局，一个字节都不用改）。 */
    public static final String HAT_NAMESPACE = "hats";
    /** 帽子模型目录（物品 id、皮肤 id、图标都取自这里的文件名）。 */
    public static final String HAT_MODELS_DIR = "assets/hats/models/item";
    /** 与 {@code HatItemRegistry} 完全一致的黑名单（这些 json 不是帽子）。 */
    public static final Set<String> HAT_BLACKLIST = Set.of("hatparent", "hatparent2", "simplehats_icon", "haticon", "skin_stub");

    // ------------------------------------------------------- 背部皮肤（官方 back）

    /**
     * 官方 {@code back}（背部皮肤）类型 —— 2026-10-07 适配主 mod 的背饰接口（1.1.51 起）。
     *
     * <h2>为什么不再自己画</h2>
     * 主 mod 1.1.51 把「背饰」做成了一等公民：衣柜新增「背部」分类、背面 3D 预览、
     * 装备状态随独立通道 {@code back_skin_v1} 同步给附近玩家、<b>不占胸甲槽</b>，
     * 渲染由 {@code client/render/BackSkinLayer} 负责（躯干局部坐标，跟随蹲下/游泳/身体朝向）。
     * 在那之前本模组用自己的一套（{@code hats:anchor=body} + 自建渲染层 + 2 个取消头部副本的 mixin）
     * 硬做同样的事 —— 那套是「第二套渲染机制」，与主 mod 冲突且难以维护。
     *
     * <h2>迁移边界</h2>
     * 这 8 顶的<b>模型与贴图</b>已按官方布局另存一份：
     * {@code assets/hats/models/item/skins/back/<id>.json}（{@code display.fixed} 由旧
     * {@code display.head} 精确换算而来，见 {@code 临时/_back_convert.py}）+ 同名贴图。
     * 注册时<b>仍用 {@code hats} 命名空间</b>（模型是我们的资源，不必借主 mod 的命名空间）。
     *
     * <p>底物物品不需要额外绑定：主 mod 对每种类型有回退（{@code back → minecraft:elytra}），
     * 衣柜图标由「底物 + 皮肤组件」生成，模型由主 mod 的独立皮肤渲染器替换。</p>
     */
    public static final String BACK_TYPE = "back";

    /** 迁移到官方 back 的背饰（模型里原本写着 {@code "hats:anchor": "body"} 的那些）。 */
    public static final Set<String> BACK_SKIN_IDS = Set.of(
            // 2026-10-07 首批（pifu_pod42 实为挂在头上，服主 2026-10-08 指出 → 已移出，仍走 hat）
            "backpack", "crimson_moon_semblance", "staff_of_homa", "war_god_blade",
            "wolf_gravestone", "ring_of_the_end", "pifu_11_totem",
            // 2026-10-08 新入库的挂身体饰品（back 版模型与贴图同批生成）
            "pifu_daimao_badge", "pifu_fanqie_totem", "pifu_bailuo_totem", "pifu_succubus_tail", "pifu_rival_totem", "pifu_brave_sword_back", "pifu_laowang_totem", "pifu_changsheng_totem", "pifu_yuebing_totem", "pifu_pingguo_totem", "pifu_kg_totem",
            // 2026-10-30 妖梦图腾（背饰）
            "pifu_youmu_totem",
            // 2026-12-07 小花图腾（背饰，花花投稿）
            "pifu_xiaohua_totem",
            // 2026-12-24 女仆装（动态猫耳及尾巴，自适应纤细/普通手臂，奶酪投稿）
            "pifu_cat_maid_outfit");

    /** 官方 back 布局的模型目录（相对资源根）。 */
    public static final String BACK_MODELS_DIR = "assets/hats/models/item/skins/back";

    /** 支持 back 类型的主 mod 最低版本：1.1.51。 */
    private static final int BACK_MIN_MAJOR = 1;
    private static final int BACK_MIN_MINOR = 1;
    private static final int BACK_MIN_PATCH = 51;

    /**
     * 主 mod 是否已支持 {@code back} 类型（1.1.51 起）。
     *
     * <p><b>为什么需要门控</b>：主 mod 的更新权在作者手里，服主更新有先后顺序。
     * 门控让本模组在两个版本上都能正常工作：</p>
     * <ul>
     *   <li>主 mod {@code < 1.1.51}：这 8 顶照旧注册成 {@code hat}（外观由本模组那条窄条渲染），
     *       行为与今天完全一致；</li>
     *   <li>主 mod {@code >= 1.1.51}：注册成 {@code back}，进衣柜「背部」分类，由主 mod 渲染；</li>
     * </ul>
     * <p>版本解析失败（极少见）按「不支持」处理 —— 宁可维持现状，也不要拿一个主 mod 不认识的
     * 类型去注册（那会抛 {@code Unsupported skin type} 并让整批注册失败）。</p>
     */
    public static boolean backTypeSupported() {
        return net.fabricmc.loader.api.FabricLoader.getInstance()
                .getModContainer("habitrain_lottery")
                .map(container -> container.getMetadata().getVersion().getFriendlyString())
                .map(PifuSkinRegistrar::atLeastBackVersion)
                .orElse(false);
    }

    /** 版本串（{@code 1.1.52} / {@code 1.1.52+build.3} / {@code 1.2.0}）是否 ≥ 1.1.51。 */
    private static boolean atLeastBackVersion(String version) {
        String[] parts = version.split("[.+-]");
        try {
            int major = Integer.parseInt(parts[0]);
            int minor = parts.length > 1 ? Integer.parseInt(parts[1]) : 0;
            int patch = parts.length > 2 ? Integer.parseInt(parts[2]) : 0;
            if (major != BACK_MIN_MAJOR) {
                return major > BACK_MIN_MAJOR;
            }
            if (minor != BACK_MIN_MINOR) {
                return minor > BACK_MIN_MINOR;
            }
            return patch >= BACK_MIN_PATCH;
        } catch (RuntimeException notAVersion) {
            return false;
        }
    }

    // ---------------------------------------------------------- 武器皮肤

    /** 武器皮肤资源所在命名空间（与哈比列车本体的官方皮肤同目录，靠 id 前缀区分）。 */
    public static final String WEAPON_NAMESPACE = "starrailexpress";
    /** 武器皮肤模型目录（相对资源根）。 */
    public static final String WEAPON_MODELS_DIR = "assets/" + WEAPON_NAMESPACE + "/models/item/skins";
    /** 支持的武器类型；顺序固定，保证两端注册序列一致。 */
    public static final List<String> WEAPON_TYPES = List.of("knife", "revolver", "bat", "grenade");
    /**
     * 收录的武器皮肤 id 前缀。武器模型与本体的 320 条官方皮肤同目录同命名空间，所以只收本模组
     * 自己的前缀：
     * <ul>
     *   <li>{@code efikt_} —— Efikt 的投稿（最初移植过来的 32 套）；</li>
     *   <li>{@code pifu_} —— 本项目后续收录的其它素材（作者未署名的那批）。</li>
     * </ul>
     * 枚举本身只扫<b>本模组自己的 jar</b>（见 {@code ModResources}），官方皮肤根本不在这份列表里，
     * 前缀在这里的作用是让「哪些是我们的」一眼可辨，而不是靠路径去区分。
     */
    public static final List<String> WEAPON_ID_PREFIXES = List.of("efikt_", "pifu_");
    /** 武器皮肤的统一品质色（ARGB，稀有蓝），同时作为名称渲染色。 */
    public static final int WEAPON_ACCENT_COLOR = 0xFFAAAAFF;
    /** 武器皮肤的品质档。 */
    public static final SkinQuality WEAPON_QUALITY = SkinQuality.PURPLE;
    /** MCS 刀包（作者 放弃思考の乔孙）的皮肤 id 前缀 —— 只有这批是红皮（服主 2026-11-06 指定）。 */
    public static final String MCS_WEAPON_PREFIX = "pifu_mcs_";
    /**
     * 红皮武器皮肤的前缀：{@code pifu_mcs_}（MCS2 刀包）+ {@code pifu_hs_}（FMIC 重武器，服主 2026-11-09 指定）
     * + {@code pifu_yzm}（YZM-64 骨骼枪皮，服主 2026-11-14 指定红皮）。
     */
    public static final List<String> RED_WEAPON_PREFIXES =
            List.of(MCS_WEAPON_PREFIX, "pifu_hs_", "pifu_yzm", "pifu_sakura_", "pifu_rsh12", "pifu_ayy_deagle");
    /** MCS 刀皮的品质档（红皮），以及它的名称渲染色（偏红，和默认蓝区分开）。 */
    public static final SkinQuality MCS_WEAPON_QUALITY = SkinQuality.RED;
    public static final int MCS_WEAPON_ACCENT_COLOR = 0xFFFF6A6A;
    /**
     * 暂不注册的投稿皮肤（{@code 类型/id}）。素材仍在包里，补好素材把这行清空即可恢复，
     * 不需要改任何其它地方。
     *
     * <p>{@code grenade/efikt_lei}：模型的 {@code textures} 段缺失（所有面都是 {@code #missing}），
     * 投稿素材里也没有对应 png ⇒ 渲染为紫黑马赛克。</p>
     */
    public static final List<String> EXCLUDED_SKINS = List.of("grenade/efikt_lei");

    /** 一个武器皮肤的「类型 + id」引用。 */
    public record WeaponRef(String type, String id) {
        /** 模型路径：{@code item/skins/<类型>/<id>}（手持变体由 API 自动加 {@code _in_hand}）。 */
        public String modelPath() {
            return "item/skins/" + this.type + "/" + this.id;
        }
    }

    /**
     * <b>真正注册成功</b>的帽子皮肤 id 集合（{@code hat/<id>} 里的 {@code id}）。
     *
     * <p>为什么需要它：宿主目录里的一个 {@code hat/<id>} 可能<b>不是本模组的</b>。id 撞车时
     * （实测 2026-09-28：{@code habitrain_skins} 先注册了 {@code hat/traffic_cone}，本模组那一条
     * 注册失败并打了 ERROR），宿主的装备状态里 {@code traffic_cone} 指的是<b>对方</b>的帽子。
     * 桥接若把这种 id 也镜像成本模组的 {@code hats:<id>} 物品栈，同一顶帽子就会在头上出现两份
     * （一份对方的模型、一份本模组的模型）。所以这里逐顶记录"哪些 id 归我们"，
     * 反向同步与镜像都只认这份名单（见 {@code HabiEquipBridge}）。</p>
     *
     * <p>两端各跑一次注册，名单由本模组自己的 jar 决定，因此两端一致。</p>
     */
    private static final Set<String> REGISTERED_HAT_SKINS = java.util.concurrent.ConcurrentHashMap.newKeySet();

    /** {@code id} 是不是本模组注册成功的帽子皮肤。 */
    public static boolean isOwnHatSkin(String id) {
        return id != null && REGISTERED_HAT_SKINS.contains(id);
    }

    /** 注册器是否已经跑过（没跑过时调用方应退回"只看物品是否存在"的宽松判定）。 */
    public static boolean hasRecordedHatSkins() {
        return !REGISTERED_HAT_SKINS.isEmpty();
    }

    /** 本模组注册成功的帽子皮肤 id 快照（字典序，供自检/调试用）。 */
    public static List<String> ownHatSkins() {
        List<String> out = new ArrayList<>(REGISTERED_HAT_SKINS);
        Collections.sort(out);
        return out;
    }

    @Override
    public void registerSkins() {
        // 幂等：重复调用只是重新填稀有度表（/hlt skins reregister 会重放本方法）。
        HatRarityLoader.load();

        Totals hats = registerHats();
        Totals weapons = registerWeapons();
        // 背饰：主 mod >= 1.1.51 时这 8 顶走官方 back 类型（< 1.1.51 时它们仍在帽子那批里）。
        Totals backs = registerBackSkins();
        // 皮肤包：第三方模组（私有内容）通过 pifu_skin_pack 入口点提供资产，这里登记它们的皮肤。
        // 见 PifuSkinPacks 类注释（为了解决 AutoModpack 覆盖私有 jar 的问题）。
        List<String> packs = PifuSkinPacks.registerAll();

        // 动态皮肤：把"要动的皮肤"挂到主 mod 的官方 SkinAnimation 上（代替已删除的逐帧换模型机制）。
        // 必须放在注册之后：registerAnimation 会检查皮肤是否存在。
        PifuAnimations.registerAll();

        // 樱花手雷的皮肤特效（2026-12-13）：只给普通手雷挂 impact，特效实体由本模组渲染。
        SakuraBloomEffects.registerAll();

        Hats.LOGGER.info(
                "[pifu] 皮肤注册完成（皮肤 API v{}）：帽子 新增 {}/幂等 {} 失败 {}（共 {} 顶，底物绑定 {}，逐皮肤限物 {}）；"
                        + "武器皮肤 新增 {}/幂等 {} 失败 {}（共 {} 套，按排除清单跳过 {}）；"
                        + "背饰（官方 back 类型）新增 {}/幂等 {} 失败 {}（共 {} 顶，未支持时这 8 顶仍在帽子那批里）；"
                        + "全局 API 皮肤 {} 个{}；皮肤包 {}",
                HabiSkinApi.API_VERSION,
                hats.created, hats.skipped, hats.failed, hats.total, hats.bound, hats.scoped,
                weapons.created, weapons.skipped, weapons.failed, weapons.total,
                EXCLUDED_SKINS.isEmpty() ? "无" : String.join("、", EXCLUDED_SKINS),
                backs.created, backs.skipped, backs.failed, backs.total,
                HabiSkinApi.size(),
                failureNote(hats, weapons),
                packs.isEmpty() ? "无" : String.join("；", packs));
    }

    /** 把失败条目的名字放进汇总日志，别让冲突只躺在上面某一行 ERROR 里。 */
    private static String failureNote(Totals hats, Totals weapons) {
        List<String> all = new ArrayList<>();
        for (String name : hats.failedNames) {
            all.add("hat/" + name);
        }
        for (String name : weapons.failedNames) {
            all.add(name);
        }
        return all.isEmpty() ? "" : "；未注册：" + String.join("、", all);
    }

    private static final class Totals {
        int created;
        int skipped;
        int failed;
        int total;
        int bound;
        int scoped;
        final List<String> failedNames = new ArrayList<>();
    }

    // ------------------------------------------------------------------ 帽子

    private static Totals registerHats() {
        Totals totals = new Totals();
        List<String> names = collectHatNames();
        totals.total = names.size();
        if (names.isEmpty()) {
            Hats.LOGGER.error("[pifu] 未在本模组 jar 内找到帽子模型目录 {}，跳过帽子皮肤注册", HAT_MODELS_DIR);
            return totals;
        }

        boolean backSupported = backTypeSupported();
        for (String name : names) {
            // 已迁移到官方 back 类型的 8 顶：主 mod 支持时这里不再注册成帽子，
            // 否则衣柜里会同时出现「帽子/背包」和「背部/背包」两份，且帽子里那份会渲染到头上。
            if (backSupported && BACK_SKIN_IDS.contains(name)) {
                continue;
            }
            HatRarity rarity = HatRarityLoader.get(name);
            try {
                // 必须显式指定 model：不指定会退回 habitrain_lottery:item/skins/hat/<id>，
                // 宿主不提供该资源 ⇒ 衣柜标「缺失资源」并禁止装备（紫黑马赛克）。
                SkinDefinition definition = SkinDefinition
                        .builder("hat", name, accentColor(rarity))
                        .quality(qualityOf(rarity))
                        .model(HAT_NAMESPACE, "item/" + name)
                        .build();
                ResourceLocation hatItem = ResourceLocation.fromNamespaceAndPath(HAT_NAMESPACE, name);

                if (HabiSkinApi.register(definition)) {
                    totals.created++;
                } else {
                    totals.skipped++;
                }
                // 注册成功（新增或幂等跳过）⇒ 这个 id 归本模组：宿主装备状态里的同名 id 就是本模组的
                // 那顶帽子。撞 id 走 catch 分支，不会进这份名单（见 REGISTERED_HAT_SKINS 的注释）。
                REGISTERED_HAT_SKINS.add(name);
                // hat 类型的底物必须显式登记，否则宿主预览/背包校正会退回皮革头盔。
                SkinItems.bindItem(hatItem, "hat");
                totals.bound++;
                // 一个类型只有一个「已装备」id：不加限制的话，装备任意一顶帽子会把背包里
                // 所有 hat 底物刷成同一款外观。
                SkinEffects.restrictToItems("hat", name, hatItem);
                totals.scoped++;
            } catch (IllegalStateException taken) {
                // 典型情况：另一个皮肤包（例如 habitrain_skins）已经占用同名 id。
                // 逐顶 catch 是刻意的：v3 的注册器只要抛出异常，宿主就会把<b>整个 provider</b> 回滚，
                // 那时 348 顶帽子会跟着一起消失。实测（2026-09-28 客户端日志）：
                //   [pifu] 帽子皮肤 hat/traffic_cone 注册失败：Conflicting skin registration for hat/traffic_cone
                //   [pifu] 皮肤注册完成：帽子 新增 348/幂等 0 失败 1（共 349 顶）… 全局 API 皮肤 394 个
                totals.failed++;
                totals.failedNames.add(name);
                Hats.LOGGER.error("[pifu] 帽子皮肤 hat/{} 没注册上：{}"
                                + "（通常是别的皮肤包先占用了同名 id。这顶帽子仍然作为 hats:{} 物品存在，"
                                + "也能用本模组的帽子界面戴，只是不在皮肤目录/奖池里。要让它成为皮肤，"
                                + "需要给它换 id，或让占用方让出该 id）",
                        name, taken.getMessage(), name);
            } catch (IllegalArgumentException invalid) {
                totals.failed++;
                totals.failedNames.add(name);
                Hats.LOGGER.error("[pifu] 帽子皮肤 hat/{} 定义非法：{}", name, invalid.getMessage());
            }
        }
        return totals;
    }

    /**
     * 把 8 顶背饰注册成主 mod 官方的 {@code back} 类型（1.1.51 起的背饰接口）。
     *
     * <p>与帽子注册的区别：</p>
     * <ul>
     *   <li>模型指向 {@code hats:item/skins/back/<id>}（官方布局，{@code display.fixed} 已换算好）；</li>
     *   <li><b>不绑底物物品</b>：主 mod 对 {@code back} 的回退是 {@code minecraft:elytra}，
     *       衣柜图标 = 底物 + 皮肤组件，模型由主 mod 的独立皮肤渲染器替换。绑自己的物品反而会把
     *       图标底物换成一个跟背饰无关的物品；</li>
     *   <li><b>不调 {@code restrictToItems}</b>：背饰不占槽位、不依赖持有物品，
     *       限制「只有拿着某个物品时才显示」会让它永远不显示；</li>
     *   <li>品质沿用各自原稀有度（与帽子同一张表，服主不用维护两份）。</li>
     * </ul>
     */
    private static Totals registerBackSkins() {
        Totals totals = new Totals();
        if (!backTypeSupported()) {
            return totals;                          // 主 mod < 1.1.51：这 8 顶仍按帽子注册
        }
        List<String> sortedBackIds = new ArrayList<>(BACK_SKIN_IDS);
        Collections.sort(sortedBackIds);
        for (String name : sortedBackIds) {
            if (!hasResource(BACK_MODELS_DIR + "/" + name + ".json")) {
                totals.failed++;
                totals.failedNames.add(BACK_TYPE + "/" + name);
                Hats.LOGGER.error("[pifu] 背饰 {} 缺少模型 {}/{}.json，跳过（衣柜会显示缺失资源）",
                        name, BACK_MODELS_DIR, name);
                continue;
            }
            HatRarity rarity = HatRarityLoader.get(name);
            totals.total++;
            try {
                SkinDefinition definition = SkinDefinition
                        .builder(BACK_TYPE, name, accentColor(rarity))
                        .quality(qualityOf(rarity))
                        .model(HAT_NAMESPACE, "item/skins/back/" + name)
                        .build();
                if (HabiSkinApi.register(definition)) {
                    totals.created++;
                } else {
                    totals.skipped++;
                }
                REGISTERED_HAT_SKINS.add(name);
            } catch (IllegalStateException taken) {
                totals.failed++;
                totals.failedNames.add(BACK_TYPE + "/" + name);
                Hats.LOGGER.error("[pifu] 背饰皮肤 back/{} 没注册上：{}（同名 id 已被别的皮肤包占用）",
                        name, taken.getMessage());
            } catch (IllegalArgumentException invalid) {
                totals.failed++;
                totals.failedNames.add(BACK_TYPE + "/" + name);
                Hats.LOGGER.error("[pifu] 背饰皮肤 back/{} 定义非法：{}", name, invalid.getMessage());
            }
        }
        if (totals.total > 0) {
            Hats.LOGGER.info("[pifu] 背饰迁移：{} 顶走主 mod 官方 back 类型（新增 {}/幂等 {} 失败 {}）",
                    totals.total, totals.created, totals.skipped, totals.failed);
        }
        return totals;
    }

    /** 帽子自身稀有度 → 皮肤品质档（宿主衣柜/仓库的品质框与排序用这个）。 */
    private static SkinQuality qualityOf(HatRarity rarity) {
        return switch (rarity) {
            case UNCOMMON -> SkinQuality.BLUE;
            case RARE -> SkinQuality.PURPLE;
            case EPIC -> SkinQuality.GOLD;
            // 红色品质（神话）：服主指定的最高档，只手工发放（见 CratePoolAutoConfig#MANUAL_ONLY_HATS）。
            case MYTHIC -> SkinQuality.RED;
            default -> SkinQuality.WHITE;
        };
    }

    /** 帽子自身稀有度 → 名称渲染色（沿用移植版一直使用的 SRE 品质色，保持视觉不变）。 */
    private static int accentColor(HatRarity rarity) {
        return switch (rarity) {
            case UNCOMMON -> 0xFF33FF55;
            case RARE -> 0xFFAAAAFF;
            case EPIC -> 0xFFAA55FF;
            // 神话 = SRE 的「不可思议」红（0xFFFF3F3F）。
            case MYTHIC -> 0xFFFF3F3F;
            default -> 0xFFEEEEEE;
        };
    }

    /** 枚举本模组 jar 内 {@code assets/hats/models/item/*.json}，剔除黑名单与手持变体后按字典序排序。 */
    public static List<String> collectHatNames() {
        // 2026-10-07 架构收敛：逐帧动画帽（<id>__f1 …）与其帧模型已随 HatFrames 退役，
        // 这里不再需要"排除帧名"这一步。
        List<String> names = listIds(HAT_MODELS_DIR, name -> !HAT_BLACKLIST.contains(name));
        Collections.sort(names);
        return names;
    }

    // -------------------------------------------------------------- 武器皮肤

    private static Totals registerWeapons() {
        Totals totals = new Totals();
        List<WeaponRef> refs = collectWeaponRefs();
        totals.total = refs.size();
        if (refs.isEmpty()) {
            Hats.LOGGER.error("[pifu] 未在本模组 jar 内找到武器皮肤模型目录 {}，跳过武器皮肤注册", WEAPON_MODELS_DIR);
            return totals;
        }

        for (WeaponRef ref : refs) {
            try {
                // MCS 刀包 / FMIC 重武器这批要红皮（品质 + 渲染色都换掉），其余武器皮肤保持统一的紫皮。
                boolean red = RED_WEAPON_PREFIXES.stream().anyMatch(ref.id()::startsWith);
                SkinDefinition definition = SkinDefinition
                        .builder(ref.type(), ref.id(), red ? MCS_WEAPON_ACCENT_COLOR : WEAPON_ACCENT_COLOR)
                        .quality(red ? MCS_WEAPON_QUALITY : WEAPON_QUALITY)
                        .model(WEAPON_NAMESPACE, ref.modelPath())
                        .build();
                if (HabiSkinApi.register(definition)) {
                    totals.created++;
                } else {
                    totals.skipped++;
                }
                if ("revolver".equals(ref.type())
                        && ("pifu_rsh12".equals(ref.id()) || "pifu_ayy_deagle".equals(ref.id())
                                || ref.id().startsWith("pifu_yzm")
                                || "pifu_mcs_violet_silver_r46".equals(ref.id()))) {
                    com.habitrain.lottery.api.skin.SkinSounds.register(ref.type(), ref.id());
                }
            } catch (IllegalArgumentException | IllegalStateException e) {
                totals.failed++;
                totals.failedNames.add(ref.type() + "/" + ref.id());
                Hats.LOGGER.error("[pifu] 武器皮肤 {}/{} 注册失败：{}", ref.type(), ref.id(), e.getMessage());
            }
        }
        return totals;
    }

    /** 枚举全部投稿武器皮肤（{@link #WEAPON_TYPES} 固定顺序 + id 字典序），并剔除 {@link #EXCLUDED_SKINS}。 */
    public static List<WeaponRef> collectWeaponRefs() {
        List<WeaponRef> refs = new ArrayList<>();
        for (String type : WEAPON_TYPES) {
            List<String> ids = listIds(WEAPON_MODELS_DIR + "/" + type,
                    name -> WEAPON_ID_PREFIXES.stream().anyMatch(name::startsWith));
            Collections.sort(ids);
            for (String id : ids) {
                if (EXCLUDED_SKINS.contains(type + "/" + id)) {
                    continue;
                }
                refs.add(new WeaponRef(type, id));
            }
        }
        return refs;
    }

    // ------------------------------------------------------------------ 工具

    /**
     * 列出本模组 jar 内某个资源目录下的 {@code .json} 文件名（去掉扩展名与 {@code _in_hand} 变体），
     * 并套用调用方给的额外过滤条件。
     *
     * <p>目录解析走 {@link ModResources}：那里只用 Fabric 的模组容器视图（同一个缓存 zipfs，
     * 谁都不关闭），并且只在本模组自己的 jar 里找 —— 不做 classpath 全扫。
     * 这一点很重要：武器皮肤的目录名 {@code assets/starrailexpress/...} 与哈比列车本体的官方皮肤
     * 同命名同路径，classpath 全扫会把官方那 320 条当成本包内容注册（旧工程踩过这个坑）。</p>
     */
    /** 本模组 jar 内是否存在这个相对资源路径（与 {@link #listIds} 用同一套目录解析）。 */
    private static boolean hasResource(String relativePath) {
        int slash = relativePath.lastIndexOf('/');
        if (slash <= 0) {
            return false;
        }
        try {
            Path dir = ModResources.resolveDir(MOD_ID, relativePath.substring(0, slash), PifuSkinRegistrar.class);
            return dir != null && Files.exists(dir.resolve(relativePath.substring(slash + 1)));
        } catch (IOException | RuntimeException e) {
            return false;
        }
    }

    private static List<String> listIds(String dir, Predicate<String> accept) {
        List<String> ids = new ArrayList<>();
        try {
            Path path = ModResources.resolveDir(MOD_ID, dir, PifuSkinRegistrar.class);
            if (path == null || !Files.exists(path)) {
                Hats.LOGGER.warn("[pifu] 本模组 jar 内没有资源目录：{}", dir);
                return ids;
            }
            try (Stream<Path> stream = Files.list(path)) {
                stream.filter(entry -> entry.getFileName().toString().endsWith(".json")).forEach(entry -> {
                    String name = entry.getFileName().toString();
                    name = name.substring(0, name.length() - ".json".length());
                    if (name.endsWith("_in_hand")) {
                        return;
                    }
                    if (accept.test(name)) {
                        ids.add(name);
                    }
                });
            }
        } catch (IOException e) {
            Hats.LOGGER.error("[pifu] 枚举 {} 失败", dir, e);
        }
        return ids;
    }
}
