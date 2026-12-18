package com.pifu.compat;

import com.google.gson.Gson;
import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.habitrain.lottery.api.player.HabiCardKind;
import com.habitrain.lottery.api.skin.HabiSkinApi;
import com.habitrain.lottery.api.skin.SkinDefinition;
import com.habitrain.lottery.api.skin.SkinQuality;
import com.habitrain.lottery.api.bridge.CrateConfigurationApi;
import com.pifu.Config;
import com.pifu.Hats;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerTickEvents;
import net.minecraft.server.MinecraftServer;

import java.util.ArrayList;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;
import java.util.TreeSet;

/**
 * 开服时把本模组的帽子 / 武器皮肤<b>自动写进哈比列车的开箱奖池</b>（「装了就自动进箱子」）。
 *
 * <h2>为什么需要它</h2>
 * 1.1.43 的开箱奖池只有两条写入途径：管理界面（Mod Menu →「开箱管理」）或停服手改
 * {@code <world>/habitrain_lottery/config/crates.json}。皮肤 API 本身<b>不提供奖池注册方法</b>
 * （v3 已移除）。所以要做到「把 pifu 丢进 mods 文件夹就自动出现在箱子里」，只能在服务端启动时
 * 调用宿主自己的配置服务写一份配置。
 *
 * <h2>怎么保证不破坏服主的设置（沿用旧皮肤包的既定原则）</h2>
 * <ul>
 *   <li><b>只增不改</b>：默认只补「本模组皮肤里还没出现在该箱」的条目；服主改过的权重、抽取次数、
 *       重复策略、产出配额、启用状态全部原样保留。只有把 {@code forceCrateWeights} 打开，
 *       才会用 {@code config/pifu.json} 里的权重覆盖已有条目。</li>
 *   <li><b>只在空池上启用箱子</b>：只有当某箱原本「没有任何正权重条目」时，我们才顺手把它启用
 *       （否则新世界的六个内置箱全是停用空池，装了 mod 也开不出东西）。服主自己配置过的箱子
 *       即便被停用，我们也不碰。</li>
 *   <li><b>走宿主自己的校验与落盘</b>：调用 {@link CrateConfigurationApi.Service#applyConfigJson(String)}，
 *       它会逐箱 {@code validateMetadata + validatePool}、原子写盘并刷新运行期目录。
 *       校验不过就整体回滚（我们什么都不改），所以不可能写出一份宿主不认的配置。</li>
 *   <li><b>失败绝不影响游戏</b>：全部包在 {@code try/catch(Throwable)} 里，只记一次日志。</li>
 * </ul>
 *
 * <h2>分箱规则</h2>
 * <ul>
 *   <li><b>帽子按稀有度</b>（与旧版一模一样）：对五个品质箱（{@code woodland / cobalt / amethyst /
 *       gilded / crimson}）按箱子自己的 {@code tier} 字段匹配帽子的 {@code SkinQuality}
 *       —— 白帽→木纹、蓝帽→钴蓝、紫帽→紫晶、金帽→鎏金。<b>不硬编码映射</b>，
 *       所以服主改了某个箱子的 {@code tier}，归属会跟着变。</li>
 *   <li><b>武器皮肤按类型</b>（类型就是 {@code assets/starrailexpress/models/item/skins/<类型>/}
 *       的目录名）：刀→紫晶、枪→鎏金、棍→木纹、手雷→钴蓝。箱 id 在 {@code config/pifu.json} 的
 *       {@code weaponCrateKnife / weaponCrateRevolver / weaponCrateBat / weaponCrateGrenade} 里可改。
 *       <b>猩红箱（{@code crimson}）被硬性拒绝</b>：配成它只会记一条警告并回退到该类型的默认箱
 *       （本模组没有任何红色品质的内容，红箱不是我们该进的箱子）。</li>
 *   <li>棱彩箱（{@code prismatic}，全品质）默认<b>什么都有</b>；要让它变成空池，
 *       把 {@code cratePoolPrismaticAllQualities} 关掉。</li>
 * </ul>
 *
 * <h2>旧奖池迁移（按类型归位）</h2>
 * 早期版本把<b>全部</b>武器皮肤都写进了紫晶箱。现在每次启动都会做一次「按类型归位」：
 * 本模组注册的武器皮肤只要躺在「<b>不是它的目标箱、也不是棱彩箱</b>」的内置品质箱里
 * （典型的：旧版全塞紫晶箱；也可能有人手改进了猩红箱），就把该条目从那一箱删掉，
 * 并确保它出现在目标箱里（权重与今天分箱时一致）。已经在目标箱里的条目<b>一条都不改</b>
 * （刀本来就在紫晶箱 → 原样不动，包括服主改过的权重）。
 * 识别「我们的条目」靠 {@code HabiSkinApi.providerOf} == {@code pifu} 的注册表，
 * 所以别的皮肤包的条目（例如 {@code habitrain_skins} 的 {@code knife/emerald_claw}）
 * 与宿主的条目永远不会被删；棱彩箱与服主自建的自定义箱也永远不动。
 * 整个过程幂等：第二次启动不会报「有更新」，也不会写盘。
 *
 * <h2>时机</h2>
 * 挂在<b>第一个服务端 tick</b>而不是 {@code SERVER_STARTED}：宿主的 {@code CrateService} 也是在
 * {@code SERVER_STARTED} 里读盘的，而两个 mod 的监听器先后顺序不由我们决定；等到第一个 tick 时
 * 宿主一定已经读完盘，我们读到的才是最权威的配置，不会用空配置覆盖服主的文件。
 */
public final class CratePoolAutoConfig {

    private static final Gson GSON = new Gson();

    /** 五个品质箱（id 与宿主内置模板一致）。 */
    private static final List<String> QUALITY_CRATES =
            List.of("woodland", "cobalt", "amethyst", "gilded", "crimson");
    /** 棱彩箱（宿主按 id 判定为 prism，全品质）。 */
    private static final String PRISMATIC = "prismatic";
    /** 帽子皮肤的类型名（只有它还按品质分箱）。 */
    private static final String HAT_TYPE = "hat";
    /** 被硬性拒绝的箱子：红色品质内容专用，本模组一条都不进。 */
    private static final String FORBIDDEN_CRATE = "crimson";
    /**
     * 服主指名的「只手工发放」条目（写成 {@code type/id}）：<b>一律不自动入池</b> ——
     * 品质箱与棱彩箱都不放，由服主在 Mod Menu → 开箱管理里自己加。
     *
     * <p>红色品质（神话，{@link com.pifu.common.hat.HatRarity#MYTHIC}）现在统一走
     * {@link RedSkinRoster} 的名单，这里只留历史条目当第二道保险。</p>
     *
     * <p><b>2026-11-16 修 bug</b>：{@code ring_of_the_end} 自 1.1.51 起注册成了 {@code back}
     * （{@code PifuSkinRegistrar.BACK_SKIN_IDS}），键是 {@code back/ring_of_the_end}；
     * 这里原来只写了 {@code hat/ring_of_the_end}，于是这条保护静默失效、被当成普通武器皮肤
     * 丢进了紫晶箱与棱彩箱（实测存档里就是这两处）。两个键都收，以后类型再变也不会漏。</p>
     */
    private static final Set<String> MANUAL_ONLY = Set.of("hat/ring_of_the_end", "back/ring_of_the_end");
    /**
     * 武器类型 → <b>默认</b>箱子（也是 {@code config/pifu.json} 的出厂值）。
     * 配置留空、或配置指向猩红箱时回退到这里。
     */
    private static final Map<String, String> DEFAULT_WEAPON_CRATES = Map.of(
            "knife", "amethyst",
            "revolver", "gilded",
            "bat", "woodland",
            "grenade", "cobalt");
    /** 认不出来的武器类型（以后新增了第五种武器）的兜底箱：沿用历史上「武器皮肤一律进紫晶」。 */
    private static final String FALLBACK_WEAPON_CRATE = "amethyst";
    /** 宿主校验要求的品质键（缺一个整份配置就会被拒）。 */
    private static final List<String> QUOTAS = List.of("white", "blue", "purple", "gold", "red");
    /** 权重的合法上限（宿主的 MAX_WEIGHT）。 */
    private static final int MAX_WEIGHT = 1_000_000_000;

    private static boolean attempted;
    private static boolean failureLogged;
    /** {@link #fill} 回填："加之前这一箱是不是空池"。 */
    private static boolean wasEmptyBeforeFill;
    /**
     * 本次运行开始前，已经出现在任意箱子里的皮肤键。铁保证：只要一个键在这里面，
     * 本次运行就绝不改写它、也绝不再往别的箱子里重复投放（除非它正是我们刚迁移的那一批）。
     */
    private static Set<String> presentAnywhere = new HashSet<>();
    /** 本次运行中，由 {@link #migrateWeapons} 从错箱里清出来的键（权重仍是默认值，允许在目标箱落地）。 */
    private static Set<String> migratedKeys = new HashSet<>();

    private CratePoolAutoConfig() {
    }

    /** 通用入口点调用一次。幂等。 */
    public static void register() {
        ServerTickEvents.END_SERVER_TICK.register(CratePoolAutoConfig::onServerTick);
    }

    /** 服务端停止时重置运行标志，避免单人/局域网切换世界后不再触发自动入池。 */
    public static void resetForServerStop() {
        attempted = false;
    }

    private static void onServerTick(MinecraftServer server) {
        if (attempted) {
            return;
        }
        attempted = true;
        try {
            apply();
        } catch (Throwable t) {
            logFailureOnce(t);
        }
    }

    private static void apply() {
        if (!Config.autoCratePool) {
            Hats.LOGGER.info("[pifu] 自动入池已关闭（config/pifu.json 的 autoCratePool=false），不再改动开箱配置");
            return;
        }

        // 武器皮肤的目标箱（按类型），先算好：配置非法（指向猩红箱）在这里就回退并记警告。
        Map<String, String> weaponCrateByType = resolveWeaponCrates();

        // 红皮先扫一遍（服主 2026-11-16）：名单只增不删，服主手删某条 = 放行（记进 optedOut）。
        // 拦截判据是「当前是红皮 且 在名单里 且 没被放行」，名单里的皮肤后来降级就不会再拦。
        Set<String> redNow = new TreeSet<>();
        for (SkinDefinition skin : HabiSkinApi.registrations()) {
            String provider = HabiSkinApi.providerOf(skin.type(), skin.id()).orElse(null);
            if (!PifuSkinRegistrar.MOD_ID.equals(provider)) {
                continue;
            }
            if (skin.quality() == SkinQuality.RED) {
                redNow.add(skin.type() + "/" + skin.id());
            }
        }
        Set<String> redBlocked;
        if (Config.redRosterEnabled) {
            redBlocked = RedSkinRoster.refresh(redNow);
        } else {
            redBlocked = RedSkinRoster.qualityOnly(redNow);
            Hats.LOGGER.info("[pifu] 红皮名单已关闭（config/pifu.json 的 redRosterEnabled=false），"
                    + "改按运行时品质过滤：本次 {} 件红皮不自动入池", redBlocked.size());
        }

        // 本模组注册的皮肤（按 provider 归属筛，别的皮肤包的内容一律不碰）。
        // 帽子按品质归组（箱子的 tier 字段要读了配置才知道），武器皮肤按类型归组。
        Map<String, List<String>> hatsByQuality = new TreeMap<>();
        Map<String, List<String>> weaponsByCrate = new LinkedHashMap<>();
        // 本模组武器皮肤键 → 目标箱（迁移时判断「这一条该待在哪儿」）。
        Map<String, String> weaponTargets = new LinkedHashMap<>();
        List<String> allKeys = new ArrayList<>();
        // 服主点名"只手工发放"的条目：入池时整条跳过（见 MANUAL_ONLY）。
        Set<String> manualOnly = new TreeSet<>();
        // 红色品质（走 RedSkinRoster 名单）：同样整条跳过，箱子里已有的条目一条都不动。
        Set<String> redSkipped = new TreeSet<>();
        int ours = 0;
        for (SkinDefinition skin : HabiSkinApi.registrations()) {
            String provider = HabiSkinApi.providerOf(skin.type(), skin.id()).orElse(null);
            if (!PifuSkinRegistrar.MOD_ID.equals(provider)) {
                continue;
            }
            ours++;
            String key = skin.type() + "/" + skin.id();
            // 只手工发放的条目（红色品质等）：品质箱与棱彩箱都不进，服主自己在开箱管理里加。
            if (MANUAL_ONLY.contains(key)) {
                manualOnly.add(key);
                continue;
            }
            // 红皮一律不自动入池（服主 2026-11-16）：放行过的键不在 redBlocked 里，会照常入池。
            if (redBlocked.contains(key)) {
                redSkipped.add(key);
                continue;
            }
            allKeys.add(key);
            if (HAT_TYPE.equals(skin.type())) {
                hatsByQuality.computeIfAbsent(skin.quality().id(), quality -> new ArrayList<>()).add(key);
            } else {
                String crate = weaponCrateByType.getOrDefault(skin.type(), FALLBACK_WEAPON_CRATE);
                weaponsByCrate.computeIfAbsent(crate, id -> new ArrayList<>()).add(key);
                weaponTargets.put(key, crate);
            }
        }
        if (ours == 0) {
            Hats.LOGGER.warn("[pifu] 皮肤目录里没有本模组的条目，跳过自动入池");
            return;
        }
        if (!manualOnly.isEmpty()) {
            Hats.LOGGER.info("[pifu] 按服主要求，这些条目不进任何奖池（含棱彩箱），请在开箱管理里手工加入：{}",
                    manualOnly);
        }
        if (!redSkipped.isEmpty()) {
            Hats.LOGGER.info("[pifu] 红色品质 {} 件一律不自动入池（品质箱与棱彩箱都不放）：{}",
                    redSkipped.size(), redSkipped);
        }

        JsonObject root = JsonParser.parseString(CrateConfigurationApi.service().configJson()).getAsJsonObject();
        JsonObject crates = child(root, "crates");
        if (crates == null || child(crates, "woodland") == null) {
            Hats.LOGGER.warn("[pifu] 宿主的开箱配置尚未就绪（crates 缺失），本次跳过自动入池；修好配置后下次开服会重试");
            return;
        }

        // 配到一个配置里根本不存在的箱子：既不新增、也不迁移（免得条目凭空消失），只记一条警告。
        Set<String> missingCrates = new TreeSet<>();
        for (String crate : weaponTargets.values()) {
            if (!crates.has(crate)) {
                missingCrates.add(crate);
            }
        }
        if (!missingCrates.isEmpty()) {
            Hats.LOGGER.warn("[pifu] config/pifu.json 里的武器皮肤箱 {} 在开箱配置里不存在，"
                    + "这些类型的皮肤保持原样（不新增、不迁移）", missingCrates);
        }

        int added = 0;
        int extras = 0;
        int enabled = 0;
        Map<String, Integer> touched = new LinkedHashMap<>();

        // 服主的配置是权威：本次运行前，只要某个皮肤键已经出现在**任意**箱子里（不管权重多少、
        // 也不管在哪个箱子），本次运行就再也不碰它 —— 只新增，绝不改写、绝不重复投放。
        // 铁保证（服主 2026-10-08 要求）：首次入箱默认 100；之后服主改过的权重/位置，更新模组后原样保留。
        presentAnywhere = collectAllSkinKeys(crates);
        // 红皮已经在池子里的（服主自己配的）：只报告，不改权重、不挪箱子、不删除 —— 这是服主 2026-11-16 的原话。
        if (!redBlocked.isEmpty()) {
            List<String> already = redBlocked.stream().filter(presentAnywhere::contains).sorted().toList();
            if (!already.isEmpty()) {
                Hats.LOGGER.info("[pifu] 其中 {} 条红皮已在奖池里（服主自己配的），本次原样保留：{}",
                        already.size(), already);
            }
        }
        // 迁移放在 fill 之前：只清理「我们自己写的、躺在错箱里、且权重仍是默认值」的旧条目，
        // 清出来的键允许在目标箱重新落地（权重还是默认值，所以没有信息损失）。
        migratedKeys = new HashSet<>();
        migrateWeapons(crates, weaponTargets);

        for (String crateId : QUALITY_CRATES) {
            JsonObject crate = child(crates, crateId);
            if (crate == null) {
                continue;
            }
            String tier = crate.has("tier") ? crate.get("tier").getAsString() : "white";
            List<String> keys = new ArrayList<>();
            List<String> hats = hatsByQuality.get(tier);
            if (hats != null) {
                keys.addAll(hats);
            }
            List<String> weapons = weaponsByCrate.get(crateId);
            if (weapons != null) {
                keys.addAll(weapons);
            }
            if (keys.isEmpty()) {
                continue;
            }
            int crateAdded = fill(crate, keys);
            if (crateAdded > 0) {
                added += crateAdded;
                touched.put(crateId, crateAdded);
                if (wasEmptyBeforeFill) {
                    crate.addProperty("enabled", true);
                    enabled++;
                    extras += addExtras(crate);
                }
            }
        }

        if (Config.cratePoolPrismaticAllQualities) {
            JsonObject prismatic = child(crates, PRISMATIC);
            if (prismatic != null) {
                int crateAdded = fill(prismatic, allKeys);
                if (crateAdded > 0) {
                    added += crateAdded;
                    touched.put(PRISMATIC, crateAdded);
                    if (wasEmptyBeforeFill) {
                        prismatic.addProperty("enabled", true);
                        enabled++;
                        extras += addExtras(prismatic);
                    }
                }
            }
        }

        if (added == 0 && migratedKeys.isEmpty()) {
            Hats.LOGGER.info("[pifu] 开箱奖池已是最新：本模组 {} 条皮肤都已在对应箱子里，无需改动（服主的权重与开关保持原样）", ours);
            return;
        }

        // 宿主校验会拒绝 customPool=false / rewardMode 非 unified_pool / minimumSkinCount≠0 的箱子，
        // 而我们提交的是整份配置，所以把这三个被宿主强制的字段补齐（值就是宿主自己保存的值）。
        for (String crateId : QUALITY_CRATES) {
            normalizeRequired(child(crates, crateId));
        }
        normalizeRequired(child(crates, PRISMATIC));

        if (!CrateConfigurationApi.service().applyConfigJson(GSON.toJson(root))) {
            Hats.LOGGER.error("[pifu] 自动入池写入失败（宿主返回 {}），本次未改动开箱配置；"
                            + "可在 Mod Menu → 开箱管理里手工添加，或检查 crates.json 是否被手改坏",
                    CrateConfigurationApi.service().configError());
            return;
        }
        Hats.LOGGER.info("[pifu] 开箱奖池已自动更新：新增 {} 条皮肤条目（{}）+ {} 条绿苹果/角色卡，"
                        + "其中启用 {} 个原本为空的箱子；按类型迁移 {} 条（{}）；"
                        + "权重 帽子={} 武器={}（config/pifu.json 可改；服主在界面上改过的条目不会被覆盖）",
                added, touched, extras, enabled, migratedKeys.size(), weaponMappingNote(weaponCrateByType),
                Config.crateWeightHat, Config.crateWeightWeapon);
    }

    // ------------------------------------------------------------------ 分箱规则

    /**
     * 算出四种武器类型各自的目标箱。
     *
     * <p>读 {@code config/pifu.json} 的 {@code weaponCrate*}：留空 = 用该类型的默认箱；
     * 配成 {@code crimson}（猩红箱）= <b>硬性拒绝</b>，只记一条警告（每种情形只记一次），
     * 该类型回退到默认箱。</p>
     */
    private static Map<String, String> resolveWeaponCrates() {
        Map<String, String> byType = new LinkedHashMap<>();
        boolean crimsonWarned = false;
        for (String type : PifuSkinRegistrar.WEAPON_TYPES) {
            String fallback = DEFAULT_WEAPON_CRATES.getOrDefault(type, FALLBACK_WEAPON_CRATE);
            String configured = configuredWeaponCrate(type);
            String wanted = configured == null ? "" : configured.trim().toLowerCase(Locale.ROOT);
            if (wanted.isEmpty()) {
                byType.put(type, fallback);
            } else if (FORBIDDEN_CRATE.equals(wanted)) {
                if (!crimsonWarned) {
                    crimsonWarned = true;
                    Hats.LOGGER.warn("[pifu] config/pifu.json 把武器皮肤箱指到了 {}（猩红箱一律不收本模组条目），"
                                    + "相关类型回退到默认箱：刀={} 枪={} 棍={} 雷={}",
                            FORBIDDEN_CRATE, DEFAULT_WEAPON_CRATES.get("knife"), DEFAULT_WEAPON_CRATES.get("revolver"),
                            DEFAULT_WEAPON_CRATES.get("bat"), DEFAULT_WEAPON_CRATES.get("grenade"));
                }
                byType.put(type, fallback);
            } else {
                byType.put(type, wanted);
            }
        }
        return byType;
    }

    /** 某种武器类型在 {@code config/pifu.json} 里配置的箱子 id（未知类型返回 null = 用兜底箱）。 */
    private static String configuredWeaponCrate(String type) {
        return switch (type) {
            case "knife" -> Config.weaponCrateKnife;
            case "revolver" -> Config.weaponCrateRevolver;
            case "bat" -> Config.weaponCrateBat;
            case "grenade" -> Config.weaponCrateGrenade;
            default -> null;
        };
    }

    /**
     * 按类型迁移旧奖池：把<b>本模组的武器皮肤</b>从「不该待的内置品质箱」里摘掉。
     *
     * <p>只做两件事，别的都不碰：</p>
     * <ol>
     *   <li>某条目躺在不是它目标箱的内置品质箱里（旧版把全部武器皮肤写进了紫晶箱；也可能有人
     *       手改进了猩红箱）→ 从那一箱删掉；</li>
     *   <li>目标箱里没有它 → 由 {@code fill} 按今天的权重补上（这一步在调用点已经做完）。</li>
     * </ol>
     *
     * <p>「我们的条目」= {@code HabiSkinApi.providerOf} == {@code pifu} 的武器皮肤，
     * 所以帽子、宿主的条目、别的皮肤包的条目（{@code knife/emerald_claw} 之类）都不会被删；
     * 棱彩箱（README 承诺「什么都有」）与服主自建的自定义箱也一概不碰
     * （自定义箱里不可能有我们写的条目，里面的都是服主自己放的）。</p>
     *
     * @return 实际从错箱里删掉的条目数
     */
    /**
     * 本次运行前，所有箱子里已经出现过的皮肤键（含服主的自建箱）。
     *
     * <p>服主要的铁保证：首次入箱默认给 {@code crateWeightHat}/{@code crateWeightWeapon}（默认 100）；
     * 之后不管他改权重还是把皮肤挪到别的箱子，**更新模组都不会再动它**。
     * 判定方式就是这份快照 —— 键出现过 = 服主已经见过它、可能动过它 = 我们不碰。</p>
     */
    private static Set<String> collectAllSkinKeys(JsonObject crates) {
        Set<String> keys = new HashSet<>();
        for (Map.Entry<String, JsonElement> entry : crates.entrySet()) {
            JsonElement value = entry.getValue();
            if (value == null || !value.isJsonObject()) {
                continue;
            }
            JsonObject weights = child(value.getAsJsonObject(), "skinWeights");
            if (weights == null) {
                continue;
            }
            for (Map.Entry<String, JsonElement> weight : weights.entrySet()) {
                keys.add(weight.getKey());
            }
        }
        return keys;
    }

    private static int migrateWeapons(JsonObject crates, Map<String, String> targets) {
        if (targets.isEmpty()) {
            return 0;
        }
        int moved = 0;
        for (String crateId : QUALITY_CRATES) {
            JsonObject crate = child(crates, crateId);
            if (crate == null) {
                continue;
            }
            JsonObject weights = child(crate, "skinWeights");
            if (weights == null || weights.entrySet().isEmpty()) {
                continue;
            }
            List<String> stale = new ArrayList<>();
            for (Map.Entry<String, String> target : targets.entrySet()) {
                if (crateId.equals(target.getValue()) || !crates.has(target.getValue())) {
                    // 已经在目标箱里 → 不动；目标箱不存在 → 不敢删（条目会凭空消失）。
                    continue;
                }
                JsonElement present = weights.get(target.getKey());
                if (present == null || !present.isJsonPrimitive()) {
                    continue;
                }
                // 铁保证（服主 2026-10-08）：权重已不是我们写下的默认值 → 说明服主动过它 →
                // 原地不动，也绝不在目标箱重复投放一份。只有"我们自己写的、还是默认权重"的旧条目才迁移。
                if (present.getAsInt() != weightFor(target.getKey())) {
                    continue;
                }
                stale.add(target.getKey());
            }
            for (String key : stale) {
                weights.remove(key);
                migratedKeys.add(key);
                moved++;
            }
        }
        return moved;
    }

    /** 日志里的中文箱名（与界面上的颜色名一致）。 */
    private static String crateLabel(String crateId) {
        return switch (crateId) {
            case "woodland" -> "木纹";
            case "cobalt" -> "钴蓝";
            case "amethyst" -> "紫晶";
            case "gilded" -> "鎏金";
            case "crimson" -> "猩红";
            case "prismatic" -> "棱彩";
            default -> crateId;
        };
    }

    /** 日志里的中文武器类型名（与宿主皮肤分类一致）。 */
    private static String weaponTypeLabel(String type) {
        return switch (type) {
            case "knife" -> "刀";
            case "revolver" -> "枪";
            case "bat" -> "棍";
            case "grenade" -> "雷";
            default -> type;
        };
    }

    /** 形如 {@code 刀→紫晶 / 枪→鎏金 / 棍→木纹 / 雷→钴蓝}，用当次真正生效的映射拼。 */
    private static String weaponMappingNote(Map<String, String> byType) {
        StringBuilder note = new StringBuilder();
        for (String type : PifuSkinRegistrar.WEAPON_TYPES) {
            if (note.length() > 0) {
                note.append(" / ");
            }
            String crate = byType.getOrDefault(type, FALLBACK_WEAPON_CRATE);
            note.append(weaponTypeLabel(type)).append('→').append(crateLabel(crate));
        }
        return note.toString();
    }

    // ------------------------------------------------------------------ 写池子

    /**
     * 只给「原本空白的箱子」补绿苹果 / 角色卡（作者在文档示例与冒烟测试里用的配方）。
     *
     * <p>宿主规则：皮肤、绿苹果、角色卡共用一个权重池，所以加它们会摊薄皮肤概率；
     * 数量与权重都在 {@code config/pifu.json} 里可改，权重 0 表示不放。</p>
     *
     * @return 新增的奖励条数
     */
    private static int addExtras(JsonObject crate) {
        if (!Config.crateExtraRewards) {
            return 0;
        }
        JsonElement existing = crate.get("extraRewards");
        JsonArray array;
        if (existing != null && existing.isJsonArray()) {
            array = existing.getAsJsonArray();
            if (array.size() > 0) {
                // 不该发生（调用点已保证是空池），但真遇到就完全不碰。
                return 0;
            }
        } else {
            array = new JsonArray();
            crate.add("extraRewards", array);
        }

        int added = 0;
        if (Config.crateExtraAppleWeight > 0) {
            array.add(extra("green_apples", "", Config.crateExtraAppleAmount, Config.crateExtraAppleWeight));
            added++;
        }
        if (Config.crateExtraCardWeight > 0) {
            HabiCardKind kind = HabiCardKind.parse(Config.crateExtraCardKind);
            if (kind == null) {
                Hats.LOGGER.warn("[pifu] config/pifu.json 里的角色卡种类 '{}' 不合法，已改用 {}",
                        Config.crateExtraCardKind, HabiCardKind.CIVILIAN.id());
                kind = HabiCardKind.CIVILIAN;
            }
            array.add(extra("card", kind.id(), Config.crateExtraCardAmount, Config.crateExtraCardWeight));
            added++;
        }
        return added;
    }

    private static JsonObject extra(String type, String cardKind, int amount, int weight) {
        JsonObject reward = new JsonObject();
        reward.addProperty("type", type);
        reward.addProperty("cardKind", cardKind == null ? "" : cardKind);
        reward.addProperty("amount", clamp(amount, 1, 100_000));
        reward.addProperty("chance", 0);
        reward.addProperty("weight", clamp(weight, 0, MAX_WEIGHT));
        reward.addProperty("maxPerOpen", 1);
        return reward;
    }

    private static int clamp(int value, int min, int max) {
        return Math.max(min, Math.min(max, value));
    }

    /**
     * 把 {@code keys} 里还没出现在 {@code skinWeights} 的条目补进去。
     *
     * @return 真正新增（或按配置强制改写）的条目数；并把"加之前是否空池"写进 {@link #wasEmptyBeforeFill}
     */
    private static int fill(JsonObject crate, List<String> keys) {
        JsonObject weights = child(crate, "skinWeights");
        if (weights == null) {
            weights = new JsonObject();
            crate.add("skinWeights", weights);
        }
        ensureQuotas(crate);

        wasEmptyBeforeFill = !hasPositive(weights) && !hasPositiveExtras(crate);

        int added = 0;
        for (String key : keys) {
            int weight = weightFor(key);
            if (weight <= 0) {
                // 权重 0 表示"这一组不投放"：直接不加条目。
                // 加一条 0 权重进去会让宿主把箱子判成"启用了却没有正权重皮肤"而拒绝整份配置。
                continue;
            }
            JsonElement existing = weights.get(key);
            if (existing == null) {
                // 铁保证：这个键已经在别的箱子里出现过（服主放的位置 / 改过的权重都在那边）→
                // 我们不再往这里塞一份，避免"一个皮肤同时从两个箱子掉出来"。
                // 只有我们本次刚迁移的键（权重本就是默认值）允许在目标箱重新落地。
                if (presentAnywhere.contains(key) && !migratedKeys.contains(key)) {
                    continue;
                }
                weights.addProperty(key, weight);
                added++;
            } else if (Config.forceCrateWeights && existing.isJsonPrimitive() && existing.getAsInt() != weight) {
                weights.addProperty(key, weight);
                added++;
            }
        }
        if (added > 0) {
            crate.addProperty("customPool", true);
            crate.addProperty("rewardMode", "unified_pool");
            crate.addProperty("minimumSkinCount", 0);
        }
        return added;
    }

    /** 宿主 {@code validateMetadata} 要求正好五个品质键；缺了就补成"不限额"（与宿主默认一致）。 */
    private static void ensureQuotas(JsonObject crate) {
        JsonObject limits = child(crate, "outputLimits");
        if (limits == null) {
            limits = new JsonObject();
            crate.add("outputLimits", limits);
        }
        for (String quality : QUOTAS) {
            if (limits.has(quality)) {
                continue;
            }
            JsonObject limit = new JsonObject();
            limit.addProperty("period", "weekly");
            limit.addProperty("limit", -1);
            limits.add(quality, limit);
        }
    }

    /** 补齐宿主强制的三个字段（只在这些箱子确实要被写入时调用）。 */
    private static void normalizeRequired(JsonObject crate) {
        if (crate == null) {
            return;
        }
        crate.addProperty("customPool", true);
        crate.addProperty("rewardMode", "unified_pool");
        crate.addProperty("minimumSkinCount", 0);
    }

    private static int weightFor(String key) {
        int weight = key.startsWith(HAT_TYPE + "/") ? Config.crateWeightHat : Config.crateWeightWeapon;
        if (weight < 0) {
            return 0;
        }
        return Math.min(weight, MAX_WEIGHT);
    }

    private static boolean hasPositive(JsonObject weights) {
        for (Map.Entry<String, JsonElement> entry : weights.entrySet()) {
            JsonElement value = entry.getValue();
            if (value != null && value.isJsonPrimitive() && value.getAsInt() > 0) {
                return true;
            }
        }
        return false;
    }

    private static boolean hasPositiveExtras(JsonObject crate) {
        JsonElement extras = crate.get("extraRewards");
        if (extras == null || !extras.isJsonArray()) {
            return false;
        }
        for (JsonElement element : extras.getAsJsonArray()) {
            if (element != null && element.isJsonObject()) {
                JsonElement weight = element.getAsJsonObject().get("weight");
                if (weight != null && weight.isJsonPrimitive() && weight.getAsInt() > 0) {
                    return true;
                }
            }
        }
        return false;
    }

    private static JsonObject child(JsonObject parent, String name) {
        if (parent == null) {
            return null;
        }
        JsonElement element = parent.get(name);
        return element != null && element.isJsonObject() ? element.getAsJsonObject() : null;
    }

    private static void logFailureOnce(Throwable t) {
        if (!failureLogged) {
            failureLogged = true;
            Hats.LOGGER.error("[pifu] 自动入池异常，已停用该功能；本模组的帽子/皮肤本身不受影响，"
                    + "可在 Mod Menu → 开箱管理里手工把皮肤加进奖池", t);
        }
    }
}
