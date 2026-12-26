package com.pifu;

import com.google.gson.Gson;
import com.google.gson.GsonBuilder;
import com.google.gson.JsonObject;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import net.fabricmc.loader.api.FabricLoader;

/**
 * 本模组的配置（{@code config/pifu.json}）。
 *
 * <p><b>2026-10-07 架构收敛后的瘦身</b>：收敛把"第二套机制"整批删除（自家渲染状态、自家网络、
 * 自家存档与解锁、自建帽子界面、SRE 桥、逐帧换模型），因此这些开关也一并删除 ——
 * {@code enableHats}、{@code enableMobHats}、{@code enablePlayerHats}、{@code mobHatSpawnChance}、
 * {@code hatMode}、{@code honorSreHatRules}、{@code mirrorHostEquippedHat}、{@code enableHatGui}、
 * {@code enableHatFrameAnimation}、{@code hatFrameTicksPerFrame}、{@code hatFramePingPong}。</p>
 *
 * <p><b>老配置文件不用改</b>：本类只读自己认识的键，多余的键会被忽略（想清理可以手工删掉）。
 * 装备与解锁现在完全由主 mod 负责（衣柜 / {@code /hlt skins unlock} / 开箱管理），
 * 想控制皮肤显示与动效请用主 mod 的开关与 {@code SkinAnimation} 声明。</p>
 */
public class Config {
   private static final Gson GSON = new GsonBuilder().setPrettyPrinting().create();

   /**
    * 帽子系统是否<b>只服务玩家</b>。<b>默认 true（2026-09-30 服主要求）。</b>
    *
    * <p>收敛后这条开关只剩一个作用：渲染层不再为生物画背饰（生物戴帽玩法与"击杀戴帽生物解锁"
    * 那两条链路已随自家状态机制删除，衣柜 / 开箱 / {@code /hlt skins unlock} 解锁不受影响）。
    * 设为 {@code false} 时渲染层对生物也执行（仅影响显示）。</p>
    */
   public static boolean playerOnlyHats = true;

   /**
    * 是否隐去<b>背饰</b>被别的渲染线画在头上的那一份。<b>默认 true。</b>
    *
    * <p>背景：主 mod 没有躯干锚点这个概念，所以模型里写了 {@code "hats:anchor": "body"} 的背饰
    * （8 顶）由本模组画在 {@code humanoid.body} 上；但上游那条渲染线（皮肤包 {@code HatPlayerLayer} /
    * 原版 {@code CustomHeadLayer} / 物品渲染入口）仍可能把同一件物品画到头上，于是"头上一份、身上一份"。
    * 打开时本模组取消那些头部副本（软 mixin，目标模组没装/改版自动跳过）。</p>
    *
    * <p><b>注意</b>：头饰<b>不受</b>这条影响 —— 世界里画头饰的是上游那条线，本模组一律放行
    * （2026-10-07 真机验证：早期版本在这里把头饰也取消掉，导致"头饰装备后世界里不显示"）。
    * 关掉它只影响显示，不影响解锁、奖池与其它皮肤；等主 mod 上游支持躯干锚点后，
    * 连同这条开关与背饰窄条一起删除。</p>
    */
   public static boolean hideBackAccessoriesOnHead = true;

   /**
    * 本能透视（杀手 / 多数中立的 Alt 本能）开启时，是否<b>不渲染帽子与背饰</b>。<b>默认 true。</b>
    *
    * <p>背景（2026-10-27 服主要求）：本模组的模型面数很大，全体玩家同时开本能是最卡的场景；
    * 而本能状态下客户端看到的是发光轮廓，皮肤细节本来也看不清，所以直接不画最省。
    * 判定走官方 {@code io.wifi.starrailexpress.client.SREClient#isInstinctEnabled()}
    * （见 {@link com.pifu.compat.OfficialInstinctBridge}），不需要自己读按键/角色。</p>
    *
    * <p>只影响显示：解锁、装备、衣柜预览、开箱奖池都不受影响。</p>
    */
   public static boolean hideCosmeticsInInstinct = true;

   /**
    * 哪些 MCS2 刀皮肤（{@code pifu_mcs_xxx}）走 <b>SimpleBedrockModel</b> 那条链路渲染。
    *
    * <p>默认<b>空</b>：全部走作者渲染器（{@code com.pifu.client.tacz}，带 MCS2 自己的蓄力/挥砍动作）。
    * 写进来的 id 由 {@code com.pifu.client.sbm} 接管 —— 位置/朝向与 TaCZ 完全一致，
    * 但<b>暂时没有动作</b>（静止 idle 姿态）。改完要重启客户端。</p>
    */
   public static java.util.List<String> sbmKnifeSkins = new java.util.ArrayList<>();

   /**
    * MCS2 刀（TaCZ 链路，{@code com.pifu.knife}）的<b>纯观感微调</b>，默认全 0 / 1 = 不动。
    *
    * <p>用途：实机发现"刀偏左/偏高/朝向差几度"时，<b>不用重新编译</b>，改 {@code config/pifu.json} 里
    * 的 {@code knifeTweak.thirdPerson / firstPerson} 三个数字然后重启客户端即可。改完不影响任何
    * 素材数值（geo / 动画 / display 卡一个字节都不动），只在渲染矩阵最后追加一层。</p>
    *
    * <p>单位：{@code offset} 是<b>格</b>（0.0625 = 1 像素），{@code rotation} 是<b>角度</b>，
    * {@code scale} 是<b>倍率</b>。注意第三人称那条链里有 TaCZ 的 {@code scale(-1,-1,1)} 镜像，
    * 所以第三人称下 {@code offset.x} 的正方向与屏幕上看到的左右相反（先用小值试）。</p>
    */
   public static float[] knifeThirdPersonOffset = {0.0f, 0.0f, 0.0f};

   /** 第三人称旋转微调（度，按 X→Y→Z 顺序作用于已镜像的姿势）。 */
   public static float[] knifeThirdPersonRotation = {0.0f, 0.0f, 0.0f};

   /** 第三人称缩放倍率（绕锚点缩放，默认 1）。 */
   public static float knifeThirdPersonScale = 1.0f;

   /** 第一人称平移微调（格）。 */
   public static float[] knifeFirstPersonOffset = {0.0f, 0.0f, 0.0f};

   /** 第一人称旋转微调（度）。 */
   public static float[] knifeFirstPersonRotation = {0.0f, 0.0f, 0.0f};

   /** 第一人称缩放倍率（默认 1）。 */
   public static float knifeFirstPersonScale = 1.0f;

   /**
    * 按皮肤单独微调第三人称（{@code knifeTweak.perSkin.<皮肤 id>}）。
    * 值 = {@code [offsetX, offsetY, offsetZ, rotX, rotY, rotZ, scale]}；缺省为空 = 不额外调整。
    */
   public static final java.util.Map<String, float[]> knifeTweakPerSkin = new java.util.LinkedHashMap<>();

   /**
    * 刀皮音效总开关。<b>默认 true。</b>
    *
    * <p>音效来自皮肤包动画里的 {@code sound_effects} 关键帧（例如刀出鞘的那一声）。
    * 原版刀自己的 {@code item.knife.prepare} / {@code item.knife.stab} 不受影响，也不会被本模组关闭。</p>
    */
   public static boolean knifeSounds = true;

   /** 刀皮音效音量倍率（0~1，默认 1）。 */
   public static float knifeSoundVolume = 1.0f;

   /**
    * 是否播放"出鞘 / 收刀"音效。<b>默认 true。</b>
    *
    * <p>原版刀没有对应音效，所以这一类不会和原版重叠。</p>
    */
   public static boolean knifeSoundDraw = true;

   /**
    * 是否播放"检视"音效。<b>默认 true。</b>
    *
    * <p>检视是我们自己加的 10s / 打完一刀 0.5s 之后自动触发的动作，原版刀没有，不会重叠。</p>
    */
   public static boolean knifeSoundInspect = true;

   /**
    * 是否播放"挥砍 / 攻击"音效。<b>默认 false。</b>
    *
    * <p>原因：原版刀在攻击瞬间已经播 {@code item.knife.stab}，皮肤包的挥砍音也在同一瞬间，
    * 两者叠在一起会显得"两把刀同时在砍"。想要更刀的挥砍质感就把这里改 true。</p>
    */
   public static boolean knifeSoundSwing = true;

   /** 枪械皮肤自定义音效总开关（可在皮肤背包衣柜内直接切换）。默认 true。 */
   public static boolean gunSounds = true;

   /**
    * RSH12 安魂左轮三态枪声模式：
    * 0 = 无（不播放自定义枪声，使用原版枪声）；
    * 1 = 特殊枪声（rsh12_shoot.ogg）；
    * 2 = 原型枪声（rsh12_shoot_proto.ogg）。
    */
   public static int rsh12SoundMode = 1;

   /** A-Y（pifu_ayy_deagle）自定义枪声开关。默认 true。 */
   public static boolean ayyDeagleSoundEnabled = true;



   /** Hold a bone-driven (tacz) knife -> force the camera into true vanilla first person. */
   /**
    * 是否在开服时把本模组的帽子 / 武器皮肤<b>自动写进哈比列车的开箱奖池</b>。
    *
    * <p><b>帽子按稀有度分箱</b>：白帽→木纹、蓝帽→钴蓝、紫帽→紫晶、金帽→鎏金（跟着箱子的
    * {@code tier} 字段走，服主改了箱子的品质归属，帽子归属跟着变）；
    * <b>武器皮肤按类型分箱</b>：刀→紫晶、枪→鎏金、棍→木纹、手雷→钴蓝（箱 id 见下面的
    * {@code weaponCrate*} 四项）。
    * 只补「还没出现在该箱」的条目，服主在界面上改过的权重与开关永远不会被覆盖；
    * 只有当某箱原本是空池时才顺手把它启用。早期版本把全部武器皮肤写进了紫晶箱，
    * 开服时会按类型把它们迁到各自的箱子（已经在目标箱里的条目原样不动，包括你改过的权重）。
    * 详细规则见
    * {@code com.pifu.compat.CratePoolAutoConfig}。</p>
    */
   public static boolean autoCratePool = true;

   /**
    * 是否启用「红皮名单」（{@code config/pifu-red-roster.json}，见
    * {@code com.pifu.compat.RedSkinRoster}）。<b>默认 true</b>。
    *
    * <p>打开时：每次开服扫一遍本模组注册表，把当前所有红色品质皮肤并进名单（<b>只增不删</b>），
    * 然后按名单做「红皮一律不自动入池」——品质箱、棱彩箱都不放，服主在开箱管理里手工加。
    * 已经从名单里删掉的键记进 {@code optedOut} 永久放行，开服不会自动加回来。</p>
    *
    * <p>关闭时：不读也不写名单文件，直接按运行时品质（{@code SkinQuality.RED}）过滤，
    * 效果与旧版本一致。</p>
    */
   public static boolean redRosterEnabled = true;

   /**
    * 是否用本文件里的权重<b>强制覆盖</b>已存在的奖池条目。
    * <b>默认 false</b>：更新 mod / 重启服务器都不会动你手改过的权重。
    */
   public static boolean forceCrateWeights = false;

   /**
    * 是否把全部帽子与武器皮肤也放进棱彩箱（全品质混合池）。
    * <b>默认 true</b>：棱彩箱 = 「开一箱什么都能出」，全部已注册皮肤都放（权重与分箱时相同）。
    * 想让它保持空、只靠五个品质箱分发，改成 false 即可。
    */
   public static boolean cratePoolPrismaticAllQualities = true;

   /** 自动入池时给帽子的权重（宿主默认皮肤权重就是 100）。<b>0 = 帽子不投放</b>。 */
   public static int crateWeightHat = 100;

   /** 自动入池时给刀 / 枪 / 棍 / 手雷皮肤的权重。宿主文档示例里皮肤用的是 100 与 25。<b>0 = 不投放</b>。 */
   public static int crateWeightWeapon = 100;

   /**
    * 武器皮肤<b>按类型分箱</b>：刀（{@code knife}）进哪个箱子。默认 {@code amethyst}（紫晶）。
    *
    * <p>四个 {@code weaponCrate*} 一一对应
    * {@code assets/starrailexpress/models/item/skins/<类型>/} 下的四种武器皮肤目录，
    * 取值是 {@code crates.json} 里的箱子 id：{@code woodland} 木纹 / {@code cobalt} 钴蓝 /
    * {@code amethyst} 紫晶 / {@code gilded} 鎏金 / {@code prismatic} 棱彩。
    * <b>{@code crimson}（猩红 / 红色箱）被硬性拒绝</b>：配成它只会记一条警告并回退到该类型的
    * 默认箱——本模组没有红色品质的内容，红箱不是我们该进的箱子；留空也等于用默认箱。</p>
    *
    * <p>帽子不受这四项影响，仍然按稀有度分箱（白→木纹、蓝→钴蓝、紫→紫晶、金→鎏金）；
    * 棱彩箱照旧「什么都有」。想改某个箱子的归属，改这里即可（改完重启服务器生效）。</p>
    */
   public static String weaponCrateKnife = "amethyst";

   /** 枪（{@code revolver}）进哪个箱子。默认 {@code gilded}（鎏金）。 */
   public static String weaponCrateRevolver = "gilded";

   /** 棍（{@code bat}）进哪个箱子。默认 {@code woodland}（木纹）。 */
   public static String weaponCrateBat = "woodland";

   /** 手雷（{@code grenade}）进哪个箱子。默认 {@code cobalt}（钴蓝）。 */
   public static String weaponCrateGrenade = "cobalt";

   /**
    * 首次自动入池时，是否同时给箱子里放「绿苹果 + 角色卡」（作者自己在文档示例与
    * 冒烟测试里用的配方：绿苹果 80 个 / 权重 30，角色卡走 {@code civilian}）。
    *
    * <p>只有<b>原本空白的箱子</b>才会加这两条；你在界面上配置过的箱子我们一条都不动。
    * 注意宿主的规则：皮肤、绿苹果、角色卡共用同一个权重池，所以它们会摊薄皮肤的概率
    * （按默认数字粗略是每条各占 0.3% 左右）。</p>
    */
   public static boolean crateExtraRewards = true;

   /** 绿苹果权重（0 = 不放绿苹果）。 */
   public static int crateExtraAppleWeight = 30;

   /** 绿苹果每次数量（1–100000）。 */
   public static int crateExtraAppleAmount = 80;

   /**
    * 角色卡种类：{@code civilian} / {@code neutral} / {@code neutral_for_killer} / {@code killer}
    * / {@code self_select} / {@code limit_break}（非法值会退回 {@code civilian} 并记一条警告）。
    */
   public static String crateExtraCardKind = "civilian";

   /** 角色卡权重（0 = 不放角色卡）。 */
   public static int crateExtraCardWeight = 30;

   /** 角色卡每次数量（1–100000）。 */
   public static int crateExtraCardAmount = 1;

   private static Path getConfigPath() {
      return FabricLoader.getInstance().getConfigDir().resolve("pifu.json");
   }

   public static void load() {
      Path path = getConfigPath();
      if (!Files.exists(path)) {
         writeDefaults(path);
      } else {
         try {
            String content = Files.readString(path);
            JsonObject root = (JsonObject)GSON.fromJson(content, JsonObject.class);
            if (root == null) {
               return;
            }

            playerOnlyHats = root.has("playerOnlyHats") ? root.get("playerOnlyHats").getAsBoolean() : true;
            hideBackAccessoriesOnHead = root.has("hideBackAccessoriesOnHead")
                    ? root.get("hideBackAccessoriesOnHead").getAsBoolean() : true;
            hideCosmeticsInInstinct = root.has("hideCosmeticsInInstinct")
                    ? root.get("hideCosmeticsInInstinct").getAsBoolean() : true;
            if (root.has("sbmKnifeSkins") && root.get("sbmKnifeSkins").isJsonArray()) {
               java.util.List<String> sbm = new java.util.ArrayList<>();
               for (com.google.gson.JsonElement entry : root.getAsJsonArray("sbmKnifeSkins")) {
                  if (entry != null && entry.isJsonPrimitive()) {
                     sbm.add(entry.getAsString());
                  }
               }
               sbmKnifeSkins = sbm;
            }
            if (root.has("knifeTweak") && root.get("knifeTweak").isJsonObject()) {
               JsonObject tweak = root.getAsJsonObject("knifeTweak");
               JsonObject third = tweakGroup(tweak, "thirdPerson");
               JsonObject first = tweakGroup(tweak, "firstPerson");
               knifeThirdPersonOffset = readVec(third, "offset", knifeThirdPersonOffset);
               knifeThirdPersonRotation = readVec(third, "rotation", knifeThirdPersonRotation);
               knifeThirdPersonScale = readFloat(third, "scale", knifeThirdPersonScale);
               knifeFirstPersonOffset = readVec(first, "offset", knifeFirstPersonOffset);
               knifeFirstPersonRotation = readVec(first, "rotation", knifeFirstPersonRotation);
               knifeFirstPersonScale = readFloat(first, "scale", knifeFirstPersonScale);
               knifeTweakPerSkin.clear();
               if (tweak.has("perSkin") && tweak.get("perSkin").isJsonObject()) {
                  for (var one : tweak.getAsJsonObject("perSkin").entrySet()) {
                     if (!one.getValue().isJsonObject()) {
                        continue;
                     }
                     JsonObject skin = one.getValue().getAsJsonObject();
                     float[] offset = readVec(skin, "offset", new float[] {0.0f, 0.0f, 0.0f});
                     float[] rotation = readVec(skin, "rotation", new float[] {0.0f, 0.0f, 0.0f});
                     float scale = readFloat(skin, "scale", 1.0f);
                     knifeTweakPerSkin.put(one.getKey(),
                             new float[] {offset[0], offset[1], offset[2], rotation[0], rotation[1], rotation[2], scale});
                  }
               }
            }

            if (root.has("knifeSounds") && root.get("knifeSounds").isJsonObject()) {
               JsonObject sounds = root.getAsJsonObject("knifeSounds");
               knifeSounds = sounds.has("enabled") ? sounds.get("enabled").getAsBoolean() : knifeSounds;
               knifeSoundVolume = readFloat(sounds, "volume", knifeSoundVolume);
               knifeSoundDraw = sounds.has("draw") ? sounds.get("draw").getAsBoolean() : knifeSoundDraw;
               knifeSoundInspect = sounds.has("inspect") ? sounds.get("inspect").getAsBoolean() : knifeSoundInspect;
               knifeSoundSwing = sounds.has("swing") ? sounds.get("swing").getAsBoolean() : knifeSoundSwing;
               gunSounds = sounds.has("gunSounds") ? sounds.get("gunSounds").getAsBoolean() : gunSounds;
               if (sounds.has("rsh12SoundMode")) {
                  try {
                     rsh12SoundMode = Math.floorMod(sounds.get("rsh12SoundMode").getAsInt(), 3);
                  } catch (RuntimeException ignored) {
                     rsh12SoundMode = 1;
                  }
               }
               if (sounds.has("ayyDeagleSoundEnabled")) {
                  ayyDeagleSoundEnabled = sounds.get("ayyDeagleSoundEnabled").getAsBoolean();
               }
            }

            autoCratePool = root.has("autoCratePool") ? root.get("autoCratePool").getAsBoolean() : true;
            redRosterEnabled = root.has("redRosterEnabled") ? root.get("redRosterEnabled").getAsBoolean() : true;
            forceCrateWeights = root.has("forceCrateWeights") ? root.get("forceCrateWeights").getAsBoolean() : false;
            cratePoolPrismaticAllQualities = root.has("cratePoolPrismaticAllQualities")
                    ? root.get("cratePoolPrismaticAllQualities").getAsBoolean() : true;
            crateWeightHat = root.has("crateWeightHat") ? root.get("crateWeightHat").getAsInt() : 100;
            crateWeightWeapon = root.has("crateWeightWeapon") ? root.get("crateWeightWeapon").getAsInt() : 100;
            if (root.has("weaponCrateKnife")) {
               weaponCrateKnife = root.get("weaponCrateKnife").getAsString();
            }
            if (root.has("weaponCrateRevolver")) {
               weaponCrateRevolver = root.get("weaponCrateRevolver").getAsString();
            }
            if (root.has("weaponCrateBat")) {
               weaponCrateBat = root.get("weaponCrateBat").getAsString();
            }
            if (root.has("weaponCrateGrenade")) {
               weaponCrateGrenade = root.get("weaponCrateGrenade").getAsString();
            }
            crateExtraRewards = root.has("crateExtraRewards") ? root.get("crateExtraRewards").getAsBoolean() : true;
            crateExtraAppleWeight = root.has("crateExtraAppleWeight") ? root.get("crateExtraAppleWeight").getAsInt() : 30;
            crateExtraAppleAmount = root.has("crateExtraAppleAmount") ? root.get("crateExtraAppleAmount").getAsInt() : 80;
            if (root.has("crateExtraCardKind")) {
               crateExtraCardKind = root.get("crateExtraCardKind").getAsString();
            }
            crateExtraCardWeight = root.has("crateExtraCardWeight") ? root.get("crateExtraCardWeight").getAsInt() : 30;
            crateExtraCardAmount = root.has("crateExtraCardAmount") ? root.get("crateExtraCardAmount").getAsInt() : 1;
         } catch (Exception e) {
            Hats.LOGGER.error("Failed to load config, using defaults", e);
         }
      }
   }

   public static void save() {
      writeDefaults(getConfigPath());
   }

   private static void writeDefaults(Path path) {
      JsonObject root = new JsonObject();
      root.addProperty("playerOnlyHats", playerOnlyHats);
      root.addProperty("hideBackAccessoriesOnHead", hideBackAccessoriesOnHead);
      root.addProperty("hideCosmeticsInInstinct", hideCosmeticsInInstinct);
      com.google.gson.JsonArray sbm = new com.google.gson.JsonArray();
      for (String id : sbmKnifeSkins) {
         sbm.add(id);
      }
      root.add("sbmKnifeSkins", sbm);
      JsonObject tweak = new JsonObject();
      tweak.add("thirdPerson", writeTweakGroup(knifeThirdPersonOffset, knifeThirdPersonRotation, knifeThirdPersonScale));
      tweak.add("firstPerson", writeTweakGroup(knifeFirstPersonOffset, knifeFirstPersonRotation, knifeFirstPersonScale));
      JsonObject perSkin = new JsonObject();
      for (var one : knifeTweakPerSkin.entrySet()) {
         float[] v = one.getValue();
         perSkin.add(one.getKey(), writeTweakGroup(
                 new float[] {v[0], v[1], v[2]}, new float[] {v[3], v[4], v[5]}, v[6]));
      }
      tweak.add("perSkin", perSkin);
      root.add("knifeTweak", tweak);
      JsonObject sounds = new JsonObject();
      sounds.addProperty("enabled", knifeSounds);
      sounds.addProperty("volume", knifeSoundVolume);
      sounds.addProperty("draw", knifeSoundDraw);
      sounds.addProperty("inspect", knifeSoundInspect);
      sounds.addProperty("swing", knifeSoundSwing);
      sounds.addProperty("gunSounds", gunSounds);
      sounds.addProperty("rsh12SoundMode", rsh12SoundMode);
      sounds.addProperty("ayyDeagleSoundEnabled", ayyDeagleSoundEnabled);
      root.add("knifeSounds", sounds);
      root.addProperty("autoCratePool", autoCratePool);
      root.addProperty("redRosterEnabled", redRosterEnabled);
      root.addProperty("forceCrateWeights", forceCrateWeights);
      root.addProperty("cratePoolPrismaticAllQualities", cratePoolPrismaticAllQualities);
      root.addProperty("crateWeightHat", crateWeightHat);
      root.addProperty("crateWeightWeapon", crateWeightWeapon);
      root.addProperty("weaponCrateKnife", weaponCrateKnife);
      root.addProperty("weaponCrateRevolver", weaponCrateRevolver);
      root.addProperty("weaponCrateBat", weaponCrateBat);
      root.addProperty("weaponCrateGrenade", weaponCrateGrenade);
      root.addProperty("crateExtraRewards", crateExtraRewards);
      root.addProperty("crateExtraAppleWeight", crateExtraAppleWeight);
      root.addProperty("crateExtraAppleAmount", crateExtraAppleAmount);
      root.addProperty("crateExtraCardKind", crateExtraCardKind);
      root.addProperty("crateExtraCardWeight", crateExtraCardWeight);
      root.addProperty("crateExtraCardAmount", crateExtraCardAmount);

      try {
         Files.createDirectories(path.getParent());
         Files.writeString(path, GSON.toJson(root));
      } catch (IOException e) {
         Hats.LOGGER.error("Failed to write config", e);
      }
   }

   public static void reload() {
      load();
   }

   /** {@code knifeTweak} 下的一个分组；缺字段时给空对象（读取端会退回默认值）。 */
   private static JsonObject tweakGroup(JsonObject parent, String name) {
      if (parent != null && parent.has(name) && parent.get(name).isJsonObject()) {
         return parent.getAsJsonObject(name);
      }
      return new JsonObject();
   }

   private static float[] readVec(JsonObject group, String key, float[] fallback) {
      if (group == null || !group.has(key) || !group.get(key).isJsonArray()) {
         return fallback;
      }
      com.google.gson.JsonArray array = group.getAsJsonArray(key);
      float[] out = {fallback[0], fallback[1], fallback[2]};
      for (int i = 0; i < 3 && i < array.size(); i++) {
         try {
            out[i] = array.get(i).getAsFloat();
         } catch (RuntimeException ignored) {
            out[i] = fallback[i];
         }
      }
      return out;
   }

   private static float readFloat(JsonObject group, String key, float fallback) {
      if (group == null || !group.has(key)) {
         return fallback;
      }
      try {
         return group.get(key).getAsFloat();
      } catch (RuntimeException ignored) {
         return fallback;
      }
   }

   private static JsonObject writeTweakGroup(float[] offset, float[] rotation, float scale) {
      JsonObject group = new JsonObject();
      com.google.gson.JsonArray o = new com.google.gson.JsonArray();
      com.google.gson.JsonArray r = new com.google.gson.JsonArray();
      for (int i = 0; i < 3; i++) {
         o.add(offset[i]);
         r.add(rotation[i]);
      }
      group.add("offset", o);
      group.add("rotation", r);
      group.addProperty("scale", scale);
      return group;
   }
}
