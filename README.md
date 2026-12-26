# pifu（哈比列车帽子与皮肤包）

Fabric 1.21.1 模组，mod id **`pifu`**。把 **Astryxion's Hats** 的全部帽子与 **Efikt 投稿的武器皮肤**
适配到 **哈比列车抽奖补齐**（`habitrain_lottery`）的 **皮肤 API v3** 上。

| 项 | 值 |
| --- | --- |
| mod id | `pifu` |
| 目标宿主 | `habitrain_lottery >= 1.3.0`（皮肤 API v3） |
| 内容 | **349 顶帽子**（type `hat`）+ **32 套武器皮肤**（刀 18 / 枪 8 / 棍 5 / 手雷 1） |
| 帽子物品 | `hats:<id>`（沿用移植版命名空间，资源一字节未改） |
| 武器皮肤模型 | `starrailexpress:item/skins/<类型>/<id>` |
| 产物 | `build/libs/pifu-1.21.1-1.0.0.jar`（工作区同步到 `dist/`） |

---

## 1. 构建

先用工作区的 `build-all` 按顺序发布上游到 Maven Local。单仓构建需 Java 21，非 Windows 平台还需 PowerShell 7（`pwsh`）。

```bash
./gradlew build --no-daemon
```

Windows 使用 `.\gradlew.bat build --no-daemon`。构建会执行六项 `verifyPifu*` 检查，生成发布包并归集到工作区 `dist/`。

- 从 Maven 解析 `com.habitrain.lottery:habitrain_lottery:1.3.0:api`，编译版本在 `gradle.properties` 的 `lottery_version` 声明。
- 将 `simplebedrockmodel-fabric-2.3.0.1+mc1.21.1.jar` 和其中 `META-INF/jars/mae-1.1.1.jar` 的副本放在工作区 `shared-libs/`，也可用 `-PappletrainSharedLibs=<dir>`、`APPLETRAIN_SHARED_LIBS` 或本仓 `libs/`。两者只用于编译。

### 客户端 / 服务端都要装

```text
mods/
  pifu-1.21.1-1.0.0.jar
  habitrain_lottery-1.3.0.jar
  star_rail_express-5.0.0.jar
  habitrain_core-2.1.2.jar
```

帽子皮肤由 `habitrain_lottery_skins` 入口点在**两端各注册一次**，顺序必须一致：
只装服务端会出现「衣柜里看得见、但是缺失资源不能装备」，只装客户端则服务端目录里没有这些皮肤。

---

## 2. 这一版做了什么（v2 → v3 适配清单）

### 2.1 皮肤注册升级到 v3

| 项 | 旧（1.1.18 / API v2） | 现在（1.1.43 / API v3） |
| --- | --- | --- |
| 定义结构 | `(type, id, color, model, lotteryPlacements)` | `(type, id, color, model, quality)` |
| 稀有度 | 只有一个 int 颜色（`qualityColor`） | 新增 `.quality(SkinQuality)`：帽子稀有度 → 白/蓝/紫/金/**红**（COMMON/UNCOMMON/RARE/EPIC/**MYTHIC**；红色 = 手工发放，不进任何箱子） |
| 奖池声明 | `addToPool` / `includeInDefaultPools` | **已从 API 移除**；本模组本来就不声明奖池，无影响 |
| 模型默认位置 | `starrailexpress:...` | `habitrain_lottery:item/skins/<type>/<id>`（仓库内不存在）→ 必须显式 `.model(...)` |
| 注册失败语义 | 无回滚 | 抛异常会**回滚整个 provider**；本模组逐顶 `try/catch`，一顶撞 id 不会让 349 顶一起消失 |
| 版本声明 | `custom.skin_api.version = 2`、`depends >= 1.1.18` | `version = 3`、`depends habitrain_lottery >= 1.3.0` + `habitrain_lottery_skin_api: "*"` |

### 2.2 删掉的「已经不存在」的集成（都是主模组 1.1.43 里没有的东西）

| 删掉的 | 原因 |
| --- | --- |
| `compat/LotteryAutoConfig.java`、`compat/LotteryEntries.java` | 依赖 `LotteryConfigService` / `PoolConfigModels` / `SkinsQualityConfig` / `LotteryManagerBridge`——这些类在 1.1.43 里**全部不存在**；而且 `LegacyConfigRetirement` 会在开服时把 `pools.json`、`skins_quality.json` 当过期文件删掉，旧设计整体失效 |
| `mixin/sre/LotteryPoolHatMixin.java` | 混入的上游 `LotteryManager$LotteryPool` 链路自 1.1.27 基线起已无消费者（宿主 CHANGELOG 与 `AccountCoinRewardMixin` 注释都写明） |
| `mixin/sre/PoolCoverLookupHatCoverMixin.java` | 目标类 `com.habitrain.lottery.client.PoolCoverLookup` 在 1.1.43 里**已删除** |
| `mixin/sre/LootScreenUtilsHatIconMixin.java`、`TextureWidgetHatIconMixin.java`、`compat/HatLootIcons.java` | 服务于上游已退役的抽奖结果页图标；宿主的开箱界面直接按「皮肤定义 + 物品组件」渲染模型，不需要构建期离线图标 |
| `assets/hats/textures/gui/loot/hat_pool_cover.png` | 只剩上面那个死 mixin 在用 |
| `build.gradle` 的 `generateSreHatIcons` 任务（349 张图标） | 同上；去掉后构建更快、jar 更小 |
| `Config` 里 11 个抽奖相关开关（`autoHatPool*`、`hatPool*`、`customHatPoolCover`、`lootUiItemIcons`、`forcePoolSettings`） | 对应宿主类与界面都已不存在 |

> 帽子现在怎么发给玩家：在宿主的**开箱管理界面**里给箱子奖池加 `skin.hat/<id>` 条目并设权重
> （编辑器会遍历已注册目录），或用命令 `/hlt skins unlock <玩家> hat <id>`，或走邮件附件。
> 奖池由服务端 CrateConfigurationApi 读取和写回，沿用宿主的校验、版本冲突检测和持久化流程。

### 2.3 新增：哈比列车衣柜 ↔ 头顶帽子 双向同步

宿主只提供「目录 / 解锁 / 装备状态 / 物品组件」，**不提供世界里的帽子渲染层**
（宿主自己的审核文档写明虚拟帽子渲染由皮肤包提供）。本模组自带头部渲染层，
但它的状态是另一套数据，所以新增了 `compat/HabiEquipBridge.java`：

```text
衣柜 → 头顶（默认开启）
  服务端每 tick 读一次 HabiSkinPlayerApi.equipped(uuid, "hat")
  只在「值发生变化」时写入本模组的帽子状态并广播（PacketSyncHatPart）
  衣柜里没有本模组的帽子 → 头顶那顶被摘下（包括本模组存档里残留的旧帽子，见 2.4）
  衣柜里那顶属于别的皮肤包 → 本模组不画，留给宿主自己的渲染层（见 2.4 第 4 条）

头顶 → 衣柜
  玩家在本模组帽子界面（默认按键 H）换帽子时，同步调用 HabiSkinPlayerApi.equip(...)
  宿主拒绝（该皮肤未解锁 / 未注册）时静默放弃，并记下宿主的「真实」值，
  下一次轮询不会把玩家刚选的帽子改回去
```

开关：`config/pifu.json` 的 `mirrorHostEquippedHat`（默认 `true`）。
关掉后两条装备线完全独立。

渲染优先级也相应调整（`HatManager.getHatStack`）：
**本模组自己的状态（衣柜镜像 + 本模组界面）→ 老版本装备线（只有新线不可用时才回退）→ 实体头部槽的物品**。
旧版是 SRE 面板优先，会让衣柜装备的帽子被 SRE 的「没装备」覆盖掉。

### 2.4 修复：老版本（hat 时期）装备的帽子会保留在新版本，和衣柜那顶同时戴在头上（2026-09-30）

**症状**（玩家实际报告 + 生产服日志）：`换帽子的时候可以带两个，一个老版本的、一个新版本的`。
日志里能看到同一批玩家反复被摘帽（09-29 `衣柜里没有装备帽子 → 已摘下头顶残留的 hats:xiaoyan_witch_hat
（SUKURACCCC）`／`rgbdragonskull（GGQW）`／`galaxy_spark（yabo_55）`），而 09-30 的聊天里
玩家仍在讨论"我看他还是猪头""猪头换回来"——说明老版本那顶帽子并没有真的消失。

**根因**：新版本里唯一的权威装备入口是衣柜，但它把老版本的两条装备线**留在了渲染路径里**：

| 老版本（hat 时期）的装备线 | 数据 | 新版本里还在做什么 |
| --- | --- | --- |
| 本模组自带帽子界面（现在只读、按键也默认不注册） | `hats_hat_data_v2` 的 `EquippedHat` | 每次登录都被 `HatLoginHandler.rehydrateRenderState` **回灌**进渲染状态 |
| SRE 帽子面板（API v2 时代） | `SREPlayerSkinsComponent.equippedSkins.hat` | `HatManager.getHatStack` 的**优先级 2 回退**（`SreHatRenderHook` → `getDisplayedHatSkinName`） |

而衣柜那一顶是**宿主自己**的 `habitrain_skins` `HatPlayerLayer` 画的（它读宿主装备状态）。
于是只要老版本那一顶还在（或衣柜那顶属于别的皮肤包、本模组镜像不了——例如实测撞 id 的
`hat/traffic_cone`、宿主自己的 `spring_hat`），玩家头上就是两顶：一顶本模组画的（老版本），
一顶宿主画的（衣柜），衣柜里怎么换都只能换掉其中一顶。

**修法**（衣柜成为唯一权威来源，老版本两条线整体退场）：

1. 渲染状态新增一个「衣柜线已知」标记（`HatPart#isHostLineKnown`，随 `PacketSyncHatPart` 两端同步）：
   `HabiEquipBridge` 一旦从宿主读到过装备状态就置位；
2. `HatManager.getHatStack` 的**老版本回退只在"新线不可用"时才生效**——衣柜给出过答案就不再回退，
   所以 SRE 面板时代装备的帽子不会再冒出来；
3. `HatLoginHandler.rehydrateRenderState` 在衣柜线可用时**不再回灌** `hats_hat_data_v2` 的旧帽子
   （服务器把 `mirrorHostEquippedHat` 关掉、或宿主皮肤 API 不可用时，行为与改动前完全一致）；
4. `HabiEquipBridge` 只镜像**本模组真注册上的**皮肤 id（`PifuSkinRegistrar` 逐顶记账）。
   撞 id 时宿主目录里那一条属于对方，镜像过来会画成**本模组的模型**撞上对方的模型 = 同一顶帽子两份；
5. 一顶帽子只由一条渲染线画：`BackAccessoryHeadGuard` 的判定从「躯干锚点背饰」放宽到
   **本模组画的所有帽子**，`habitrain_skins` 那一层被取消（别人的帽子仍然放行、由它自己画）；
   原版 `CustomHeadLayer` 里头部槽位的 `hats:` 残留也一并隐去。

**回归防护**：`tools/Test-PifuJar.ps1` 新增 8 条字节码断言（见 §6.1），钉住上面 5 条：
衣柜线标记的读写与同步、`HatManager` 对该标记的判断、登录回灌的门禁、
注册记账（`isOwnHatSkin` / `hasRecordedHatSkins`）在桥接里的使用、两条去重 mixin 的接线。

### 2.5 顺手修掉的两个移植版缺陷

1. **重启后帽子消失**：渲染用的 `HatPart` 是纯内存表，而「装备了哪顶帽子」存在
   `hats_hat_data_v2` 存档里，旧代码**从没有任何地方从存档恢复它**。
   现在玩家进入时会用存档里的 `EquippedHat` 回灌内存表（`HatLoginHandler.rehydrateRenderState`）。
2. **后来者看不到先登录玩家的帽子**：同步其它玩家时旧代码用 `HatPartCapability.get()`，
   对方本局还没写过帽子就会把「没帽子」发出去。改成 `getOrCreate`。

### 2.6 新增：开箱奖池自动写入（「装了就自动进箱子」）

主模组 1.1.43 的开箱奖池**只能**由管理界面或停服手改 `crates.json` 写入：皮肤 API v3 已移除奖池注册方法，
`/hlt` 也没有任何改权重的子命令。为了做到「把 pifu 丢进 mods 就自动出现在箱子里」，
新增了 `com.pifu.compat.CratePoolAutoConfig`：在**第一个服务端 tick** 执行一次，把本模组皮肤写进奖池
（**帽子按稀有度分箱，武器皮肤按武器类型分箱**——见 5.2）。

它的行为有四条硬保证，全部由 `tools/Test-CratePoolWrite.ps1` 的 58 项离线行为断言覆盖：

- **只增不改**：只补「本模组皮肤里还没出现在该箱」的条目；服主改过的权重、抽取次数、重复策略、
  产出配额、启用状态一律原样保留（想强制覆盖才开 `forceCrateWeights`）。
- **只在空池上启用箱子**：只有当某箱原本没有任何正权重条目时才顺手启用它（否则新世界六个内置箱
  全是停用空池，装了 mod 也开不出东西）；服主配置过的箱子即便被停用也不碰。
- **按类型归位（迁移）**：早期版本把**全部**武器皮肤塞进了紫晶箱。现在每次开服会把本模组注册的
  武器皮肤从「不是它的目标箱」的内置品质箱里搬到目标箱（已经在目标箱里的条目原样不动）；
  猩红箱（`crimson`）被硬性拒绝：配置指向它只会记一条警告并回退到该类型的默认箱。
  别的皮肤包/宿主的条目（例如 `habitrain_skins` 的 `knife/emerald_claw`）与棱彩箱一条都不动，
  整个过程幂等（第二次开服不再写盘）。
- **走宿主自己的校验**：调用宿主 `CrateService.applyConfigJson(...)`，逐箱校验 + 原子写盘 + 刷新运行期目录；
  校验不过就整体回滚，我们什么都没改。全过程 `try/catch(Throwable)`，出问题只记一条日志，不影响游戏。

> 这是本模组**唯一**一处引用主模组非 `api` 包的代码（`com.habitrain.lottery.crate.CrateService`）。
> 它被包在异常保护里，并且自检会在字节码里断言这个依赖，主模组将来改了这个类会立刻在自检里暴露。

### 2.7 修复：启动崩溃（zipfs，2026-09-28 客户端报告）

实测崩溃日志（`Initializing game`，游戏完全起不来）：

```text
java.lang.RuntimeException: Could not execute entrypoint stage 'main' due to errors, provided by 'pifu' at 'com.pifu.Hats'!
Caused by: java.lang.RuntimeException: Failed to auto register hats
	at com.pifu.common.registry.HatItemRegistry.autoRegisterHats(HatItemRegistry.java:64)
Caused by: java.nio.file.FileSystemAlreadyExistsException
	at jdk.zipfs/jdk.nio.zipfs.ZipFileSystemProvider.newFileSystem(ZipFileSystemProvider.java:101)
	at com.pifu.common.registry.HatItemRegistry.getResourcePath(HatItemRegistry.java:73)
```

**根因**：`jdk.zipfs` 规定同一个 jar URI 只能存在一个 `FileSystem`。Fabric 的
`ModContainer.findPath(...)` 会打开并**缓存（且永不关闭）**模组 jar 的文件系统；
宿主 `habitrain_lottery` 的 `onInitialize` 先执行（mod id 排序在前）并调用了本模组的皮肤注册器，
于是 pifu.jar 的 zipfs 已被缓存；随后 `Hats.onInitialize` 里 `HatItemRegistry` 又对同一个 URI 调
`FileSystems.newFileSystem(...)` → 抛异常 → main 入口点整体失败。
（旧移植版的注册器用"先 `getFileSystem` 复用、只有自己创建才关闭"的写法，所以没暴露这个坑；
本次把注册器换成 `findPath` 时把它重新引入了。）

**修法**：资源目录解析统一收进 `com.pifu.common.registry.ModResources`，全模组只有这一处碰 zipfs：
① 优先用 Fabric 的容器视图（按模组 jar 缓存唯一实例，且只在本模组自己的 jar 里找）；
② 兜底走 classloader 时**先 `getFileSystem` 复用**，只有确实不存在才 `newFileSystem`，并**故意不关闭**。
`HatItemRegistry` 与 `PifuSkinRegistrar` 都改为只调 `ModResources.resolveDir(...)`。

**回归防护**：`tools/Test-ModResources.ps1` 用真的 `ModResources` 复现"别人已经打开同一个 jar"的场景——
先证明裸 `newFileSystem` 确实会抛 `FileSystemAlreadyExistsException`（重现崩溃机制），
再断言修复后的解析器不抛异常、能正确列出目录；`Test-PifuJar.ps1` 另外在**字节码层面**断言
全部 `com/pifu/**` 里**只有 `ModResources`** 引用了 `newFileSystem`。

### 2.8 修复：衣柜显示"缺少资源"（particle 粒子贴图，2026-09-28 实测）

症状：衣柜里 **254 顶帽子 + 15 套武器皮肤**被标成"缺少资源"、无法装备，但日志里
`Failed to load model` / `Using missing texture` **一条都没有**（模型与贴图其实都加载成功）。

**根因在宿主的判定方式**：`SkinClient.isMissing(BakedModel)` 用**粒子贴图**判断模型是否存在——

```java
TextureAtlasSprite particle = model.getParticleIcon();
if (particle == null) return false;                  // 永远不会触发
return MissingTextureAtlasSprite.getLocation().equals(particle.contents().name());
```

而 Minecraft 的 `BakedModel#getParticleIcon()` **从不返回 null**：模型没有声明 `particle` 贴图时，
它返回的正是 missingno 精灵。于是"没写 `particle`"= 被判缺失 = 衣柜拒绝装备。

实测数据的完美分离（本模组客户端自检 `SkinModelDiagnostic` 打印，进世界后 15 秒）：

| 内容 | 有 `particle` | 无 `particle` |
| --- | --- | --- |
| 帽子 | 94 可用 / **0 不可用** | **0 可用** / 254 不可用 |
| 武器皮肤 | 12 可用（另有 5 套从 `wathe:` 父模型继承到 particle，也可用） | 15 不可用 |

上游原始模型（`.hats_decompile`）也只有 93/336 带 `particle` —— 旧宿主没有这个判定，
所以这个问题是**换到 1.1.43 之后才暴露**的移植期遗漏。

**修法**：`tools/Add-MissingParticle.ps1` 给所有"有 `textures` 段但没有 `particle`"的模型补上
`"particle": "<它自己的第一张贴图>"`（纯文本插入，其余字节不动）。共改 **304 个文件**
（264 帽子 + 40 武器模型），改动前的整包备份在 `E:\pifu\临时\models-before-particle`。
改完后：766 个模型 JSON 全部合法，离线预测 **380/380** 通过衣柜判定。

**回归防护**：`Test-PifuJar.ps1` 新增断言——每个模型必须**自己声明 `particle` 或从本包祖先继承**；
豁免只有 `hats:item/hatparent`、`hatparent2`、`haticon`、`simplehats_icon`（黑名单根父模型，只有
`display`、本来就不作为皮肤注册）与 `efikt_lei`（无 `textures` 段、无 png，已在
`PifuSkinRegistrar.EXCLUDED_SKINS`）。同一批还加了"工具脚本不得给 PowerShell 只读自动变量赋值"
（`$pid`/`$home`/`$host` 这类坑会让脚本在某个分支上静默失败）。

### 2.9 重新入库两顶一一的帽子（2026-09-30，机械修复 + 服主授权）

`pifu_burger`（汉堡）与 `pifu_external_brain`（外置大脑）在 09-29 那批 17 顶里**入库失败了**，
作者重新发来后按"先报告、由服主决定"的规矩逐项体检，服主授权后做了 7 项机械修复再入库：

| # | 文件 | 问题（报告模式实测） | 处理 | 代价 |
| --- | --- | --- | --- | --- |
| 1 | 汉堡 | 元素 2/3 是 **Bedrock 多轴欧拉写法** `{x,y,z}`（`z:-180`、`y:90`），1.21.1 报 `Missing axis` → 整模失败 | `Fix-1211ModelFormat.ps1 -Apply`（90° 倍数精确烘进几何） | 无损 |
| 2 | 汉堡 | 元素 5 角度 **−7.5°** | `Snap-RotationAngles` 那套逻辑（同一工具里）→ 0 | 有损 7.5° |
| 3 | 外置大脑 | 元素 1/4/5/6 角度 **−5 / 2.5 / −10 / 5** | 同上 → 0 | 有损 ≤10° |
| 4 | 汉堡 | `display.on_shelf`（非原版上下文） | 剥离该键 | 无损 |
| 5 | 外置大脑 | `textures` 三槽**同一个占位值** `block/texture`（入库脚本按"不同值"计数 → 会把 3 张图压成 1 张） | 先改成 3 个不同占位值，再按 `#0/#1/#2` 顺序映射 3 张 PNG | 无损 |
| 6 | 外置大脑 | **缺 `particle`**（衣柜会判"缺少资源"、禁止装备） | `Add-MissingParticle.ps1 -Apply` | 无损 |
| 7 | 外置大脑 | `外置大脑3.png` 是 **16×16**，另两张 64×64 | 最近邻放大到 64×64（UV 相对位置不变） | 无损 |

汉堡的**越界坐标作者已经自己修好了**：09-29 的日志是
`Failed to load model hats:models/item/pifu_burger.json` → `'from' specifier exceeds the allowed
boundaries: (-22, 0, -15)`（旧文件 −22..28）；新文件 −7.485..26.614 已合规。

入库参数沿用 09-29 那批 manifest 定下的（**id 与显示名不变**）：`UNCOMMON`、中文名带「（一一投稿）」——
顺带避开与原版 `burgerhat`「汉堡」**撞名**（否则衣柜里两个同名帽子）。
三张贴图的槽位对应关系按文件名 1/2/3 → `#0/#1/#2` 处理（作者若要换顺序，改 3 个 PNG 的传参顺序重跑
`add-hat.ps1` 即可）。

**顺带修掉一个工具坑**：`Add-MissingParticle.ps1` 的汇总行用
`$file.FullName.Substring($resRoot.Length + 1)` 打印相对路径，**路径在工程外（暂存目录）时会抛
`ArgumentOutOfRangeException`**（写入已经完成，只是最后一行崩、退出码变 1）。现在改成：
在资源根之下才裁前缀，否则打印完整路径。**教训同 §6.1 的纯 ASCII 断言**：修复脚本的注释里
写中文路径字面量会让"工具必须纯 ASCII"那条断言直接红——这次就是这样被抓出来的。

### 2.10 修复：衣柜（N 键）预览模型上同时出现两顶帽子（2026-09-30）

**症状**：N 键打开的衣柜里，帽子页右侧那个玩家模型，**不点装备也会有预览**；此时模型上出现
**两顶帽子**——"身上正戴着的那顶" + "正在预览的那顶"。世界里正常（实际玩家身上只有一顶）。

**根因**：宿主的预览就是把**本地玩家本体**画进 GUI 框里（`client/gui/PlayerPreview`），它会：
1. 临时把本地玩家的**头部槽**换成「正在预览的那顶帽子」——那份由**原版头部层**画出来
   （模型由宿主的 `IndependentSkinRendererMixin` 在 `ItemRenderer` 边界按皮肤组件换掉）；
2. 打开 `SREClientConfig.instance().hideAllHats`，注释原话：
   *suppress the upstream hat layer while previewing so a worn hat cannot overlap the hat being
   previewed*（预览时压住上游帽子层，免得身上戴的那顶和预览那顶重叠）。

`habitrain_skins` 的 `HatPlayerLayer` 与 SRE 自己那条帽子线**都读这个开关**会闭麦，
**只有本模组的 `HatRenderLayer` 没读它**——于是预览模型上我们照旧画「身上那顶」，加上原版头部层
画的「预览那顶」，就是两顶。

**修法**（新增 `compat/HatHidingSwitch`，纯反射读上述开关，与 `SreHatClientBridge` 同一套
fail-open 风格——SRE 不在/改版就返回 `false`，行为与改动前一致）：

1. `HatRenderLayer` 在该开关为真时**整层不画**；
2. `BackAccessoryHeadGuard` 的两条去重判定在该开关为真时**一律退让**：那时头部槽里那份正是
   「正在预览的帽子」，必须留给原版头部层画，否则预览会变成"什么帽子都没有"。

顺带的好处：SRE 客户端设置里那个「**隐藏所有帽子**」选项对本模组的帽子同样生效，
与另外两条帽子线行为一致（预览结束后宿主会把开关恢复，世界内显示不变）。

**回归防护**：`Test-PifuJar.ps1` 新增 4 条断言（helper 在包里、读的是 SRE 配置的 `hideAllHats`
字段、渲染层认它、去重逻辑认它）。

**真机验证**：N 键 → 帽子页 → 右侧模型上只应有「正在预览的那顶」；换一顶预览、切到"不戴帽子"、
关掉界面回到世界，三种情况都不能出现两顶或帽子消失。

> 未做的相邻项：SRE 的另一个开关 `showOwnHatOnly`（只看自己的帽子）本模组**暂未**接入——
> 我们的帽子层目前对所有玩家都画。要接的话和本节同一套做法，说一声即可。

### 2.11 技能适配重接（伪装 / 固定皮肤 / 跟随显示身份 / 只看自己 / 大厅）+ 帽子系统改为只服务玩家（2026-09-30）

**背景**：老版本（`hats` / 皮肤 API v2）的渲染第一档就是 `SreHatRenderHook.resolve` →
SRE 的 `HatEquipmentApi.getDisplayedHatSkinName(player)`，于是"隐身 / 伪装 / 固定皮肤 /
跟随显示身份 / 只看自己的帽子 / 大厅不显示"这些规则**全部免费继承**。v2→v3 换成衣柜权威源、
以及 §2.4 把 SRE 回退收窄成"衣柜线不可用时才生效"之后，这条通道基本不再走 → 上述适配**一起失效**：
伪装 / 变形 / 窃皮的人头上会照旧显示**本人那顶**帽子，等于当场拆穿身份（对局信息泄露）。

**做了什么**（全部 fail-open：SRE / noellesroles 缺失或改版时该条自动失效，行为退回改动前）：

1. 新增 `compat/SreHatRules`（客户端，纯反射 + 缓存）：把显示规则收成**唯一入口**
   `resolveDisplayedHat(entity)`，顺序为
   *镜面倒影→源玩家 → `hideAllHats` → 旁观 / 隐身 → （`honorSreHatRules` 关则到此为止）→
   `showOwnHatOnly` / 大厅 → 伪装 / 固定皮肤 → 显示身份（`resolveDisplayedOwnerUuid`）那位的帽子*。
2. `HatRenderLayer` 与 `BackAccessoryHeadGuard` 都改走这个入口——**只有"我们确实会画这一顶"时才取消
   对方那一份**，否则会出现"我们取消了对方、自己又不画 → 帽子整顶消失"。
3. 新增 `mixin/sre/HatEquipmentApiInvoker`：用 `@Invoker` 取 SRE 私有的
   `isConcealedByFixedSkin`（与 `habitrain_skins` 同款做法），挂在 `required:false` 的
   `pifu.sre.mixins.json` 上（注入失败只会让这条规则失效）。
4. `HatPartCapability#getForPlayerUuid` + `HatManager#getHatForOwner` / `getHatForDisplayOwner`：
   显示身份不是本人时**只认 owner 的帽子**，绝不回退成"本人那顶"（衣柜线权威时）。
5. `HatHidingSwitch` 扩展：除 `hideAllHats` 外再读 `showOwnHatOnly` 与大厅标记
   （`SRE.isLobby` / `SREClient.isInLobby`，两个都是 public static 字段）。
6. 新增两个配置：`honorSreHatRules`（默认 `true`；设 `false` = 只保留 `hideAllHats` 与隐身 / 旁观，
   一键退回改动前的行为）、`playerOnlyHats`（默认 `true`，见下）。
7. **帽子系统改为只服务玩家**（服主要求）：`HatSpawnHandler` 不再给僵尸/牛/羊等随机戴帽，
   `HatUnlockHandler` 不再因"击杀戴帽生物"解锁，渲染层也不再为生物画（世界存档里已有的生物帽子
   由 `LivingEntityTickMixin` 清掉）。**连带效果**：那条打猎玩法停用——衣柜 / 开箱 /
   `/hlt skins unlock` 解锁完全不受影响；把 `playerOnlyHats` 设回 `false` 即恢复旧玩法。

**回归防护**：`Test-PifuJar.ps1` 累计 **141 项**（§2.11 新增 13 条：SreHatRules 在包里、读 SRE 显示身份
API、读伪装配方、镜面倒影解析、invoker mixin 在包里且挂在软 mixin 配置、`honorSreHatRules` 门禁、
渲染层与去重判定共用入口、owner 取帽、`playerOnlyHats` 在生成器与解锁器里生效；§2.12 新增 4 条、§2.14 新增 4 条、§2.15 新增 3 条，见下）。

**真机验证**：见 §6.2 第 9 条；逐场景对拍清单另见 `docs/帽子技能适配-改动清单.md` 第 3 节。

### 2.12 修复：深蓝（`knife/pifu_shen_lan`）在游戏里显示不出来（2026-10-01）

**深蓝为什么看不见**：作者（折纸）交的是**一张平面立绘**（128×128，只有 8.2% 像素不透明），
Blockbench 导出的模型里**没有任何 `elements`**，父模型写成 `minecraft:item/generated`，贴图键却是编辑器里的
默认名 `"0"` —— 而 `item/generated` **只画 `layer0`**。两个错误叠加 → 模型为空，游戏里什么都画不出来
（包内其它武器皮肤都自带 `elements`，所以只有它出问题）。导入工具当时也没有"无方块模型"的处理分支，
自检只校验"面引用的贴图键存在"，空模型天然通过 → 一路进包。

**修法（已实施）**：把深蓝改成包内既有的"贴图皮"写法 —— 继承宿主武器模板的手持姿势，图走 `layer0`：

```json
{ "parent": "wathe:item/template_knife",
  "textures": { "particle": "starrailexpress:item/skins/knife/pifu_shen_lan",
                "layer0": "starrailexpress:item/skins/knife/pifu_shen_lan" } }
```

（对照组 `efikt_rulebreaker` / `efikt_ice` / `efikt_emerald` / `efikt_lava` / `efikt_toxic` 就是这套写法；
`wathe:item/template_knife` 在 `wathe-1.3.2-1.21.1.jar` 里就是 `parent: item/generated` + 一组手持姿势，
没有几何。）**代价**：深蓝是 2D 平面皮（手里是一张刀图），不是 3D 立体刀；要 3D 得请作者补几何。

**同一批排查的另一条（黑圣剑 → **黑化EX咖喱棒**，2026-10-03 服主改名）**：`bat/pifu_excalibur_morgan`（小鱼投稿，`.bbmodel` 名 `excalibur-morgan-2`，
源模型标识 `mahoutsukai:morgan`）。它此前只有转换输出、没进包，随后按服主要求整体删除（模型、9 张贴图、
`_in_hand`、中英文条目全部清掉）。**2026-10-03 服主确认"之前的黑圣剑可以加入了"，现已按 §2.17 的几何路径
重新加入**：149 个方块 = base **80**（vanilla 能解析的）+ 几何文件 **69**（66 个角度超出
±22.5/±45、5 个坐标超出 `[-16, 32]` —— 数值一处未改），9 张贴图（均为 256×256，UV 由项目的 256 网格换算到
16 网格）、`display` 按作者原样、`_in_hand` 指向基座、中英文名 `黑化EX咖喱棒` / `Black Excalibur` 齐全（中文名 2026-10-03 由"黑圣剑"改）。
它同时也是**自建几何路径的首个使用者**。当前武器皮肤数 **120**（刀 54 / 球棒 29 / 枪 20 / 雷 17，见 §2.19–§2.22）。

**工具与自检加固**（防止同类再漏）：
- `tools/add-skin.ps1` 新增 `Convert-TextureOnlyModel`：**没有 `elements` 的模型**自动改写成
  "`wathe:` 模板 + `layer0`"（按类型映射 `knife` → `wathe:item/template_knife`、`revolver` → `wathe:item/revolver`、
  `bat` → `wathe:item/bat`、`grenade` → `wathe:item/small_item`），并丢掉会覆盖模板姿势的 `display` 块；
  多张贴图时只用第一张并给出警告。
- `tools/Test-PifuJar.ps1`（本节 +4 条）：每个武器模型**要么有 `elements`、要么是宿主模板 + `layer0`**；
  贴图皮不得自带 `display`；贴图皮数量基线；深蓝走刀模板 + `layer0`。

### 2.13 修复：烤鱼（`knife/pifu_grilled_fish`）贴图是黑的（2026-10-01）

**现象**：装备烤鱼后整把刀糊成一片深灰黑。

**根因（两件事叠加）**：
1. **导入时贴图串了**：包内 `pifu_grilled_fish.png` 与 `pifu_frying_pan.png` 是**同一个文件**
   （SHA 相同、都 550 B，内容范围 0..24 × 0..25 px），也就是把**平底锅**那张深灰锅底图发给了烤鱼；
   作者原件 `烤鱼.png`（64×64、1268 B，青灰鱼身 + 橙黄鱼鳍）**从未进包**。
   旁证：投稿目录里 `平底锅.png` 正好 550 B、SHA 与包内这两张一致。
2. **`texture_size` 与真实贴图尺寸不一致**：模型声明 `texture_size: [64, 64]`、最大 UV 9.00
   （换算 = 采样到第 36 px），而那张图只有 32 px 宽 → **UV 越界**，被钳制到贴图边缘 →
   整片取到锅底边缘的深灰 → 看上去就是"黑的"。
   作者原图的内容范围换算成 16 格正好是 0..7.25 × 0..9.0，与模型 UV 完全吻合 → **模型没问题，只是图错了**。

**修法（已实施）**：把作者原图放回 `assets/starrailexpress/textures/item/skins/knife/pifu_grilled_fish.png`
（64×64 / 1268 B / SHA `B1165C81…`），模型与 `_in_hand` 都不用改；平底锅皮肤**未受影响**（SHA 未变）。

**顺带体检（本次只报告、未修，服主看过其余皮肤后确认不动）**：全包 384 个带 `texture_size` 的模型里，
**281 个正确**、**56 个是竖向逐帧动画条**（声明的是单帧尺寸，属正常），另有 **47 个尺寸对不上**：
- 图比声明大（图是被放大的副本，UV 只采到左上角）：`efikt_gavalsmercy`(8→256)、`efikt_neon`(64→512)、
  `efikt_deserteagle`×4、`efikt_peacekeeper`、`efikt_xiguadao`×4、`efikt_gibsonhk`、`efikt_stopsign`、
  `efikt_karambit`×3、`pifu_chocolate`(64→512，且 `_2.png` 是同一张的副本)、`fishing_hat`(64→512)、
  `dejiko`、`pifu_wild_goat_milk`、`orange_hat`、`peppino`、`cat_hat`、`azumanga_hat`、`beret_ribbon`、
  `puchiko`、`batwinghat`、`dumhat`、`sandcastle`、`seaweedhat`、`spyzombie`、`teddy_bear_scary`、
  `the_noise`、`discoball`、`lightning_eyes`、`shinymagikarp`、`caterpillar_on_head`、`thumbnail`
- 图比声明小（会像烤鱼那样越界）：`hat/beehat`、`beehatpride`、`beehattrans`、`hat/horsemask`、`hat/sheep`、
  `hat/potionhead`(声明 128，图 32×96)、`hat/pifu_black_gold_mask`、`pifu_hacker_mask`（声明 6、图 8、UV 到 32）

**工具缺陷（已知未改）**：`tools/add-skin.ps1` 的 `Ensure-TextureSize` 只在模型**没有** `texture_size` 时才写，
图片被缩放后**不会纠正已有声明** → 声明一旦过期就永久错位（`import-skin-pack.ps1` 的注释写了"png 与
texture_size 要一起缩放"，代码没做到）。将来要根治，可让工具按真实 PNG 尺寸纠正声明，并加自检
"`texture_size` 必须等于贴图真实尺寸（竖向逐帧动画条除外）"；但那样会让上述 47 个皮肤构建报错，
所以**本次故意不加**。

### 2.14 修复：换帽子后别人视角不刷新 + 一进服务器还戴着老版本的帽子（2026-10-01）

玩家报告（10-01 版）：**①** 进服务器后发现自己戴的是**老版本**的帽子；**②** 在衣柜里换了帽子后，
**别人视角里自己仍然是老帽子**，只有别人点「隐藏全部」再点回「全部显示」才刷新。

**根因 ①（别人视角不刷新，主因）**：`PacketSyncHatPart.handle` 用**实体 id** 找玩家，而客户端只能解析
"此刻在自己世界里、且对自己处于加载状态"的实体（`ClientLevel#getEntity`）。分场玩法里玩家常在**不同
维度**：服务端换帽子当 tick 就广播（服务端逻辑没问题），但看不到你的客户端拿到包时 `getEntity` 返回
`null` → **包被静默丢弃**，于是他那边你头上停在上一次同步的状态（正是老版本那顶）。更糟的是 09-30 加的
"重复副本去重"会拿这份**陈旧**状态去**取消宿主自己画的正确那一顶** → 他只看得到旧的。
点「隐藏全部」期间本模组这层不画、去重也放行，宿主那条线（它同步是好的）才把新帽子画出来 —— 这就是
"点一下显示全部就刷新了"的来历。

**根因 ②（进服老帽子 / 老帽子还能带上）**：`hats_hat_data_v2.EquippedHat`（hat 时期自带界面留下的
装备记录）**从来没被删过**，登录时 `HatLoginHandler` 只做了一道"桥接答过就不回灌"的闸 → 依赖
"桥接必须先跑完"这个顺序假设；那一刻宿主还没应答、或桥接抛异常，老帽子就被灌回渲染状态，
而且那条记录一直留着（换服 / 关镜像 / 宿主 API 出问题都能复活它）。

**修法（已实施）**：

| # | 改动 | 文件 |
| --- | --- | --- |
| F1 | 新增客户端「待应用表」：目标实体未加载时**不再丢包**，暂存后由客户端每 tick 兜底补应用；换世界/断线清表（实体 id 跨世界复用，不清会张冠李戴） | 新增 `client/network/PendingHatParts.java`；改 `PacketSyncHatPart`、`HatsClient` |
| F2 | 服务端挂 `EntityTrackingEvents.START_TRACKING`：有人开始跟踪某玩家时，把该玩家当前帽子状态**补发**给他（补 F1 在换世界后清掉的那一份） | `HatPartEvents#registerTrackingSync`（由 `Hats#onInitialize` 调用） |
| F3 | 登录时只要 `mirrorHostEquippedHat` 开着：老记录**永不回灌**，并**清空存档**（`EquippedHat=null` + 落盘 + 打一行日志）。老界面默认关闭、按键都不注册，所以这条记录只会是过期数据 | `HatLoginHandler#rehydrateRenderState` / 新增 `dropLegacyRecord` |

**没做的一条（F4）**：客户端优先级 2 的「SRE 老面板回退」仍保留原判据（等 `HostLineKnown` 包到）。
原因是客户端读的是**它自己**的 `config/pifu.json`，与服务端可能不一致，拿它当判据不可靠；而 F1/F2 已
保证 `HostLineKnown` 及时到位、那条回退自然闭嘴。若真机上仍看到"进服首帧闪一下老帽子"，再考虑改成
服务端下发的标记。

**回归防护**：`Test-PifuJar.ps1` 累计 **135 项**（本节 +4 条：待应用表在包里且被 `PacketSyncHatPart`
使用、客户端每 tick 补应用、`START_TRACKING` 钩子在、登录会清老记录；并把 09-30 那条"登录不再回灌"
的断言升级为"镜像开着时永不回灌 + 清记录"）。

**可诊断日志（2026-10-01 追加）**：为定位"进服戴错帽子"，服务端在**值变化 / 登录**时各打一行
（只在变化时打，不会刷屏）：

- `[pifu] 衣柜 → 头顶：hats:<id>（玩家 X，衣柜原始值 <原值>）` —— 衣柜说 X、我们设成 X 的直接证据；
- `[pifu] 登录同步：衣柜里没有本模组的帽子（衣柜原始值 X）→ 本模组不画` —— 衣柜给的是别人的帽子/没帽子；
- `[pifu] 衣柜里没有装备本模组的帽子 → 已摘下头顶残留的 hats:Y（X）` —— 清残留（原有）；
- 客户端那条：`[pifu] 渲染回退到老版本（SRE 帽子面板）那一档：X 画成 hats:Y` —— **如果玩家头上出现了
  不是他装备的帽子，这一行能直接指认是不是老线画的**（每个玩家 + 每顶帽子只记一次，上限 64 条）。

### 2.15 修复：进服仍戴着老版本的帽子（SRE 帽子面板那条退役线）（2026-10-01）

**实测证据（客户端日志）**：玩家一进服，客户端就打了这一行 ——
`[pifu] 渲染回退到老版本（SRE 帽子面板）那一档：xiaoyugongzi 画成 hats:antlers（衣柜线尚未给出答案）`。
而同一时刻**服务端**日志里衣柜给的其实是 `druid_antlers_rare`：
`[pifu] 衣柜 → 头顶：hats:druid_antlers_rare（衣柜原始值 druid_antlers_rare）`。
也就是说：**服务端镜像没问题，是客户端在"逐玩家标记还没到"的窗口里回退到了已退役的 SRE 帽子面板线**，
把玩家很久以前在 SRE 面板里装备的 `hats:antlers` 画了出来 —— 这正是"进游戏不是我装备的"。

**为什么逐玩家的闸不够**：`HostLineKnown` 是逐玩家的，而且**随同步包一起到**。玩家刚进服的一两秒里
（或某个玩家的同步包还没应用时），老线就赢了；这正是分场玩法里最容易复现的窗口。

**修法（已实施）**：加一个**全局、登录即下发**的服务端标记：

| 位置 | 改动 |
| --- | --- |
| 新增 `common/hat/HatLineAuthority.java` | 客户端渲染开关（默认 false；断线复位） |
| `HatPacketHandler#sendHostLineAuthority` + 包类型 `6` | 登录时下发 `Config.mirrorHostEquippedHat` 的值 |
| `HatManager` 优先级 2 | 改为 `!HatLineAuthority.wardrobeIsAuthoritative() && (part == null \|\| !part.isHostLineKnown())` 才允许回退 —— **全局闸 + 逐玩家闸**，缺一不可 |
| `HatClientPacketHandler` case 6 / `HatsClient` 断线复位 | 收标记并打一行 `[pifu] 衣柜线已确认为权威来源：老版本（SRE 帽子面板）渲染回退已停用` |

服务器关掉 `mirrorHostEquippedHat` 时标记为 false，行为与改动前完全一致（老线是唯一装备线）。

### 2.16 新皮肤：AG战队标配（`revolver/pifu_ag_standard`，作者一一，2026-10-01）

投稿压缩包 `AG战队标配.zip`（`AG战队标配.json` 292 个方块 + `AG战队标配.png`）。体检结论与处理：

1. **模型合法**：无非法角度（无多轴、无越界坐标）、每个方块六面齐全且都引用 `#0`、`particle` 齐全。
2. **贴图需要裁**：作者 PNG 是 **386×1165**，但按 UV 反推（v 2.184→11.330，换算 52.7→273.4 px）
   图案实际只占**顶部 386×386 的正方形**（内容 bbox `(30,52,361,276)`，下面 779 行全透明）。
   不裁的话枪身会采到空白区 → 已裁成 **386×386**，`texture_size` 随之写成 `[386, 386]`（严丝合缝）。
3. **display 补齐**：作者只给了 `thirdperson_righthand`（`rot [0,-90,-5] / trans [-6,-0.75,-1.5] / scale [0.5,0.5,0.8]`），
   其余场景不补会按原始几何摆放。包内枪皮**各自保留作者摆位**（没有统一标准，见 `pifu_awp`/`pifu_poker`/
   `efikt_deserteagle` 各不相同），所以**保留作者的第三人称姿势**，并按包内惯例补齐：左手镜像、
   第一人称复用同一姿势、`ground`/`head`/`fixed` 用包内通用值。作者若补第一人称专版，替换即可。
4. 走的还是标准流程（`add-skin.ps1`）：贴图引用改成 `starrailexpress:item/skins/revolver/pifu_ag_standard`、
   生成 `_in_hand`、中英文名（`AG战队标配` / `AG Team Standard`）、描述带（作者一一）。

枪皮数量 10 → **11**；`autoCratePool` 开着时，下次开服它会自动进**鎏金箱**（枪→鎏金）与棱彩箱。
解锁：`/hlt skins unlock <玩家> revolver pifu_ag_standard`。

### 2.17 「作者原值几何」渲染路径：彻底解除 Minecraft 模型格式的限制（2026-10-03）

**问题**：vanilla 在**解析期**就拒绝它表达不了的模型 —— 1.21.1 客户端 jar 里的原话（本机实测挖出）：

```
Invalid rotation <角度> found, only -45/-22.5/0/22.5/45 allowed   ← 角度白名单
Invalid rotation axis: <轴>                                        ← rotation 只有单个 axis 字段
'from'/'to' specifier exceeds the allowed boundaries               ← 坐标边界
```

后果是**整个模型加载失败**（显示成缺失），而不是"画歪"。所以"多轴旋转 / 任意角度 / 超界坐标"在**数据层面无解**。

**查证：谁的渲染能绕开？**

| 对象 | 结论 | 证据 |
| --- | --- | --- |
| 主 mod `habitrain_lottery` 1.1.48 | ❌ 没有绕开 | `SkinClient` 的 `ModelLoadingPlugin` 只做 `ctx.addModels(...)`（保证皮肤模型会被 bake），解析仍走 vanilla；它甚至写了 `warnAboutMissingModels()` 把 bake 不出来的报成 missing |
| 皮肤包 `habitrain_skins` 1.0.50 | ✅ **有成熟做法** | `ClawMeshModel implements UnbakedModel`：自己建 `BakedQuad`（顶点 `int[32]`：位置/颜色/UV/光照/法线），`PreparableModelLoadingPlugin` 异步读自有几何文件，`ModelModifier.AfterBake` 替换 bake 结果 |

**本模组沿用皮肤包那套**（`com.pifu.client.model`）：

| 文件 | 作用 |
| --- | --- |
| `PifuGeometry` | 读 `assets/pifu/geometry/<type>/<id>.json`；**只认 `pifu` 命名空间**，任何一份坏文件只跳过它自己；`rotation` 同时接受 bbmodel 的 Euler 数组与 Java 的 `{angle,axis,origin}` |
| `PifuMeshModel` | 作者原值元素 → 四边形：**任意 Euler 旋转**、逐面 UV（含 0/90/180/270 与翻转矩形）、法线自算、顶点打包与皮肤包**逐字段一致**；`display`/粒子/GUI 判定委托基座 |
| `PifuMeshModels` | `PreparableModelLoadingPlugin` + `ModelModifier.AfterBake`；**只接管几何文件里列出的 model id** |

**隔离边界（重要）**：没有几何文件的皮肤**完全走 vanilla 老路**（与本功能上线前一致）；其它资源包零影响；
几何文件读失败/bake 失败都会回落到基座模型，不会让某个皮肤整个消失。

**导入流程**：`add-skin.ps1` 检测到 vanilla 拒绝的角度时，自动调用 `tools/Split-ModelGeometry.ps1`
（**纯文本手术**，数值逐字节不变）。**分工是"能表达的留 base、表达不了的进几何"**：

| 去处 | 内容 |
| --- | --- |
| base 模型 | 作者写的、vanilla **能解析**的元素（连 `name`/`shade`/`color`/`uuid` 等元数据一起）+ `display` + `textures` + `particle` —— **等同于作者自己导出的那份模型** |
| 几何文件 | 只有 vanilla **表达不出来**的元素（多轴 Euler / 非 ±22.5/±45 的角度 / 超界坐标） |

两半互不重叠，`PifuMeshModel.getQuads` 是**叠加**（base 的四边形 + 自建的四边形），所以既不重复绘制、
又让宿主与任何"按元素读取"的逻辑看到与作者导出完全一致的内容。`-Remove` 会连带删掉几何文件。
已实测：造一个 3 元素（合法 22.5 / 非法 66.87 / 无旋转）的模型 → 自动拆分（几何 1 / base 2）→ 门禁通过 → 移除无残留。

**门禁变化**：base 模型（vanilla 路径）角度**仍然严格**；几何文件里的角度**完全自由**并以 report 打印
（例：`geometry files shipped = 1; rotation values outside the vanilla whitelist = 6`）。几何文件另有 4 类断言：
结构完整（`model`/`textures`/`elements`）、**贴图能解析**（每个 `#key` 都在本文件 `textures` 里声明、
每个声明路径都真的有 PNG —— 悬空引用会让我这边**静默丢面**，比报错更难查）、**几何里的元素必须都是
vanilla 解析不了的**（合法的留在 base，否则会重叠绘制）、加载器类与命名空间隔离。
反例已实测：给几何文件注入"悬空 `#9` + 不存在的 PNG"→ 门禁立刻报出这两条 ✓。

**首次使用者**：`bat/pifu_excalibur_morgan`（黑化EX咖喱棒，原名黑圣剑；小鱼）——149 个方块里 **80 个留在 base**
（含作者全部元数据）、**69 个进几何文件**（66 个角度超出白名单、5 个坐标越界，数值一处未改）。
（此前的 `bat/pifu_modao_qianren` 已按服主要求**回退为单个模型文件**、不拆几何，见 §2.12 那条记录。）

**坐标边界也一并解除**：坐标超出 `[-16, 32]` 的元素同样被判定为"vanilla 表达不了"，自动进几何文件
（`add-skin` 的触发条件同时看**角度**与**坐标**）。已实测：一个 `to = [40, 2, 1]` 的元素 → 自动进几何、base 只留合法元素。

**手持变体必须一起接管（2026-10-03 修的第二个真 bug）**：`<id>_in_hand` 通常只写一行 `"parent"`，而
vanilla 烘焙子模型时**不会带上挂在父模型上的自建几何**（AfterBake 只命中正在烘焙的那个 id），
所以加载器按别名规则同时接管 `<id>_in_hand` —— 否则会出现"物品栏里好好的、拿在手里少一块"。
同一份几何给手持变体是安全的：即使某个包把 `_in_hand` 写成基座的完整副本，副本里也没有几何那部分元素，
不会画出两份。门禁同时要求：有几何文件的模型**必须存在 `_in_hand` 变体**。

**陈旧几何清理**：重新导入一个"已经不需要拆分"的投稿（作者自己烘焙了旋转，或坐标改回界内）时，
`add-skin` 会删掉遗留的几何文件 —— 否则加载器会在新 base 之上继续叠加旧几何，模型就重了。

### 2.18 投稿接入规范（给作者与服主，2026-10-03）

**作者只需要给**：模型（Blockbench 导出的 Java 模型 `.json`，或工程 `.bbmodel`）+ 贴图 `.png`
（+ 中文名 / 英文名 / 描述 / 署名）。

**入库时的承诺**：

| 承诺 | 说明 |
| --- | --- |
| **数值一字不改** | 几何坐标、`display` 的第三人称字段、UV、贴图尺寸一律原样；不缩放、不重排、不吸附、不"顺手修一下"。第一人称按包级规矩采用第三人称（只对 `pifu_*`），`efikt_*` 一律原样（见「投稿数值不得改动」） |
| **MC 表达不了的照样能显示** | 多轴 Euler 旋转、非 ±22.5/±45 的角度、超出 `[-16, 32]` 的坐标 → 进 `assets/pifu/geometry/`，由 `PifuMeshModel` 自建四边形渲染，**没有角度/边界限制** |
| **作者导出什么，宿主就看到什么** | base 模型保留"作者能导出的一切"（元素 + `name`/`shade`/`color`/`uuid` 等元数据 + `display` + 贴图/`particle`），几何只补 vanilla 缺的那部分，两边叠加、互不重叠 |
| **其它资源包零影响** | 加载器只认 `pifu` 命名空间、只接管几何文件里列出的 model id；没有几何文件的皮肤走 vanilla 老路 |

**一条命令入库**（自动判断要不要拆几何、自动写 lang、自动跑门禁、自动出 jar）：

```powershell
.\tools\add-skin.ps1 -Type bat -Id pifu_xxx -Model .\xxx.json -Png .\xxx.png
# 需要时再加 -Zh/-En/-DescZh/-DescEn；卸载用 -Remove（会连带删掉几何文件）
```

**服主验收清单**：客户端日志出现 `[pifu] 自建几何已接管 <模型 id>：N 个元素 / M 个四边形` 即表示
自建几何生效；构建门禁 `verifyPifu` 里几何文件相关 3 条断言全过；`geometry files shipped` 的 report 会列出
所有超出 vanilla 白名单的旋转值（**合法的留在 base、非法的进几何**）。

**几何数学有离线单元测试**（`tools/Test-PifuQuadMath.ps1`，门禁任务 `verifyPifuGeometry`，10 项）：
`PifuQuadMath` 不依赖任何 Minecraft 类，所以用纯 JDK 就能真跑 —— 这条路径没有别的运行期覆盖。
它守住的点包括：**缠绕方向必须跟随"旋转后"的面法线**（早期版本拿**未旋转**的朝向去比，元素一转
90°/180° 法线就朝里，光照与背面剔除都会错 —— 这正是加这个测试时抓出来的）、单轴旋转的符号与
vanilla/JOML 的右手定则一致（`y=90` 把 `(x,z)` 映射成 `(z,−x)`）、旋转是等距变换、UV 角表是矩形四角的
一个排列、UV 旋转可逆且 360° 为恒等、法线按 `x | y<<8 | z<<16` 打包。


**回归防护**：`Test-PifuJar.ps1` 当时累计 **138 项**（本节 +3 条：登录下发标记、`HatManager` 用该标记关闸、
客户端收下标记）；§2.17 又加了 3 条，现为 **141 项**。

**真机验收**：① 进服后立刻看自己的头 → 就是衣柜里那顶（不再出现 `hats:antlers` 之类的旧帽子）；
② 客户端日志出现一次 `衣柜线已确认为权威来源…已停用`，且**不再出现** `渲染回退到老版本…` 那一行；
③ 让别的玩家看你 → 与你装备的一致。

**真机验收**：① A 在衣柜换帽子 → **B 的视角当帧/下一秒就该变**（不需要任何"隐藏全部"操作）；
② A 与 B 在不同维度时 A 换帽子，然后 B 传送进 A 的维度 → B 立刻看到新帽子；③ 重新登录 → 头顶直接是
衣柜里那顶（不再出现老帽子）；④ 服务器日志里不该再出现"老记录被回灌"的迹象，而是（若确有老记录）
一行 `[pifu] 已清掉老版本（hat 时期）留下的装备记录 …`。

### 2.19 新皮肤：北极星（`knife/pifu_polaris`，作者小鱼，2026-10-03）

投稿 = `E:\桌面\model.json`（Blockbench 导出的 Java 模型）+ 参考图 `无畏契约奇点正义图片.png`
（4992×896、透明底、4.75 MB）。体检结论与处理：

1. **模型合法，不用走自建几何**：938 个平面片、**零元素旋转**、坐标落在 0.24~15.79（都在 `[-16, 32]` 内）、
   每个方块六面齐全且都引用 `#0`、`particle` 齐全 → 938 个元素**全部留在 base**，
   `assets/pifu/geometry/` 里没有它的文件（`verifyPifu` 的 "geometry files shipped = 1" 仍是黑圣剑那一份）。
2. **它是"图片转像素片"模型**（和 `pifu_singularity_sheriff` 同一套路）：UV 直接等于几何坐标
   （`u == x`），整张图按 **UV 0..16 网格**铺满 → `texture_size` 必须等于贴图真实尺寸，
   而且**不能裁图**（裁掉任何一行/一列都会让 UV 与图形整体错位）。
3. **贴图由原图等比压到 256×46（15 KB）**：原图 447 万像素，远超包内「武器贴图 16²~256²、256 是上限」
   与图集预算。因为 UV 是相对比例，等比缩小 + `texture_size` 一起改成 `[256, 46]` 后**每个面落在同一相对位置**；
   入库前把 5 档（原图 / 1024 / 512 / 256 / 方形 256²）都离线渲染过，肉眼看不出差别。
4. **`display` 按包规矩补齐（只对 `pifu_*`）**：作者只给了 `thirdperson_righthand`
   （`rot [17.25, -90, 104] / trans [-7.25, -5.5, 7.25] / scale 0.9`）→ 第一人称两个槽位复用同一姿势
   （"采用第3人称"），左手按 Y 取反镜像（`[17.25, 90, 104]`），`translation`/`scale` 一致；
   元素与 UV 数值一处未改。
5. 命名：`pifu_polaris` / 中文 `北极星` / 英文 `Polaris`；描述带「（作者小鱼）」/「(by 小鱼)」。
   解锁：`/hlt skins unlock <玩家> knife pifu_polaris`。

**入库命令**（一条命令写模型 + 贴图 + lang、跑门禁、出 jar）：

```powershell
$env:JAVA_HOME='E:\桌面\整合包\java21'
Set-Location 'E:\pifu\pifu-mod'
.\tools\add-skin.ps1 -Type knife -Id pifu_polaris -Model '<model_for_addskin.json>' -Png '<256x46.png>' `
    -Zh '北极星' -En 'Polaris' -DescZh '<一句话>（作者小鱼）' -DescEn '<one line> (by 小鱼)'
```

**验收**：`Test-PifuJar.ps1` **143 项全过**；`verifyPifuSprites` 462 套可注册皮肤（930 个模型 / 563 张贴图）
全部解析到贴图与 `particle`；产物 `build/libs/pifu-1.21.1-1.0.0.jar`（6.7 MB）内含
`models/item/skins/knife/pifu_polaris.json`、`pifu_polaris_in_hand.json`（只写 `parent`）、
`textures/item/skins/knife/pifu_polaris.png`（256×46）。武器皮肤数 97 → **98**（刀 50 → **51**）。

### 2.20 批量入库：四个投稿文件夹共 18 套武器皮肤（2026-10-04）

服主给的四个桌面文件夹（`E:\桌面\手雷` 6 / `枪` 6 / `刀` 2 / `球棒` 4）一次性全部入库。
共同处理（每套都走 `tools/add-skin.ps1 -NoBuild`，最后统一跑一次 `gradlew build`）：

| 处理 | 说明 |
| --- | --- |
| **摆位** | 作者都只给了 `thirdperson_righthand` → `firstperson_*` 复用同一姿势（"采用第3人称视角"），左手按 Y 取反镜像；**元素、UV、`translation`/`scale` 一处未改**。六个模型（`pifu_gugugaga`/`taiji`/`apple_cart`/`huomao_yizhang`/`fire_charge`/`laoganma`）作者只写了位移+缩放、没有 `rotation`，左手只能照抄右手（无可取反的 Y） |
| **贴图** | 17 套 ≤256 px 原样入包；`pifu_m9_bayonet` 的 1280×1133 等比压到 256×227。UV 都是 0..16 网格、按 `texture_size` 等比映射，缩小后每个面仍落在同一相对位置 |
| **署名** | 文件名里写了作者的四套写进描述：`pifu_laoganma`「（作者小鱼）」、`pifu_m9_bayonet`「（作者MoL1nG0721）」、`pifu_oni_muramasa`「（作者微光火）」（文件名原写「微光-火之歌」，服主 2026-10-04 统一为「微光火」）、`pifu_soul_scythe_eph`「（作者Ephmerally）」；**其余 14 套文件名没写作者 → 服主 2026-10-04 指认为小鱼**，已全部补上「（作者小鱼）」/「 (by 小鱼)」（见 §2.22） |
| **进箱子** | 走自动入池（无需手工清单）：刀→**紫晶**、枪→**鎏金**、棍→**木纹**、手雷→**钴蓝**，**棱彩箱拿全部**；`autoCratePool` 默认 true，下次开服写入。离线行为测试 `verifyPifuCrates` 58 项全过（含"按类型归位""红箱拒绝并回退""只增不改"） |

逐套清单（类型 / id / 中文名 / 元素数 / 贴图）：

| 类型 | id | 中文名 | 元素 | 贴图 |
| --- | --- | --- | --- | --- |
| 手雷 | `pifu_gugugaga` | 咕咕嘎嘎 | 592 | 32×32 |
| 手雷 | `pifu_taiji` | 太极 | 735 | 32×32 |
| 手雷 | `pifu_apple_cart` | 找一车苹果弄你 | 4096 | 64×64 |
| 手雷 | `pifu_huomao_yizhang` | 火冒yi杖 | 1747 | 64×64 |
| 手雷 | `pifu_fire_charge` | 烈焰弹 | 448 | 32×32 |
| 手雷 | `pifu_laoganma` | 老干妈（作者小鱼） | 982 | 64×64 |
| 枪 | `pifu_edg_standard` | EDG标配 | 2369 | 128×95 |
| 枪 | `pifu_minimal_pistol` | 极简手枪 | 180 | 64×64 |
| 枪 | `pifu_ion_justice` | 离子正义 | 2227 | 128×67 |
| 枪 | `pifu_western_future` | 西部未来 | 1342 | 128×57 |
| 枪 | `pifu_peashooter` | 豌豆射手 | 358 | 32×32 |
| 枪 | `pifu_chomper` | 食人花 | 866 | 32×32（帧条 32×128，见下） |
| 刀 | `pifu_m9_bayonet` | M9刺刀（作者MoL1nG0721） | 566 | 256×227（原图 1280×1133） |
| 刀 | `pifu_oni_muramasa` | 鬼妖村正（作者微光火） | 1240 | 128×128 |
| 球棒 | `pifu_tianxuan_blade` | 天玄刀 | 768 | 128×51 |
| 球棒 | `pifu_soul_scythe_eph` | 灵魂镰刃（作者Ephmerally） | 1443 | 75×64 |
| 球棒 | `pifu_yanzang` | 炎藏 | 227 | 32×32 |
| 球棒 | `pifu_cigarette` | 香烟 | 236 | 64×22 |

**两个需要单独说明的**：

1. **食人花是"竖排逐帧动画皮"**：作者给的 `食人花.png` 是 **32×128 = 4 帧**（逐帧差异 642/690/555 像素），
   模型 UV 步长 0.5（= 32×32 的像素片模型）。所以**声明的 `texture_size` 是单帧 `[32, 32]`**（这样 UV 只落在第 1 帧），
   并随贴图一起写了 `pifu_chomper.png.mcmeta`（`{"animation":{"frametime":7,"interpolate":true}}`，与包内帽子帧动画同一套写法；
   初版写的 `frametime: 2` 在实机上"太快了"，2026-10-04 按服主反馈先改成 6，随后服主确认作者在 Blockbench 里设的**帧时间就是 7**
   → 定为 **7**：每帧 0.35 秒、4 帧一个咬合周期 1.4 秒。注意**帧时间不在模型 json 里**（Java 模型格式没有这个字段；
   作者的 `model.json` 逐元素与入库模型完全一致，只有 `textures` 名不同、`display` 是空的），Blockbench 把"帧时间"写在
   贴图旁边的 `<贴图>.png.mcmeta`，导出资源包时才会生成。想再调只改这一个数字——`frametime` 是"每帧几 tick"
   （1 tick = 1/20 秒），调小更快、调大更慢）
   → 游戏里这张贴图会自己在 4 帧之间播放。这是本包**第一套带 mcmeta 的武器贴图**。
2. **`pifu_soul_scythe` 这个 id 已被占用**：包内在 2026-09-28 就有 `bat/pifu_soul_scythe`「灵魂镰刀」（作者一一）。
   投稿文件名是「灵魂镰刃」，所以按**独立 id `pifu_soul_scythe_eph`** 入库、中文名 `灵魂镰刃`，两套并存互不影响。

**验收**：`Test-PifuJar.ps1` **143 项全过**、`verifyPifuCrates` **58 项全过**、`verifyPifuGeometry` 10 项、
`verifyPifuResources` 9 项；`verifyPifuSprites` 从 462 → **480 套可注册皮肤**（966 个模型 / 581 张贴图，+18 正好是这批）
全部解析到贴图与 `particle`；产物 `build/libs/pifu-1.21.1-1.0.0.jar`（7.3 MB，sha256 `E25CC0C0…5FFFC`）。
武器皮肤数 98 → **116**（刀 53 / 球棒 29 / 枪 18 / 雷 16）。解锁：`/hlt skins unlock <玩家> <类型> <id>`。

### 2.21 投稿 `微光火.zip`：3 套武器皮肤（作者微光火，2026-10-04）

服主随后给的压缩包 `E:\桌面\微光火.zip`（`微光火/刀皮` + `微光火/枪皮`），3 套全部入库：

| 类型 | id | 中文名 | 英文名 | 元素 | 贴图 |
| --- | --- | --- | --- | --- | --- |
| 刀 | `pifu_mirror_blade` | 镜之刃 | Mirror Blade | 61 | 64×64 |
| 枪 | `pifu_desert_eagle_justice` | 沙漠之鹰：正义 | Desert Eagle: Justice | 64 | 64×64 |
| 枪 | `pifu_purple_dragon_eye` | 紫龙瞳 | Purple Dragon Eye | 59 | 64×64 |

- 三套都是**小方块模型**（59~64 个元素）、**零元素旋转**、坐标 0~16、每面都指向 `#0`、`particle` 齐全 →
  全部留在 base，无需自建几何；贴图都是 64×64，未超 256，原样入包。
- `紫龙瞳.json` 引用的贴图名是 `左轮：紫龙瞳`，对应的文件就是 `微光火/枪皮/左轮：紫龙瞳.png`（按模型里的引用名配对，不是按 json 文件名）。
- **摆位**：三套作者都只给了 `thirdperson_righthand` → 第一人称复用同一姿势、左手按 Y 取反镜像；元素/UV 数值未改。
- **署名**：`（作者微光火）` / `(by 微光火)`。服主同时确认：上一批 `pifu_oni_muramasa` 鬼妖村正 的署名由
  「微光-火之歌」（投稿文件名原字）**统一为「微光火」**，两个语言文件里各改了那一行 `.desc`。
- **进箱子**：与上一批同路 —— 刀→**紫晶**、枪→**鎏金**，棱彩箱拿全部；下次开服自动补入。

**验收**：`Test-PifuJar` **143 项全过**、`verifyPifuCrates` **58 项**（含"按类型归位：刀→紫晶 / 枪→鎏金 / 棍→木纹 / 雷→钴蓝"）、
`verifyPifuGeometry` 10 项、`verifyPifuResources` 9 项；`verifyPifuSprites` 480 → **483 套可注册皮肤**
（972 模型 / 584 贴图，+3 正好这批）。武器皮肤数 116 → **119**（刀 54 / 球棒 29 / 枪 20 / 雷 16）。

### 2.22 新皮肤：新月猫 + 一批投稿的署名补正（作者小鱼，2026-10-04）

**① 新皮肤 `grenade/pifu_crescent_cat` 新月猫 / Crescent Cat**（388 方块、零旋转、坐标 0~14.5，
UV 步长 0.5 = 32×32 像素网格）——它是**本包第一套带动画贴图的投掷物皮肤**，也是「先做贴图、再回
Blockbench 建模型」这条路的第一个成品：

- 贴图直接用当天给服主做的那条**猫猫 82 帧竖排动画条**（`cat_32x32_strip.png`，32×2624、透明底），
  模型里 `texture_size` 写**单帧尺寸 `[32, 32]`**，UV 只落在第 1 帧（u 2~12.5 / v 1.5~13.5，16 格坐标），
  帧播放交给随贴图一起入包的 `pifu_crescent_cat.png.mcmeta`（`frametime: 2`、`interpolate: true`）。
  校验方式与食人花一致：`verifyPifuSprites` 会解析到贴图与 `particle`，`Test-PifuJar` 的
  "geometry files shipped" 仍是 1（这套 388 个元素全部由 vanilla 解析，不进自建几何）。
- 摆位按包规矩：作者只给 `thirdperson_righthand`（`trans [0,1.5,3.75] / scale 0.5`，没有 rotation）→
  第一人称复用同一姿势，左手照抄右手（没有 Y 可镜像）。
- 描述：「背上挂着一弯新月的小猫，丢出去还是这么可爱。（作者小鱼）」/「A kitten with a crescent moon
  on its back — still adorable mid-flight. (by 小鱼)」。
- 进箱子：手雷→**钴蓝**，棱彩箱拿全部；下次开服自动补入。

**② 署名补正（服主指令："那些没写作者名字的都写小鱼，就上一个版本新加的皮肤"）**：
§2.20 那批里**文件名没写作者的 14 套**（咕咕嘎嘎、太极、找一车苹果弄你、火冒yi杖、烈焰弹、
EDG标配、极简手枪、离子正义、西部未来、豌豆射手、食人花、天玄刀、炎藏、香烟）已全部补上
「（作者小鱼）」/「 (by 小鱼)」——只改 `assets/pifu/lang/{zh_cn,en_us}.json` 各 14 行 `.desc`，
用**按行替换**而不是 JSON 重写（`en_us.json` 里有 7 行空行，重写会被抹掉），改完两文件仍是合法 JSON
且除这 28 行外逐字节不变。模型、贴图、解锁数据、奖池条目一律未动。

**验收**：`Test-PifuJar` **143 项全过**、`verifyPifuCrates` **58 项**、`verifyPifuGeometry` 10 项、
`verifyPifuResources` 9 项；`verifyPifuSprites` 483 → **484 套可注册皮肤**（974 模型 / 585 贴图，+1 就是新月猫）。
武器皮肤数 119 → **120**（刀 54 / 球棒 29 / 枪 20 / **雷 17**）。

### 2.23 新帽子：终末之环（`hat/ring_of_the_end`，红色品质 + 挂身体 + 不进箱子，2026-10-05）

投稿 = `E:\桌面\终末之环.json`（Blockbench 导出：1730 方块、零元素旋转、坐标 0~15.11、UV 步长 1/9
= 每帧 144×144 的网格 → 与当天做的**终末之环 30 帧旋转动画条**正好对上），贴图直接用
`ring_144x144_strip.png`（144×4320、透明底、30 帧）。

入库命令（一条命令写模型/贴图/lang/品质/锚点）：

```powershell
$env:JAVA_HOME='E:\桌面\整合包\java21'
.\tools\add-hat.ps1 -Id ring_of_the_end -Model '<终末之环.json>' -Png '<ring_144x144_strip.png>' `
    -TextureSize 144x144 -Rarity MYTHIC -Anchor body `
    -Zh '终末之环（小鱼投稿）' -En 'Ring of the End'
```

> 中文名带署名是 2026-10-05 按服主说明补的（作者 **小鱼**，同一天做的旋转动画条也是他投稿的）；
> 英文名按包内惯例不带署名。第一版入库时投稿没写作者，所以中文名先是「终末之环」，现已改为「终末之环（小鱼投稿）」。

| 项 | 结果 |
| --- | --- |
| **挂身体** | 基础模型写入 `"hats:anchor": "body"`（手持版不写，`HatAnchorHelper` 只读基础模型）；模型自带的 `display.head`（`trans [0.5,-6.75,16] / scale [4,4,1]`）原样保留，脚本按"自定位模型"处理、不塞 `parent`——**数值一处未改** |
| **动画贴图** | `texture_size` 写**单帧尺寸 `[144, 144]`**（不是 4320），随贴图一起入包 `ring_of_the_end.png.mcmeta`（`frametime 2` = 3 秒一圈、`interpolate false`）→ 这是本包**第一顶会动的身体挂件**（之前 131 张动画贴图都是头戴帽） |
| **红色品质（新第 5 档）** | `HatRarity` 新增 `MYTHIC(ChatFormatting.RED)`；注册器映射到宿主 `SkinQuality.**RED**`、名称色 `0xFFFF3F3F`；`add-hat.ps1 -Rarity` 也接受 `MYTHIC`。衣柜/仓库里按**红色品质框**显示 |
| **不进箱子（手工发放）** | `CratePoolAutoConfig` 新增 `MANUAL_ONLY = Set.of("hat/ring_of_the_end")`，入池时**整条跳过**：四个品质箱、红箱、**棱彩箱都不放**；开服日志会打一行点名提示，服主自己在 Mod Menu → 开箱管理里加。**服主手工加进去的条目不会被覆盖或删除** |
| 署名 | **作者小鱼**（服主 2026-10-05 说明）：中文名写「**终末之环（小鱼投稿）**」（`item.hats.ring_of_the_end` 与 `screen.sre.skins.hat.ring_of_the_end.name` 各 1 行）；英文名按惯例不带署名（`Ring of the End`） |

**顺手踩到并修好的一个门禁**：`tools\*.ps1` 必须**纯 ASCII**（PS 5.1 把无 BOM 的 UTF-8 当 ANSI 读，中文会吞掉下一条语句）。
我第一次把中文注释写进 `add-hat.ps1` / `Test-CratePoolWrite.ps1`，`verifyPifu` 立刻报
`every tool script is pure ASCII` 失败 —— 已改回英文注释（Java 源码里的中文不受此限）。

**回归防护**：`Test-CratePoolWrite.ps1` 的桩皮肤目录里加了这顶红帽（`hat/ring_of_the_end`, `SkinQuality.RED`），
并新增断言 **"manual-only (red) hat is in no crate at all"**（woodland/cobalt/amethyst/gilded/crimson/prismatic
六个箱子逐个查权重 -1），同时把原来那条 "prismatic still gets every pifu skin" 改成
"prismatic gets every pifu skin **except the manual-only one**"（计数仍是 9，正好证明它被排除）。

**验收**：`Test-PifuJar` **143 项全过**、`verifyPifuCrates` **59 项**（58 → +1）、`verifyPifuGeometry` 10 项、
`verifyPifuResources` 9 项；`verifyPifuSprites` 484 → **485 套可注册皮肤**（976 模型 / 586 贴图）。
帽子数 365 → **366 顶**。产物 `pifu-1.21.1-1.0.0.jar`（8.07 MB，sha256 `2D1DDBDC…A157`）。

### 2.24 核对：主 mod（抽奖补齐 1.1.43）的接口，我们走的是哪些（2026-10-05）

服主让核对"我们 mod 走的这个接口"，逐类反编译（`javap`）确认如下 —— 全是**直接 import 宿主公开类**，
没有反射、没有自己解析宿主的存档文件：

| 宿主接口 | 我们用它做什么（文件） |
| --- | --- |
| `api.skin.HabiSkinApi`（`register` / `registrations` / `providerOf` / `size` / `API_VERSION`） | 注册皮肤目录；入池时用 `providerOf == pifu` 只挑自己的条目（`PifuSkinRegistrar`、`CratePoolAutoConfig`、`SkinModelDiagnostic`） |
| `api.skin.SkinDefinition` + `$Builder`（`type/id/color/model/quality`，**v3 已删掉 `lotteryPlacements`/`includeInDefaultPools`/`addToPool`**） | 定义每个皮肤；**奖池归属不在皮肤定义里**，见下一行 |
| `crate.CrateService`（`configJson()` / `applyConfigJson(json)` / `configError()`）+ `crate.CrateService$CratePool`（`customPool`/`skinWeights`/`tier`/`outputLimits`） | **我们全部的入池写入**：读整份 crates 配置 → 写我们的条目 → 整份提交，校验与落盘都由宿主负责（`CratePoolAutoConfig`） |
| `api.player.HabiSkinPlayerApi`（`unlock`/`lock`/`equip`/`equipped`/`DEFAULT_SKIN`） | 衣柜 ↔ 头顶同步、装备状态（`HabiEquipBridge`）；**"服主手工把皮肤给某个玩家"也走这条**（游戏内命令 `/hlt skins unlock <玩家> <类型> <id>`） |
| `api.player.HabiCardKind` | 箱子附加奖励里的角色卡种类（`CratePoolAutoConfig`） |
| `api.skin.SkinItems` / `SkinEffects` / `SkinRegistrar` / `client.SkinClient` | 绑定 `hats:<id>` 底物、限制同类型只显示已装备那件、入口点与客户端模型桥接 |

**关键机制（决定了红色品质那顶帽子到底会不会被塞进箱子）**：宿主的 `CrateService.normalizePool()`
只在箱子处于**「自动品质池」**（`customPool == false`）时才动手 —— 它清空该箱并**按品质从 `HabiSkinApi.registrations()`
自动填**（`definition.prism()` 的箱子全收，其余只收 `skin.quality() == definition.primary()` 的），权重 100。
而 `defaultPool()` 里**新建箱子默认就是 `customPool = true`**（逐条反编译确认），
所以出厂状态下宿主**一条都不自动塞**，六个箱子的内容完全由我们的写入决定。

> **由此得出的结论（2026-10-05 服主确认：不加保险，保持现状）**：
> - 默认状态（六个箱子都是自定义池）下，**红色品质的终末之环一个箱子都不进** —— 我们写入时按
>   `MANUAL_ONLY` 整条跳过它，宿主的自动填充又不会启动 ✅
> - **例外**：如果服主在 Mod Menu → 开箱管理里把某个箱子切成**「自动品质池」**（界面上的 `customPool` 开关），
>   宿主会按品质自己收皮肤 —— 那时红皮会被自动收进**猩红箱**（棱彩箱切自动则收全部皮肤）。
>   这是宿主那个模式的既定行为，不是我们写的，也不是我们能拦的；**我们一个字都不动猩红箱**。
> - 服主想把终末之环给玩家：① 在开箱管理里手工加进某个箱子（自定义池模式下，我们永不覆盖/删除你的条目）；
>   ② 或直接发：`/hlt skins unlock <玩家> hat ring_of_the_end`。
> - 将来若要"连自动品质池模式也排除我们的点名条目"，做法是：发现某箱为自动品质池且含点名条目时，
>   移除该条并把箱子切回自定义池（别人的条目原样保留）—— 服主 2026-10-05 明确表示**暂不需要**。

### 2.25 客户端日志定位：11 图腾"跟着头转" + 两个真 bug 的修复（2026-10-07）

服主问"一一这顶挂身体的饰品为什么有时候跟着头转"（**只有这一顶**，其余 7 顶背饰正常），
给了服务端日志和客户端日志。逐条查下来的结论与改动：

**日志证明的三件事**

1. `pifu_11_totem` 的锚点读取**本来就是对的** —— 客户端自检那行写着
   `[pifu] 锚点自检：背部（躯干）7 / 7 顶 [… pifu_11_totem]`，所以"读成 head"的猜想不成立；
   真正的原因是**别处又画了一份在头上**。
2. 客户端 84 个模组里有两个"会自己画/改玩家模型"的：**`jecharacters 4.5.27`**（自定义玩家模型 ⇒
   实体模型不是 `HumanoidModel`）与 **`talkingheads 1.1.3`**（会让**头部槽位里的物品**转向看人）。
   服务端日志里这顶有 **16 次**"已清掉老版本（hat 时期）留下的装备记录 hats:pifu_11_totem"，
   说明它曾有旧装备线残留 —— 两件事叠起来正好解释"有时候 + 只有这一顶"。
3. `PifuMeshModels` 在客户端日志里刷了 **227,007 次** `NullPointerException`（见下），
   把日志撑到 19 MB，这是**我们自己的 bug**，与帽子无关但必修。

**三处修复**

| # | 文件 | 改动 |
| --- | --- | --- |
| 1 | `client/model/PifuMeshModels.java` | `bakeContext.resourceId()` 可能为 null（动态/覆写模型），以前直接丢给 `inHandAlias` → 每次烘焙抛一次 NPE。现在拿不到 id 就原样放行（`resourceId == null → return model`），日志也改用同一个非空局部变量。 |
| 2 | `client/render/HatRenderLayer.java` | **`body` 锚点永不走头部路径**：原版人形模型用 `humanoid.body`；别的模型改为**反射找躯干部件**（字段名含 `body`/`torso`/`chest`/`waist`，或模型树里有 `body`/`torso`/`chest`/`real_body`/`waist`）；**都找不到就这一帧不画** + 记一次 WARN（`找不到躯干部件，这一帧不画`）。头部那三条回退（MoBends → `HeadedModel#getHead()` → 反射找 head）现在**只对 `head` 锚点生效**。理由：宁可不显示，也不锚错位置。 |
| 3 | **新增** `mixin/client/BodyAccessoryHeadContextMixin.java`（登记进 `pifu.mixins.json`） | 在**物品渲染入口**兜底：`ItemDisplayContext.HEAD` + 本模组 `body` 锚点物品 ⇒ 取消渲染。这样**任何渲染线**（原版 `CustomHeadLayer`、`habitrain_skins` 虚拟帽子层、Talking Heads、其它模组）都不可能把背饰画到头上。留两个让开条件：① `BackAccessoryHeadGuard.isRenderingOurselves()`（我们自己画躯干那份走的就是 HEAD 上下文）；② `HatHidingSwitch.hatsHidden()`（衣柜预览靠原版头部层画"正在预览的那顶"，拦掉就会预览成空）。 |

**顺带**：`hat/traffic_cone` 按服主指示改名为 `pifu_traffic_cone`（见 §7 那条）。

**验收**：`Test-PifuJar` **143 项全过**、`verifyPifuCrates` **59 项**、
`verifyPifuGeometry` **10 项**、`verifyPifuResources` **9 项**；`BUILD SUCCESSFUL`。

**同日第二次（服主："之前装备了图腾，重进游戏后它跟着头转" + 客户端 `latest.log`）**

客户端日志先证明**第一轮修复已生效**：`PifuMeshModels` 的 NPE **0 次**（原来 22.7 万次）、
`hat/traffic_cone 没注册上` **0 次**、`pifu_traffic_cone` 已注册、
`帽子 新增 366/幂等 0 失败 0（共 366 顶）`、锚点自检 `背部（躯干）7 / 7 顶 [… pifu_11_totem]` ✅
—— 但问题**依旧**，说明头部那一份来自**别的渲染线**。继续查代码，找到两个还没堵的洞：

| # | 位置 | 漏洞 | 修法 |
| --- | --- | --- | --- |
| 4 | `BackAccessoryHeadGuard.isBodyAccessoryEntity`（新增）+ `HabitrainSkinsHatLayerMixin` | 宿主虚拟帽子层只在 `isDrawnByThisMod`（= "我们这帧确实会画"）时才被取消。**登录瞬间**本模组状态还没同步（衣柜桥接尚未应答），它就自己把那顶画在 `humanoid.head` 上 —— 与服主"重进游戏后跟着头转"的现象完全对上。 | 取消条件取并集：`isDrawnByThisMod \|\| isBodyAccessoryEntity`。后者**只按模型锚点判定**（锚点是 json 里的固有事实，与装备状态无关）：背饰永不许被别的渲染线画在头上，哪怕这一帧没有任何人画它（宁可不显示，也不锚错位置）。 |
| 5 | `HatLoginHandler.clearOwnHatFromHeadSlot`（新增）+ `LivingEntityTickMixin` | 头部槽位里残留的 `hats:<id>` 物品（老装备线 / 命令 / 别的模组塞的）。`dropLegacyRecord` 只清**存档记录**不清**物品**；tick 里那条清槽虽然覆盖玩家（`isCustomOnly` 含 `Player`），但**只在服务端 tick 跑**，登录当帧仍可能已被画出去。 | 登录时显式清一次并打日志 `[pifu] 已清掉头部槽位里残留的本模组帽子 …`；tick 里那条清槽条件放宽为 `entity instanceof Player \|\| isCustomOnly(entity)`（生物戴帽玩法不受影响）。 |

> **注意**：第 5 条是**服务端**逻辑（`common/capability`、`mixin/LivingEntityTickMixin`），
> 所以 **jar 要客户端与服务端都更新**；第 3、4 条是客户端渲染，客户端必须更新。

产物 `pifu-1.21.1-1.0.0.jar`（**8,074,511 B**，sha256 `E217428D…17C1`）。

**真机待验（本仓库无法离线证明）**：① 戴上 11 图腾转头 → 应稳在躯干上（含"重进游戏"这一次）；
② 其余背饰与衣柜预览照常；③ 若某顶背饰整顶看不见，客户端日志里会有那条一次性 WARN，
把日志发回来即可定位是哪个模型的躯干部件没被认出来；④ 登录时若头部槽位里本来有残留物品，
服务端日志会出现 `已清掉头部槽位里残留的本模组帽子 hats:…`。

---

## 3. 目录结构

```text
pifu-mod/
├─ build.gradle / settings.gradle / gradle.properties   # Loom 工程（与主模组同一套版本参数）
├─ gradlew / gradlew.bat / gradle/wrapper/              # Gradle 9.6.1 wrapper
├─ libs/habitrain_lottery-1.1.43.jar                    # 皮肤 API v3 提供者（编译期；运行期玩家也要装）
├─ tools/Test-PifuJar.ps1                               # 离线自检（50 项，挂在 gradle 的 check 上）
├─ tools/add-hat.ps1                                    # 加/删帽子（自动维护模型/贴图/lang/稀有度）
├─ tools/add-skin.ps1                                   # 加/删武器皮肤（自动维护模型/贴图/lang）
└─ src/main/
   ├─ java/com/pifu/
   │  ├─ Hats.java                 # main 入口点
   │  ├─ Config.java               # config/pifu.json
   │  ├─ compat/
   │  │  ├─ PifuSkinRegistrar.java    # ★ habitrain_lottery_skins 入口点：注册 349 帽子 + 32 武器皮肤
   │  │  ├─ HabiEquipBridge.java      # ★ 衣柜 <-> 头顶 双向同步（只用宿主公开 API）
   │  │  ├─ CratePoolAutoConfig.java  # ★ 开服自动把皮肤写进开箱奖池（只增不改）
   │  │  ├─ SreHatRenderHook.java     # 「外部帽子来源」通用钩子（服务端为空）
   │  │  └─ SreHatClientBridge.java   # SRE 帽子面板 → hats:<id>（纯反射，未装 SRE 自动停用）
   │  ├─ common/
   │  │  ├─ hat/       HatManager / HatPart / HatPartCapability / HatItem / HatRarityLoader ...
   │  │  ├─ registry/  HatItemRegistry.java     # 扫描 jar 内模型目录，注册 hats:<id> 物品
   │  │  │             ModResources.java       # ★ 全模组唯一碰 zipfs 的地方（启动崩溃的修法）
   │  │  ├─ network/   HatPacketHandler.java    # 自建通道 hats:main_c2s / main_s2c
   │  │  ├─ server/    ServerHatHandler.java    # 服务端权威写入（内存表 + 存档 + 广播）
   │  │  └─ capability/ HatDataCapability.java  # 存档 hats_hat_data_v2（解锁 + 已装备）
   │  ├─ client/       HatsClient / gui/HatScreen / render/HatRenderLayer + 25 个逐实体 helper
   │  └─ mixin/        LivingEntityRendererMixin（挂帽子层）等 4 个必装 mixin
   └─ resources/
      ├─ fabric.mod.json                  # id=pifu，入口点 + custom.skin_api.version=3
      ├─ pifu.mixins.json / pifu.sre.mixins.json
      ├─ assets/hats/models/item/*.json   # 701 个（349 帽子 + 349 手持 + hatparent/hatparent2/haticon）
      ├─ assets/hats/textures/item/hats/  # 417 png + 131 mcmeta（贴图帧动画）
      ├─ assets/hats/lang/{zh_cn,en_us}.json
      ├─ data/hats/rarity/hat_rarity.json # <id>: COMMON/UNCOMMON/RARE/EPIC/MYTHIC → 皮肤品质（MYTHIC=红，只手工发放）
      ├─ assets/starrailexpress/models/item/skins/<类型>/   # 武器皮肤模型（efikt_ 前缀）
      ├─ assets/starrailexpress/textures/item/skins/<类型>/
      └─ assets/pifu/lang/{zh_cn,en_us}.json                # 武器皮肤名称 + 简介
```

---

## 4. 之后怎么加帽子 / 加皮肤

**两件事都不需要改 Java 代码**：注册器启动时枚举资源目录，把每个文件当一个皮肤自动注册。

### 4.1 加一顶帽子

```powershell
# 从零素材入库（模型 + 贴图 + 中英文名 + 稀有度）
.\tools\add-hat.ps1 -Id my_hat -Model .\my_hat.json -Png .\my_hat.png -En "My Hat" -Zh "我的帽子" -Rarity RARE

# 克隆一顶已有帽子起步（会自动生成 <id>_in_hand.json）
.\tools\add-hat.ps1 -Id my_hat2 -CopyFrom crown

# 做成"背部饰品"（挂到躯干上，不随头转）
.\tools\add-hat.ps1 -Id my_back -Model .\my_back.json -Png .\my_back.png -En "My Back Item" -Zh "我的背饰" -Rarity EPIC -Anchor body

# 完整回滚
.\tools\add-hat.ps1 -Remove my_hat
```

脚本会归一化 `parent`（`hats:item/hatparent`）、贴图引用（`hats:item/hats/<id>`）、
补 `texture_size`，并把 `item.hats.<id>`、`screen.sre.skins.hat.<id>.name` 写进两个语言文件、
把稀有度写进 `data/hats/rarity/hat_rarity.json`，最后重新构建。

#### 背部饰品（躯干锚点）

帽子的挂载点由模型 JSON 里的一个键决定，默认在头上：

```json
{ "hats:anchor": "body", "parent": "hats:item/hatparent", ... }
```

- `body` = 挂到**躯干**上（不随头转动），适合书包、挂件、Q 版小人这类**背部饰品**；
  写 `head` 或不写 = 默认头饰（与现有 349 顶帽子行为完全一致）。

> **入库约定（与服主议定）**：新帽子**默认挂在头上**；只有服主明确说了"挂身上"才用
> `-Anchor body` 入库。当前已发布的躯干锚点帽子共 **7 顶**，它们被钉进自检基线
> （`Test-PifuJar.ps1` 的 `$expectedBodyAnchors`）与客户端运行时锚点自检
> （`SkinModelDiagnostic.BACK_ACCESSORIES`）——丢一个锚点就会构建失败 / 日志报异常：
> `backpack`、`crimson_moon_semblance`、`staff_of_homa`、`war_god_blade`、`wolf_gravestone`、
> `pifu_pod42`（pod42，小亮投稿）、`pifu_11_totem`（11图腾，一一投稿，服主指定挂身上）。

> **素材入库规则（服主 2026-09-29 规定，工具与自检都按此执行）**
>
> **有问题的模型一律不自动修，先报告、由服主决定。**
>
> - `tools/` 里所有"修复类"脚本（`Snap-RotationAngles` / `Fix-1211ModelFormat` / `Fix-MissingTextureKey` /
>   `Fix-IllegalRotations` / `Add-MissingParticle` / `Set-ModelDisplay` / `Convert-Bbmodel`）**默认只跑报告模式**，
>   未经服主同意不得 `-Apply`。
> - 入库前对每份素材出一份**问题清单**（文件名 + 具体字段/数值 + 违反的是哪条 MC 硬约束），
>   由服主决定：① 让作者改后重发；② 授权我做某一种机械转换；③ 这件先不入库。
> - **进不了 MC 的模型（多轴旋转、非法角度、超界坐标、坏 JSON、缺贴图）不入库**——
>   由服主转交作者按 1.21.1 规范重做，而不是由我在包里改写形态。
> - 构建期硬约束（`verifyPifu` / `verifyPifuSprites`）保持开启：一旦有不合格模型进了包，构建直接失败，
>   保证"报告 → 服主决定 → 入库"这条链不会被绕过。

> **投稿数值不得改动（服主 2026-10-03 规定）**
>
> **作者写进模型里的数值就是答案：几何坐标、`display` 的第三人称字段（`rotation` / `translation` /
> `scale`）、UV、贴图尺寸，一律原样入库——不缩放、不重排、不吸附、不"顺手修一下"。**
>
> - 允许的改动**只有入库必需的接线**：贴图引用指向本模组命名空间、丢弃不属于 Java schema 的
>   Blockbench 元数据键（`uuid` / `shade` / `color` / `scope` / `export` …）、生成 `<id>_in_hand`、
>   写 lang、补 `particle` 贴图键（衣柜用它判断"有没有资源"）。
> - **第一人称姿势是包级规矩，不算改数值**：武器皮一律用**第三人称**姿势做第一人称
>   （`firstperson_* := thirdperson_*`；作者只写了右手时，左手按作者自己的写法镜像 Y 旋转）。
>   第 10 条门禁断言只检查**本模组自己的 `pifu_*`** 皮肤。
> - **`efikt_*` 一律原样（服主 2026-10-03 第二次强调：Efikt 不要改）**：Efikt 的 33 套投稿
>   连第一人称姿势都保持投稿原值，任何批量调整都不得包含 `efikt_*`
>   （教训：我按"全部武器皮采用第三人称"批量改了 28 个 `efikt_*` 的第一人称槽位，被服主指出后
>   已逐文件回退——回退源是改动前那份已部署 jar，并逐项校验"除第一人称外无任何差异"）。
> - **禁止**为了"看起来更合适"去改尺寸或摆位（教训：`bat/pifu_modao_qianren` 第一次入库时我把几何
>   与 `display.translation` 一起乘了 0.4，服主指出"我明明写的是 5 6 -0.5，不要做改变"，遂整件按原值重做）。
> - 若数值在 MC 里**表达不出来**（多轴旋转、非 `0/±22.5/±45` 的角度、超界坐标），按上一条规则
>   **出报告、由服主决定**，不得擅自吸附或烘焙——除非服主明确授权那一次机械转换。
> - 自查方式：入库后把包内模型的 `display` 与原文件逐字段比对，并把结果写进交付说明
>   （例：`translation == [5, 6, -0.5] → True`）。
> - **工作方式（服主 2026-10-03 规定）**：**改内容先问，机械动作直接做**——改数值 / 换贴图 / 改名 /
>   动箱子 / 增删皮肤必须先问；构建、部署、跑门禁、写记录可以直接做完再报。
- 读取在 `com/pifu/client/render/helper/HatAnchorHelper`，应用在 `HatRenderLayer`
  （`body` 分支用 `humanoid.body.translateAndRotate(...)`）。MC 会忽略这个未知字段，模型加载不受影响。
- 摆位仍然用模型的 `display.head`（`translation`/`rotation`/`scale`），只是坐标原点从头部换成躯干，
  所以背饰的偏移量要按躯干重新调。
- **手持模型不要写这个键**（`HatAnchorHelper` 只读基础模型；入库脚本若发现手持版里有，会直接删掉）。
- 抽奖入池**无需额外操作**：背饰就是普通 `hat` 类型皮肤，`CratePoolAutoConfig` 按稀有度→品质
  自动补进对应箱子（COMMON→木纹 / UNCOMMON→钴蓝 / RARE→紫晶 / EPIC→镀金）以及棱彩箱，
  下次开服写入；想单独控制就在 `config/pifu.json` 调权重。**例外**：红色品质 `MYTHIC` 与
  `MANUAL_ONLY` 点名清单里的条目**一个箱子都不进**（棱彩箱也不进），由服主手工加（见 §5.2）。
- 自检会断言：`hats:anchor` 只能是 `head`/`body`、手持模型里不得出现该键、躯干分支真实存在于字节码里。

> 模型引用**多张贴图**时（少数帽子是这样）：第一张写成 `<id>.png`，其余写成 `<id>_2.png`、`<id>_3.png`…
> 用 `-Png a.png,b.png` 按模型 `textures` 里的顺序传入；数量对不上脚本会直接报错而不是写出半成品。

#### 逐帧动画帽子（多模型播放）

帽子可以用**多个模型轮流渲染**来播放动画（"张开 / 收拢"这类**造型**变化；纯花纹变化请用 mcmeta 贴图动画）。

```powershell
.\tools\add-hat.ps1 -Id my_anim -Model .\pose0.json -Frames .\pose1.json,.\pose2.json `
                    -Png .\my_anim.png -En "My Anim" -Zh "<中文名>" -Rarity EPIC
```

- **素材约定**：基础模型 `<id>.json` 本身是**第 0 帧**，额外帧命名 `<id>__f1.json`、`<id>__f2.json`…
  帧数不限，但每帧都是一个独立烘焙模型 + 一次物品注册，**建议 ≤ 8~12 帧**；所有帧**共用同一张贴图**。
- **帧模型不是独立帽子/皮肤**：它们只注册物品（唯一目的是让 MC 把它烘焙出来给渲染层用），
  `HatItemRegistry` 不把它们放进帽子列表、`PifuSkinRegistrar` 也不注册成皮肤 ——
  所以**衣柜、奖池、解锁记录里始终只有一顶帽子**。有 5 条离线断言盯着这件事。
- **播放**：`HatRenderLayer` 按实体自己的 `tickCount` 取帧（每个客户端各算，暂停/重载/重生都不会错位）。
  默认**来回播**（0→1→2→1→0…，适合开合动作）。配置在 `config/pifu.json`：

  | 键 | 默认 | 说明 |
  | --- | --- | --- |
  | `enableHatFrameAnimation` | `true` | 是否启用逐帧动画 |
  | `hatFrameTicksPerFrame` | `8` | 每帧持续 tick 数（20 tick = 1 秒；8 ≈ 每秒 2.5 帧，冷眸蛊一个开合周期约 1.6 秒） |
  | `hatFramePingPong` | `true` | `true` = 来回播；`false` = 单向循环（0→1→2→0…） |

- **作者注意**：每帧必须是**真正不同的几何**（比元素 `from/to` 或 `rotation`），只旋转"组(group)"是没用的——
  MC 的模型 JSON **忽略组变换**；导完先自己比对两个 JSON 是否不同。
> `-Remove` 会把这些多贴图一并删掉，并且**加完再删之后，语言与稀有度文件与操作前逐字节一致**（已实测）。

帽子素材的硬约束（违反会紫黑或位置全乱，详见 `E:\pifu\帽子皮肤制作工程文档.md`）：

- `parent` 必须是 `hats:item/hatparent`（或像 `xiaohua_mask` 那样自带 `display.head`）；
- `texture_size` 必须等于贴图真实像素尺寸；
- 元素旋转只允许单轴、`angle ∈ {-45, -22.5, 0, 22.5, 45}`；
- 每个面 `"texture": "#k"` 里的 `k` 必须在**本模型**的 `textures` 里；
- 贴图文件名只用 `A-Za-z0-9_.-`；
- `id` 小写、发布后永不改（解锁记录、奖池条目、图标名全按 id 走）；
- 动态帽子 = 竖排帧贴图 + `<id>.png.mcmeta`（`{"animation":{"frametime":2,"interpolate":true}}`）。

### 4.2 加一套武器皮肤

```powershell
.\tools\add-skin.ps1 -Type knife -Id efikt_my_blade -Model .\blade.json -Png .\blade.png `
    -En "My Blade" -Zh "我的刀" -DescZh "一句话介绍。（作者Efikt）" -DescEn "One line. (by Efikt)"

# 一次收一整包（原始 Blockbench 导出：一堆「<名字>.json + <名字>.png」）
.\tools\import-skin-pack.ps1 -Manifest .\manifest.json -Src .\素材目录 -Apply
```

`-Id` 前缀必须是注册器接受的两个之一：`efikt_`（Efikt 的投稿）或 `pifu_`（本项目后续收录、
作者未署名的素材）。批量工具会读 UTF-8 清单（`{"maxTextureSize":256,"skins":[{type,id,zh,en,descZh,descEn,src}]}`），
逐个调用 `add-skin.ps1`，并把**过大的贴图按比例降采样**——素材常是 AI 放大过的
1024²/1250²，一张就占 100 万像素，方块图集（4096²=1670 万像素）装不下几十张。
降采样是**视觉无损**的：模型 UV 是 0..16 网格、按 `texture_size` 等比映射，贴图与
`texture_size` 一起缩小 ⇒ 每个面落在同一相对位置（本包现有武器贴图 16²~256²，256 是上限）。

- 类型目录：`knife` / `revolver` / `bat` / `grenade`（**枪的模型目录是 `revolver`**）；
- **摆位（`display`）必须齐全**：MC 按 `ItemDisplayContext` 取变换，**缺哪个上下文就用"无变换"**。
  第三方素材（Bedrock 出处的那类）常常只写 `thirdperson_righthand`、没有 `firstperson_righthand`，
  于是第一人称手持时模型糊在手上、位置全错。平面贴图武器直接用原版那一套：

  ```powershell
  .\tools\Set-ModelDisplay.ps1 -Profile handheld -Filter 'pifu_*.json' -Exclude '*_in_hand.json' -Apply   # 装原版 item/handheld
  .\tools\Set-ModelDisplay.ps1 -Profile none     -Filter 'pifu_*_in_hand.json' -Apply                     # 手持版改为继承
  ```

  `handheld` 那份逐字取自原版 `minecraft:item/handheld`（+ `item/generated` 的 ground/head/fixed），
  是**为平面贴图武器设计**的，正好对应像素立牌建模；`none` 用于瘦身的手持变体——**手持时宿主优先渲染
  `<id>_in_hand`**，它若自带摆位就会覆盖基础模型的姿势（`add-skin.ps1` 以前塞的是帽子包那套偏移）。
- **id 前缀必须是 `efikt_`**：源 mod 的 320 条官方皮肤与本包**同目录同名**，
  注册器只收这个前缀，其余跳过并打 warn（旧工程曾把 320 条官方皮肤误当自家内容注册）；
- 多贴图模型同样用 `-Png a.png,b.png`（例如官方的 `efikt_neon` 就引用 neon1 + neon2 两张）；
- 加完直接 `/hlt reload`，或在开箱管理界面把它加进奖池。

### 4.3 语言键（宿主衣柜读取顺序）

| 内容 | 主键 | 回退键（本包在用的） |
| --- | --- | --- |
| 帽子 | `skin.habitrain_lottery.hat.<id>` | `screen.sre.skins.hat.<id>.name` |
| 武器 | `skin.habitrain_lottery.<类型>.<id>` | `screen.sre.skins.<类型>.<id>.name` / `.desc` |
| 物品名 | — | `item.hats.<id>` |

---

## 5. 抽奖（开箱）集成

### 5.1 主模组的开箱机制（1.1.43）

- 箱子不是方块，而是一对账户道具：`habitrain_lottery:crate_<id>` + `habitrain_lottery:key_<id>`；
  开一次消耗 1 箱 + 1 钥匙。发箱钥：`/hlt crates give <玩家> crate_amethyst 3`（钥匙写 `key_amethyst`）。
- 六套内置箱：`woodland` 木纹（白）、`cobalt` 钴蓝（蓝）、`amethyst` 紫晶（紫）、`gilded` 鎏金（金）、
  `crimson` 猩红（红）、`prismatic` 棱彩（全品质）。**主模组一个箱子都没预置内容**：六个箱在新世界里
  全是「停用 + 空奖池」（作者自己的 `RewardEditorSmoke` 里就有 `fresh-server-empty-pools` 这条断言）。
  棱彩箱只是"设计上用来装全品质混合"的那一个（`prism = true`）：只有在**旧的自动品质池**模式
  （`customPool = false`）下才会自动装入全部品质的已注册皮肤；而 1.1.39 起界面保存一律固定
  `customPool = true`，所以它默认就是空的。
- 配置：`<world>/habitrain_lottery/config/crates.json`，`schemaVersion` 必须是 5，箱子写在 `crates.<id>`。
  只在**开服时读一次**，之后每次保存整体回写；**没有 `/hlt reload`**，所以手改必须停服改。
- 规则：唯一可保存的是 `rewardMode = "unified_pool"` —— 每箱抽 `rollCount` 次（1–10），
  每次从**同一个权重池**里抽；概率 = **该项权重 ÷ 本次所有合格候选权重之和**；
  权重 0 = 停用该项；**没有保底**（`minimumSkinCount` 被主模组强制写 0）；
  `duplicateProtection`（优先未拥有）会改变分母；每箱还有五品质各自的周/月**物资产出配额**。
- 候选皮肤只来自扩展通过 `habitrain_lottery_skins` 入口点注册的皮肤。主模组不内置任何皮肤，
  上游 SRE 那 320 条官方皮肤也不在这条链路里。
- 写入口：只有 Mod Menu →「开箱管理」界面（需单人世界房主，或服务器 OP + MenuGate 授权）。

### 5.2 pifu 自动写入的分箱与规则

**帽子按稀有度分箱**（跟箱子自己的 `tier` 走）：

| 箱子 | `tier` | 自动放入的帽子 |
| --- | --- | --- |
| 木纹 `woodland` | `white` | 169 顶白帽 |
| 钴蓝 `cobalt` | `blue` | 60 顶蓝帽 |
| 紫晶 `amethyst` | `purple` | 60 顶紫帽 |
| 鎏金 `gilded` | `gold` | 60 顶金帽 |
| 棱彩 `prismatic` | `white`+全品质 | **全部**（帽子 + 全部武器皮肤），开一箱什么都能出；**点名"只手工发放"的条目除外**（见下） |
| 猩红 `crimson` | `red` | **一律不放**（我们的条目一条都不进红箱，包括红色品质的帽子） |

> **红色品质 = 手工发放（2026-10-05 服主约定）**：稀有度 `MYTHIC`（红色，宿主 `SkinQuality.RED`）
> 的条目**不进任何奖池** —— 四个品质箱、红箱、**连棱彩箱也不放**，由服主在 Mod Menu → 开箱管理里自己加。
> 名单写在 `com/pifu/compat/CratePoolAutoConfig.java` 的 `MANUAL_ONLY`（目前是 `hat/ring_of_the_end` 终末之环），
> 开服时会打一行 `[pifu] 按服主要求，这些条目不进任何奖池（含棱彩箱）…`；服主手工加进去的条目**不会被覆盖或删除**。
> 离线行为测试里有一条断言盯着这件事（`verifyPifuCrates`：manual-only hat is in no crate at all）。

**武器皮肤按武器类型分箱**（类型 = `assets/starrailexpress/models/item/skins/<类型>/` 的目录名），
箱 id 全部在 `config/pifu.json` 里可改：

| 武器类型 | 箱子 | 颜色 | 配置项 / 默认值 |
| --- | --- | --- | --- |
| 刀 `knife` | `amethyst` | 紫晶 | `weaponCrateKnife` = `"amethyst"` |
| 枪 `revolver` | `gilded` | 鎏金 | `weaponCrateRevolver` = `"gilded"` |
| 棍 `bat` | `woodland` | 木纹 | `weaponCrateBat` = `"woodland"` |
| 手雷 `grenade` | `cobalt` | 钴蓝 | `weaponCrateGrenade` = `"cobalt"` |

- **猩红箱 `crimson` 是硬性拒绝的**：任何一个 `weaponCrate*` 配成 `crimson`，只会记一条警告并让该类型
  回退到默认箱（我们没有任何红色品质内容，红箱不是我们该进的箱子）；留空也等于用默认箱。
- 帽子的归属**不硬编码**：按箱子自己的 `tier` 字段匹配皮肤品质，所以你在界面上把某个箱子的品质改掉，
  帽子归属会跟着变；武器皮肤不受 `tier` 影响，只看上面这四项。
- 棱彩箱不受 `tier` 影响（它是全品质箱），只要 `cratePoolPrismaticAllQualities` 为真就拿全部（默认 `true`）；
  想只靠五个品质箱分发，把它设成 `false` 即可。棱彩箱里的条目**永远不会**被迁移删掉。
- 权重 0 表示「这一组不投放」（不会写入 0 权重条目，否则主模组会判「启用了却没有正权重皮肤」而拒绝整份配置）。
- 早期版本已经写好的奖池（武器皮肤全在紫晶箱 + 棱彩箱）会在开服时**按类型自动归位**：
  只有本模组注册的武器皮肤会被移动，权重与服主在界面上改过的值不会被覆盖；已经在目标箱里的条目原样不动。

被填的箱子同时还会拿到作者配方的那两条附加奖励（**只在原本空白的箱子上加**，你配置过的箱子一条都不碰）：

| 附加奖励 | 默认值 | 说明 |
| --- | --- | --- |
| 绿苹果 ×80 | 权重 **30** | 宿主文档示例就是「80 个 / 权重 30 / maxPerOpen 1」 |
| 乘客阵营卡 ×1 | 权重 **30** | 作者冒烟测试里用的就是 `cardKind = "civilian"`；可换成 `neutral` / `neutral_for_killer` / `killer` / `self_select` / `limit_break` |

注意宿主的规则：**皮肤、绿苹果、角色卡共用一个权重池**，所以这两条会摊薄皮肤概率
（例如紫晶箱里 60 顶紫帽 + 50 套刀皮肤 = 110 条 × 100 = 11000，加上 30 + 30 之后每条皮肤约 0.91%，苹果/卡各约 0.27%）。

### 5.3 作者自己用的数值（供你定权重参考）

| 来源 | 数值 |
| --- | --- |
| 宿主 `CrateService.DEFAULT_SKIN_WEIGHT` | **100** —— 旧的自动品质池给每条同品质皮肤就是这个权重 |
| 宿主的品质产量节奏 `DEFAULT_WEEKLY` | 白 2000 / 蓝 1000 / 紫 500 / 金 160 / 红 40 → 比例约 **100 : 50 : 25 : 8 : 2**（月额度是它的 4 倍） |
| 宿主文档 `docs/crate-catalog.md` 的示例 | 皮肤 `100` 与 `25`（同一池里 4 倍差距）；**绿苹果 `amount 80 / weight 30 / chance 0.25 / maxPerOpen 1`**；示例 `rollCount 3`、`duplicateProtection true`；配额示例 白 2000/周、蓝 200/月、紫 80/月、金 12/周、红 5/月 |
| 宿主冒烟测试 `tools/crate-smoke` 里的真实配方 | `CrateSmoke`：绿苹果 `amount = 80` + 角色卡 `type = "card" / cardKind = "civilian"`；`CrateSaveNetworkSmoke`：绿苹果 80、角色卡 civilian `amount = 3`；`RewardEditorSmoke`：角色卡 `weight 10 / chance 0.5` |
| 旧皮肤包（上一代）作者的取值 | 出皮肤概率 `0.3`（其余退金币）、池名「新的武器卡池」、**`forcePoolSettings=false`**（更新 mod 绝不覆盖服主改过的数值） |
| **pifu 的默认** | 帽子 **100**、武器皮肤 **100**（= 宿主默认权重）；附加奖励 绿苹果 **80 个 / 权重 30** + 乘客阵营卡 **1 张 / 权重 30**（照作者的文档示例与冒烟测试）；棱彩箱也放全部皮肤。帽子与武器皮肤同权最直观；想让武器皮肤更稀有就把它调小（例如 25，即宿主文档示例的比例） |

### 5.4 怎么改、怎么关（`config/pifu.json`）

```json
{
  "autoCratePool": true,                     // 总开关：false = 完全不动开箱配置
  "forceCrateWeights": false,                // true = 用下面的权重覆盖已有条目（默认只补缺失）
  "cratePoolPrismaticAllQualities": true,    // true（默认）= 棱彩箱放全部皮肤；false = 棱彩箱保持空
  "crateWeightHat": 100,                     // 帽子的权重；0 = 帽子不投放
  "crateWeightWeapon": 100,                  // 武器皮肤的权重；0 = 不投放（例如 25 更稀有）
  "weaponCrateKnife": "amethyst",            // 刀进哪个箱子（默认紫晶）
  "weaponCrateRevolver": "gilded",           // 枪进哪个箱子（默认鎏金）
  "weaponCrateBat": "woodland",              // 棍进哪个箱子（默认木纹）
  "weaponCrateGrenade": "cobalt",            // 手雷进哪个箱子（默认钴蓝）；四个里配成 crimson 会被拒绝并回退到默认箱
  "crateExtraRewards": true,                 // 首次入池时是否顺带放绿苹果 + 角色卡
  "crateExtraAppleWeight": 30,               // 绿苹果权重；0 = 不放
  "crateExtraAppleAmount": 80,               // 绿苹果每次数量
  "crateExtraCardKind": "civilian",          // 角色卡种类（civilian/neutral/neutral_for_killer/killer/self_select/limit_break）
  "crateExtraCardWeight": 30,                // 角色卡权重；0 = 不放
  "crateExtraCardAmount": 1                  // 角色卡每次数量
}
```

- 想恢复「一套品质均匀随机、每箱一次」的默认手感：保持 `100 / 100` 即可
  （`rollCount` 默认就是 1，`duplicateProtection` 默认 false = 不重复保护）。
- 想先单箱试水：把 `autoCratePool` 设为 false，自动入池就不会再改任何东西，
  已经写进去的条目不会被删除，你在界面上手工调完再打开开关也不会被覆盖。
- 角色卡种类写错不会写坏配置：会退回 `civilian` 并在日志里警告一条。

### 5.5 概率怎么算（要改配额时看这里）

同一箱里 **皮肤、绿苹果、角色卡共用一个权重池**。假设紫晶箱里 60 顶紫帽 + 50 套刀皮肤
（都 100 权重），总权重 11000，那么随机抽到某一顶紫帽的概率是 100/11000 ≈ 0.91%。
如果在界面上再给绿苹果加一条 `weight 30`，分母变成 9230 —— 所有皮肤的概率都会被摊薄一点。
每箱五品质的周/月**物资产出配额**到了上限会把该品质的候选整体剔除（皮肤按自身品质计 1，
苹果/卡按数量计入白色），所以「基础概率」和实际手感不一定相同。

---

## 6. 验证

### 6.1 已离线证明（`tools/Test-PifuJar.ps1` 142 项 + `Test-CratePoolWrite.ps1` 58 项 + `Test-ModResources.ps1` 9 项 + `Test-PifuQuadMath.ps1` 10 项 = 219 项）

数量类的断言分两层，这样**以后加帽子/加皮肤不会让自检红掉**，但**丢内容一定会红**：
「jar 里的数量 == 源码目录里的数量」（证明没有资源被 `processResources` 吃掉）
+ 「不低于移植基线」（帽子 349 / 武器皮肤 32 / 模型 701 / 贴图 417 / 动图 131）。

- **元数据**：mod id / 三个入口点 / mixins 列表 / `depends habitrain_lottery >= 1.3.0` +
  `habitrain_lottery_skin_api: "*"` / `custom.skin_api.version == 3` / `skin_effects.version == 1`。
- **mixin**：两个配置的 package 名、`required` 标志、注册的 mixin 类**都真实存在于 jar**、
  且退役的 4 个 mixin 没有残留。
- **字节码**：全部 `com/pifu/**` class 里**不含**任何指向 `LotteryConfigService` /
  `PoolConfigModels` / `SkinsQualityConfig` / `LotteryManagerBridge` / `PoolCoverLookup` 的引用；
  注册器确实引用了 `SkinQuality` / `SkinItems` / `SkinEffects`；桥接只引用公开的
  `HabiSkinPlayerApi`。
- **帽子内容**：模型 701 / 手持 349 / 可注册帽子 **349** / 贴图 417 / 动图 mcmeta 131；
  每顶帽子都有 `_in_hand`；每个模型都有定位方式（parent 或自带 `display.head`）；
  **每个模型引用到的贴图都在 jar 里**；两个语言文件里每顶帽子都有 `item.hats.<id>` 与
  `screen.sre.skins.hat.<id>.name`。
- **武器皮肤**：注册 **97** 套（刀 50 / 球棒 25 / 枪 12 / 雷 10；`pifu_*` 与 `efikt_*` 合计，排除清单以外）；除 `efikt_lei` 外都有 `_in_hand`；
  每套在 `assets/pifu/lang/*.json` 里都有 `name` + `desc`。
- **zipfs 纪律**（`tools/Test-ModResources.ps1`，跑真的 `ModResources`）：先复现"同一个 jar 被打开两次会抛
  `FileSystemAlreadyExistsException`"（= 2026-09-28 的崩溃机制），再断言修复后**不抛异常**、
  能列出目录、重复调用幂等、Fabric 容器视图优先、缺目录时干净返回 null；`Test-PifuJar.ps1` 另外断言
  全部 `com/pifu/**` 里只有 `ModResources` 引用 `newFileSystem`，且两个调用方都走 `resolveDir`。
- **模型内容合法性**（对全部 766 个模型）：旋转角必须 ∈ {−45, −22.5, 0, 22.5, 45}（MC 会**整模拒绝**）；
  每个面的 `#key` 必须在该模型的 `textures` 段里存在（`#missing` 哨兵除外）；
  **每个模型必须自己声明 `particle` 或从本包祖先继承**（宿主衣柜就是靠粒子贴图判定"缺资源"的，见 2.8）。
- **锚点**：`hats:anchor` 只能取 `head`/`body`；手持模型里不得出现该键；`HatRenderLayer` 的躯干分支
  必须真实存在于字节码里（背部饰品就靠它，见 4.1）。
- **老版本装备线退场 / 去重（2026-09-30，见 2.4）**：渲染状态带「衣柜线已知」标记
  （`HatPart` 的 `HostLineKnown` 读写 + `setHostLineKnown`）、`HabiEquipBridge` 会置位
  （`markHostLineKnown`）、`HatManager` 只有在该标记缺席时才回退到 SRE 老线
  （`isHostLineKnown`）、登录回灌也有同一道门禁（`HatLoginHandler`）；
  注册器逐顶记账（`isOwnHatSkin` / `hasRecordedHatSkins`）且桥接只镜像名单内的皮肤；
  两条去重 mixin 分别接的是 `BackAccessoryHeadGuard.isDrawnByThisMod` 与
  `BackAccessoryHeadGuard.isOwnHatInHeadSlot`。
- **命名空间卫生**：没有往 `assets/habitrain_lottery/` 里塞资源；武器模型仍留在
  `starrailexpress` 命名空间（65 个 json，与官方皮肤同目录但 id 前缀不同）。
- **开箱集成**：`CratePoolAutoConfig` 在 jar 里、走宿主 `CrateService` 写入、只筛本模组皮肤
  （`providerOf`）、不碰已退役的宿主 API。
- **开发期守卫**：全部工具脚本都是纯 ASCII（PowerShell 5.1 会把无 BOM 的 UTF-8 脚本按 ANSI 解码，
  中文会吞掉紧随语句），且**不给只读自动变量赋值**（`$pid`/`$home`/`$host` 会让脚本在某个分支上
  静默失败）；`Config` 暴露全部 12 个开关（`mirrorHostEquippedHat` + 11 个开箱项）。
- **开箱写入行为**（`tools/Test-CratePoolWrite.ps1`，把真的 `CratePoolAutoConfig` 对着宿主桩件真跑）：
  空世界首次入池 5 个箱子（四个品质箱 + 棱彩箱）各自的条目与启用状态（棱彩箱拿到全部、且不含别的皮肤包的皮肤）、
  绿苹果 80/权重 30 与乘客阵营卡 1 张/权重 30 只出现在被填的箱子上、猩红箱保持空白停用、
  第二次启动不再写盘、服主改过的权重 7 与 250 原样保留、
  有正权重的箱子即使停用也不被启用（且不会给它加苹果/卡）、`forceCrateWeights` 才覆盖、
  权重 0 = 该组不投放、棱彩箱可以关掉、`crateExtraRewards=false` 与非法角色卡种类的降级、
  `autoCratePool=false` 与宿主未就绪/写入被拒时的安全行为、tick 入口只执行一次。

### 6.2 只能在真机验证（本仓库无法离线证明）

1. **上游 starrailexpress 4.3.0 的三个软 mixin**（`ItemSkinManagerHatTypeMixin`、
   `HatNameMarqueeMixin`、`HatNameMarqueeListMixin`）：它们的注入点在 jar 里**存在**
   （已用 `star_rail_express-4.3.0.jar` 核对过类名），但方法签名是否仍匹配、注入是否成功，
   要装客户端跑起来看日志。它们都是 `required: false`，注入失败只会静默跳过，不会崩。
2. **衣柜装备 → 头顶显示**：整条链路（宿主 `equipped()` → 桥接 → `PacketSyncHatPart` → 渲染层）
   只能联机实测。日志里会打印
   `[pifu] 衣柜桥接已启用...` 与 `[pifu] 皮肤注册完成...`，对照 `HabiEquipBridge` 的行为即可定位。
3. **重启后帽子仍在**（2.5 的修复）需要一次真实的服务端重启验证。
4. **老版本帽子不再粘在头上 / 头上只有一顶**（2.4 的修复）也要真机看一眼，最省事的验法：
   找一个 hat 时期在 SRE 面板或老界面里装备过帽子的老玩家号，进服后
   ① 衣柜里没有本模组帽子时，头顶不该出现任何本模组帽子；
   ② 衣柜里装备一顶帽子时，头顶只有那一顶（换帽子时不出现"两顶并排"）；
   ③ 日志里应出现一次 `[pifu] 衣柜里没有装备本模组的帽子 → 已摘下头顶残留的 hats:…`（如果他确实有残留）。
   注意：衣柜里装备的是**别的皮肤包**的帽子（例如 `spring_hat`）时，本模组不画，
   那一顶由 `habitrain_skins` 自己渲染——这是刻意的，日志里不会有摘帽记录。
5. `xiaohua_mask` 是没有 `parent`、自带 `display.head` 的手工模型：自检按「有定位方式」放行，
   游戏内是否对齐需要看一眼。
6. `grenade/efikt_lei` 仍在 `PifuSkinRegistrar.EXCLUDED_SKINS` 里（模型 `textures` 段缺失、
   没有对应 png）。补好素材后在那个列表里删掉这一项即可恢复，不需要改其它任何地方。
7. **开箱奖池的自动写入**只有离线行为断言，真机要看一次：
   首次开服日志里应出现
   `[pifu] 开箱奖池已自动更新：新增 … 条皮肤条目（{woodland=169, cobalt=60, amethyst=92, gilded=60, prismatic=381}）…`，
   然后进 Mod Menu →「开箱管理」确认五个箱子已启用、条目权重正确，再 `/hlt crates give <你> crate_amethyst 1`
   与 `key_amethyst 1` 实际开一次。若日志是「写入失败（宿主返回 …）」，照 5.4 关掉
   `autoCratePool` 改用界面手工配置即可，不影响帽子/皮肤本身。
8. **衣柜（N 键）预览只有一顶帽子**（2.10 的修复）：对着右侧模型逐项看——预览一顶没戴的帽子、
   预览"不戴帽子"、关掉界面回世界，都不该出现两顶或缺顶。日志里会有一条
   `[pifu] 已接入哈比列车本体的「隐藏所有帽子」开关…`；没装 SRE 时是
   `[pifu] 未检测到哈比列车本体（io.wifi.starrailexpress.SREClientConfig）…联动不启用`（此时行为与修复前一致）。
9. **技能适配**（2.11 的改动）：按 `docs/帽子技能适配-改动清单.md` 第 3 节的 14 个场景逐条对拍，
   重点是四条 —— ① 伪装（`DISGUISE` 效果）时帽子不显示；② 固定皮肤（阿蒙类角色）帽子不显示；
   ③ 变形 / 窃皮 / 易容 / 分身时帽子跟随**被显示者**（与身体皮肤一致，不出现本人那顶）；
   ④ `showOwnHatOnly` / 大厅 / 旁观三条开关生效。另外确认生物已不再戴帽子（`playerOnlyHats=true`），
   把 `honorSreHatRules` 或 `playerOnlyHats` 设为 `false` 能一键退回。日志里应出现
   `[pifu] 已接入…「显示身份」解析`、`[pifu] 已接入伪装配方…`、`[pifu] 已接入…「只看自己的帽子」开关`。

---

## 7. 已知边界

- 本模组**只注册目录与渲染，不发放**：谁拥有帽子由宿主的世界存档
  （`<world>/habitrain_lottery/players/<uuid>.json`）决定；扩展不能自己往奖池塞条目。
- 帽子的**真实头部槽佩戴**仍是宿主的原版物品路径；本模组走的是「虚拟帽子渲染层」。
  头部槽位里那份本模组帽子由本模组隐去（见下面的去重条），所以不会出现两顶。
- 本模组自带帽子界面（默认按键 `H`）与 `hats_hat_data_v2` 存档仍然可用；
  它和衣柜通过 `HabiEquipBridge` 保持一致，`mirrorHostEquippedHat=false` 可以让两者互不干涉。
  **该界面默认关闭**（`config/pifu.json` 的 `enableHatGui`，默认 `false`）——关闭时**连按键都不注册**，
  所以不占用 `H` 键、按键设置里也不会多出一行；界面代码（`HatScreen` / `HatKeybinds`）完整留在包里，
  改成 `true` 即可恢复，不需要重新编译。
  **而且它现在只读**：① 预览**固定不画任何帽子**（`HatRenderLayer` 对
  `HatScreen.getPreviewEntityForRendering()` 直接跳过，`HatScreen` 也不再往 `HatPart` 里塞选中的帽子）；
  ② 点选 / `?` 随机 / `X` 卸下三个动作都被 `HatScreen.canEquip()`（恒 `false`）挡住。
  这样它不可能再产出"第二顶帽子"——装备只有衣柜一条线。
  存档里的 `EquippedHat`（老界面时代的记录）在衣柜线可用时**不再参与渲染**（见 2.4）。
- 上游/宿主的资源与逻辑都没有被本模组覆盖：武器皮肤只往 `starrailexpress` 命名空间
  **新增** `efikt_` 前缀的文件。
- **与另一个皮肤包 `habitrain_skins`（作者的皮肤包，1.0.48）共存**：历史上只有一处冲突，
  **`hat/traffic_cone`**——它先注册了这个 id，于是本模组那一顶（`hats:traffic_cone`）没能进皮肤目录：

  ```text
  [pifu] 帽子皮肤 hat/traffic_cone 没注册上：Conflicting skin registration for hat/traffic_cone
  [pifu] 皮肤注册完成：帽子 新增 348/幂等 0 失败 1（共 349 顶）…全局 API 皮肤 394 个
  ```

  > **已解决（2026-10-07，服主指示"路障帽换名字"）**：本模组那一顶已整体改名为
  > **`pifu_traffic_cone`**（交通锥）—— 模型 `pifu_traffic_cone.json` / `pifu_traffic_cone_in_hand.json`、
  > 贴图 `pifu_traffic_cone.png`、语言键 `item.hats.pifu_traffic_cone` +
  > `screen.sre.skins.hat.pifu_traffic_cone.name` 全部同步；显示名仍是「交通锥」（英文 Traffic Cone）。
  > 因为帽子 id 是**直接从 `assets/hats/models/item/*.json` 枚举**出来的
  > （`PifuSkinRegistrar.HAT_MODELS_DIR`），改名只动了资源，**Java 一行没改**；
  > `HabiEquipBridge` / `Test-PifuJar.ps1` 里那几处 `traffic_cone` 只是**记录这次事故的注释**，
  > 保留作历史（不再影响行为）。
  >
  > ⚠️ **副作用（已知、可接受）**：衣柜里会出现**两顶交通锥** —— 对方那顶（`habitrain_skins` 的
  > `hat/traffic_cone`）与本模组这顶（`pifu_traffic_cone`），中文名相同。要一眼区分只需改
  > `item.hats.pifu_traffic_cone` / `screen.sre.skins.hat.pifu_traffic_cone.name` 两条语言值
  > （改内容，需服主点头）。另外老物品 `hats:traffic_cone` 不再存在（它从未成为皮肤、也从未进奖池，
  > 只有命令/创造模式发出来的才会变成"未知物品"）。
  >
  > 顺带说明另一条**不用管**的日志：`Skin <类型>/<id> declares model … but no such model could be baked`
  > 在客户端日志里对**全部 475 个皮肤各出现 2 次**（帽子和武器都有），是宿主在烘焙顺序早期的一次性提示，
  > 不是某一件素材的问题。
- **重复副本一律只留一份（2026-09-30 起覆盖全部本模组帽子，不再只管背饰）**：
  `habitrain_skins` 的 `client/hat/HatPlayerLayer.render(...)` 会按宿主的帽子装备状态取一个物品栈
  （对我们这些帽子就是 `hats:<id>`）在**头部**再画一次，而本模组的 `HatRenderLayer` 也会画同一顶；
  原版 `CustomHeadLayer` 还会画头部槽位里的非盔甲物品。修法：`pifu.habitskins.mixins.json` 与
  `pifu.mixins.json` 里的两个软 mixin（目标模组没装/改版就自动跳过）在入口取消那些重复份。
  判定只看本模组自己的数据（`HatManager.getHat` + `hats:` 命名空间），所以**别人的帽子
  （含该模组自己的弹簧帽/路障帽）一律放行**，仍然由它们自己渲染。
  开关：`config/pifu.json` 的 `hideBackAccessoriesOnHead`（默认 `true`；
  设为 `false` 就回到"两份重复"的旧表现，只影响显示，不影响解锁与奖池）。

---

## 8. 作者署名（投稿台账）

署名写在**中文名**里（英文名一律不带署名，这是既定惯例），格式 `名字（作者投稿）`。
下表是全部有署名的条目，改动名字前请先看这里——**名字一旦发布就不再改**。

| 作者 | 数量 | 条目（id） |
| --- | --- | --- |
| **长青** | 4 | `backpack` 背包 ★、`war_god_blade` 战神之刃 ★、`five_emperor_mask` 长生道五帝面具、`zhensha_talisman` 镇煞符 |
| **小鱼** | 28 | 帽子 7：`staff_of_homa` 护摩之杖 ★、`crimson_moon_semblance` 赤月之形 ★、`wolf_gravestone` 狼末 ★（写的是"制作"）、`galaxy_spark` 银河火花、`celestial_ember_scepter` 苍穹余烬权杖、`mahoraga_wheel` 魔虚罗之轮、`ring_of_the_end` 终末之环 ★（**红色品质**、挂躯干、30 帧旋转动画贴图、不进任何箱子；中文名「终末之环（小鱼投稿）」）。**武器皮肤 21**：`pifu_modao_qianren` 魔刀千刃（棒球棍）、`pifu_excalibur_morgan` 黑化EX咖喱棒（原名黑圣剑；棒球棍，149 方块中的 69 个走自建几何）、`pifu_huanyu_zhipei` 寰宇支配之剑（刀，16 网格 84 方块）、`pifu_singularity_sheriff` 奇点正义（枪，284 个平面片的图片转像素模型，贴图为原图 1536×1432）、`pifu_polaris` 北极星（刀，938 个平面片的图片转像素模型，原图 4992×896 入包时等比压到 256×46）、`pifu_laoganma` 老干妈（雷，982 方块，贴图 64×64）、`pifu_crescent_cat` 新月猫（雷，388 方块，贴图为 82 帧猫猫动画条 32×2624）；**另 14 套由服主 2026-10-04 指认（投稿文件名未署名）**：`pifu_gugugaga` 咕咕嘎嘎、`pifu_taiji` 太极、`pifu_apple_cart` 找一车苹果弄你、`pifu_huomao_yizhang` 火冒yi杖、`pifu_fire_charge` 烈焰弹（雷）、`pifu_edg_standard` EDG标配、`pifu_minimal_pistol` 极简手枪、`pifu_ion_justice` 离子正义、`pifu_western_future` 西部未来、`pifu_peashooter` 豌豆射手、`pifu_chomper` 食人花（枪）、`pifu_tianxuan_blade` 天玄刀、`pifu_yanzang` 炎藏、`pifu_cigarette` 香烟（棍）——武器皮一律只采第三人称姿势，按包规矩补齐第一人称并镜像左手 |
| **MoL1nG0721** | 1 | `pifu_m9_bayonet` M9刺刀（刀，566 方块；投稿文件名即写「（作者MoL1nG0721）」，原图 1280×1133 压到 256×227） |
| **微光火** | 4 | 刀 2：`pifu_oni_muramasa` 鬼妖村正（1240 方块；投稿文件名原写「微光-火之歌」，2026-10-04 服主统一为「微光火」）、`pifu_mirror_blade` 镜之刃（61 方块）；枪 2：`pifu_desert_eagle_justice` 沙漠之鹰：正义（64 方块）、`pifu_purple_dragon_eye` 紫龙瞳（59 方块，贴图文件名 `左轮：紫龙瞳`）。后 3 套来自 `微光火.zip` |
| **Ephmerally** | 1 | `pifu_soul_scythe_eph` 灵魂镰刃（球棒，1443 方块；投稿文件名即写「作者Ephmerally」；`pifu_soul_scythe` 这个 id 已被一一的「灵魂镰刀」占用，故用独立 id） |
| **小亮** | 5 | 帽子 4：`book` 书、`cake` 蛋糕、`cake_bite` 蛋糕吃一口、`xiaoyan_witch_hat` 小言魔女帽（本次用优化模型覆盖，id/名字不变）；★ 背饰 1：`pifu_pod42` pod42（躯干锚点，投稿文件名即标注"身体上的锚点"） |
| **一一** | 57 | 帽子 12：`kitten_headphones` 小猫耳机、`huangfu_talisman` 黄符、`pifu_11_totem` 11图腾（★躯干锚点，服主指定挂身上）、`pifu_half_rim_glasses` 半框眼镜、`pifu_chef_hat` 厨师帽、`pifu_lantern` 灯笼、`pifu_ventilator` 复苏呼吸机、`pifu_burger` 汉堡、`pifu_croissant` 牛角包、`pifu_world_proof` 世界的证明、`pifu_external_brain` 外置大脑、`pifu_crown` 王冠；**武器皮肤 45**：`pifu_` 前缀那批（`bat` 18 + `knife` 26 + `revolver` 1，含 `pifu_true_blade` 真刀、`pifu_ag_standard` AG战队标配），署名写在描述里「（作者一一）」/「(by Yiyi)」 |
| **Efikt** | 32 套 | 全部武器皮肤（`assets/pifu/lang/*.json` 的 `desc` 里带「（作者Efikt）」；`efikt_lei` 因素材缺失未注册） |

> **2026-10-04 那批 18 套里有 14 套投稿文件名没写作者**：`pifu_gugugaga` 咕咕嘎嘎、`pifu_taiji` 太极、
> `pifu_apple_cart` 找一车苹果弄你、`pifu_huomao_yizhang` 火冒yi杖、`pifu_fire_charge` 烈焰弹、
> `pifu_edg_standard` EDG标配、`pifu_minimal_pistol` 极简手枪、`pifu_ion_justice` 离子正义、
> `pifu_western_future` 西部未来、`pifu_peashooter` 豌豆射手、`pifu_chomper` 食人花、
> `pifu_tianxuan_blade` 天玄刀、`pifu_yanzang` 炎藏、`pifu_cigarette` 香烟。
> **服主当天指认为小鱼**，这 14 条的描述已统一补上「（作者小鱼）」/「 (by 小鱼)」（只改了
> `assets/pifu/lang/{zh_cn,en_us}.json` 各 14 行 `.desc`，模型/贴图/奖池一字未动）；
> 同一批里原本认为是"一一的路子"的 `pifu_huomao_yizhang`、`pifu_edg_standard` 也按服主指定归到小鱼名下。

★ = **躯干锚点的背部饰品**（模型里 `"hats:anchor": "body"`，见 4.1）。按资源目录实数**共 8 顶**，全部列在下面：

| id | `display.head` | 模型 `credit` |
| --- | --- | --- |
| `backpack` | rotation `[0,180,0]`、translation `[0,-9.75,5]`、scale `1.58` | Model and texture by 长青 |
| `war_god_blade` | rotation `[0,0,-87]`、translation `[6,-8.75,4.5]` | Model and texture by 长青 |
| `staff_of_homa` | rotation `[0,0,-36]`、translation `[-4.75,-24,5.25]`、scale `3` | Model and texture by 小鱼 (Xiaoyu) |
| `crimson_moon_semblance` | rotation `[0,0,-30]`、translation `[-5,-23,6.5]`、scale `3` | Model and texture by 小鱼 |
| `wolf_gravestone` | rotation `[-90,-54,90]`、translation `[0,-14,6]`、scale `[1,1.27,1.2]` | Model by 小鱼 |
| `ring_of_the_end` | translation `[0.5,-6.75,16]`、scale `[4,4,1]`（无 rotation；模型自带 `display.head`，脚本未改） | Model by 小鱼（贴图是他投稿的 30 帧旋转动画条） |
| `pifu_11_totem` | translation `[-2.25,-12.75,7.25]`、scale `[0.4,0.5,1.5]` | 作者一一（见 §2.9 那批） |
| `pifu_pod42` | rotation `[0,90,0]`、translation `[19.5,2.25,-7]` | 作者小亮（投稿文件名即标注"身体上的锚点"） |

> 命名格式目前有两种写法：多数是「（XX**投稿**）」，而 `wolf_gravestone` 是「（小鱼**制作**）」。
> 上表按现状记录，没有擅自统一；要统一只需改两个语言文件里对应的值（各 1 处
> `item.hats.<id>` 与 `screen.sre.skins.hat.<id>.name`）。

---

## 9. 架构收敛（2026-10-07，服主批准并验收）

### 9.1 为什么动

服主原话："代码有点屎山了，因为有两个渲染机制，会莫名出现各种 bug。" 病因是**同一顶帽子被三条线各画一次**：

| # | 渲染线 | 归属 |
| --- | --- | --- |
| 1 | 主 mod 的物品管线（`SkinClient.model` + `IndependentSkinRendererMixin` 换模型） | `habitrain_lottery`（权威，且它自己 takeover 了 SRE 皮肤界面） |
| 2 | 上游帽子层（皮肤包 `HatPlayerLayer` / 原版 `CustomHeadLayer`） | 上游 |
| 3 | **本模组自建的虚拟帽子渲染层**（`HatRenderLayer` + `HatPart` 状态 + 自家网络 + 自家存档 + SRE 桥） | 我们 |

第 3 条当初是为三个主 mod 没覆盖的需求而建（躯干锚点 / 几何逐帧 / 自定义头部姿势），但它与 ①② 天然冲突，
只能靠"谁画谁不画"的判定维持 —— 于是 `BackAccessoryHeadGuard`、4 个去重 mixin、`HatHidingSwitch`、
`SreHatRules` 一层层加，每修一个 bug 就再加一层判定。**2026-10-05 ~ 10-07 反复修不好的背饰问题，根因就在这里。**

### 9.2 主 mod 的真实机制（反编译核对 1.1.48）

- **装备**：`bridge/InventorySkinApplier.applyEquippedToInventory(...)` 把底物物品写进玩家**背包槽位**
  （帽子 = 头盔槽），`bridge/SkinStateCoordinator` 每个服务端 tick 用 `inventoryChanged` +
  `LAST_INVENTORY` 指纹**重新断言**；客户端靠原版装备同步即可看到。
  ⚠️ 因此"清空/隐藏头盔槽"的任何做法都是**对抗主 mod 核心机制**（2026-10-05~07 的修法方向是错的）。
- **世界渲染**：上游那条线画（皮肤包 `HatPlayerLayer` / 原版 `CustomHeadLayer`）；
  主 mod 的 `IndependentSkinRendererMixin` **只替换模型，不额外画一份**。
- **动态皮肤**：官方 API `api/skin/SkinAnimation` + `SkinEffects.registerAnimation(type, id, animation)`，
  参数 `spin(轴, 度/tick ≤180)`、`wobble(度 ≤45, 周期)`、`bob(单位 ≤8, 周期)`、`pulse(幅度 −0.9~4.0, 周期)`，
  槽位 `GUI/HELD/THROWN/FIXED/HEAD`（**没有躯干**）。
- **SRE 兼容**：主 mod 自己 takeover（`SkinScreenTakeoverMixin` / `SrePlayerSkinsMysqlMixin`），我们不需要再兼容。

### 9.3 做了什么（三批，均已真机验收）

1. **停止对抗**：我们的渲染层改为**只画背饰**；删除 `HeadSlotInvisibilityMixin`、tick/登录清槽。
2. **解耦**：渲染层的物品来源改成与上游**同源**（`HostHatClientStack` → 头盔槽 → 主 mod 预览状态），
   不再依赖 `SreHatRules` / `HatManager.getHatForDisplayOwner` / `HatHidingSwitch` / `HatFrames` / `HatScreen`。
3. **删除第二套机制**：共删 **46 个类** + 逐帧模型 + `pifu.sre.mixins.json`，包括
   自家网络（`HatPacketHandler` 等 8 个）、自家渲染状态（`HatPart*`/`HatManager`）、
   自家存档与解锁（`HatDataCapability`/`PlayerHatInventory`/`HatUnlockHandler`…）、
   自建帽子界面（`HatsClient`/`HatScreen`/`HatKeybinds`）、衣柜镜像桥（`HabiEquipBridge`）、
   SRE 桥（`SreHatRules`/`HatHidingSwitch`/4 个 mixin）、逐帧换模型（`HatFrames`）、
   25 个逐实体 helper + `HatRendererHelper`/`HatMarqueeHelper`（`PlayerHatHelper` 数学内联保留）。
4. **动态皮肤改用官方 API**：新增 `PifuAnimations`（`SkinEffects.registerAnimation`），
   已挂试点 `pifu_lengmou_gu`（呼吸 6% + 浮动 0.1，周期 3 秒）；武器动效留空待点名。
5. **审核发现并修复的回归**：`PifuMeshModels`（自建几何）原本挂在已删除的 `HatsClient` 上 ——
   删类后无人注册，黑化EX咖喱棒会退化成 vanilla bake；现由 `ClientSetup` 注册。

### 9.4 现状

- Java **28 个文件 / 2,949 行**；jar 内 `com/pifu` **38 个 class**（收敛前 100+ 文件 / 66 class 起）。
- **本模组只剩三件事**：① 素材注册（`PifuSkinRegistrar` + 奖池 `CratePoolAutoConfig`）；
  ② 动态皮肤声明（`PifuAnimations`）；③ **背饰窄条**（`HatRenderLayer` + `BackAccessoryHeadGuard`
  + 2 个 mixin —— 主 mod 没有躯干锚点；服主已请作者在上游做，做完即可删除这三处）。
- 另有两条"非渲染"保留项：`PifuMeshModels` 自建几何（vanilla bake 表达不了的作者原值元素）、
  `SkinModelDiagnostic` 自检日志。
- **门禁**：`Test-PifuJar 111 / Test-CratePoolWrite 59 / Test-ModResources 9 / Test-PifuQuadMath 10 /
  Test-MixinTargets 15` 全过；旧架构断言已换成**反断言**（退役类必须不在 jar 里）。

### 9.5 Config 瘦身（2026-10-07，服主批准）

`config/pifu.json` 的开关从 **28 个减到 17 个**（`Config.java` 309 → 162 行）。删掉的全是随收敛失效的：

| 删除的开关 | 原来的作用 | 为什么能删 |
| --- | --- | --- |
| `enableHats` / `enableMobHats` / `enablePlayerHats` | 帽子总开关 / 生物 / 玩家 | 自家生成与解锁链路已删 |
| `mobHatSpawnChance`、`hatMode`（+ `HatMode` 枚举） | 生物戴帽概率 / 打猎模式 | `HatSpawnHandler`、`HatUnlockHandler` 已删 |
| `honorSreHatRules` | 是否遵循 SRE 显示规则 | `SreHatRules` 已删（主 mod 自己 takeover SRE） |
| `mirrorHostEquippedHat` | 衣柜 → 头顶镜像 | `HabiEquipBridge` 已删（主 mod 自己装备） |
| `enableHatGui` | 自建帽子界面 | `HatScreen`/`HatKeybinds` 已删 |
| `enableHatFrameAnimation` / `hatFrameTicksPerFrame` / `hatFramePingPong` | 逐帧换模型动画 | `HatFrames` 已删，改由 `PifuAnimations` + 官方 `SkinAnimation` |

**老配置文件不用改**：本类只读认识的键，多余的键被忽略（想清理可手工删掉那几行）。
门禁同步改写：`config exposes every documented switch`（17 项正断言）+
**新增** `config no longer ships the retired switches`（11 项反断言，字节码级校验）。


> **踩过的坑（已进门禁/纪律）**：① `@Mixin` 注入点写到 abstract 方法上 → 启动崩溃
> （`Test-MixinTargets` 现在离线拦它）；② 字节码里 MC 方法名会 remap 成 `method_xxx`，
> 断言必须用类型名（如 `class_1304` = `EquipmentSlot`）；③ **PowerShell 绝不能碰带中文的源文件**
> （`Get-Content/Set-Content` 会加 BOM + 按 ANSI 解码，本次因此损坏过一次 `HatRenderLayer.java`，已重写）。


---

## 授权与素材来源

- 详细条款见 [`LICENSE.md`](LICENSE.md)：
  - **代码**：MIT；
  - **本项目/群友自制的模型与贴图**：保留所有权利（仅允许在整合包中直接使用本模组，转载/二次分发/商用需作者同意）；
  - **第三方素材**（Astryxion's Hats、Efikt 皮肤、CS2/TACZ 皮肤）：版权归原作者，本项目仅获「本项目内使用」授权，再分发请自行取得原作者许可。
- 素材署名见 [`CREDITS.md`](CREDITS.md)。
- `pifu-df-pack` 等私有素材包**不进入本仓库**。

## 开发与同步规则（2026-12-07）

- 本仓库云端权威为 `Appletrain/pifu-mod`（**私有**，素材协议要求，勿公开）。
- 动手前先 `git pull --ff-only`；主 mod 见 `Appletrain/StarRail-Express-Further-modifications`，官方 SRE 见整合包 `mods\star_rail_express-*.jar`，对不上就先升级基线。
- 每次交付：`commit` → 征得小鱼同意 → `push origin main` → `tag` → `push tag`；AI Agent 不得自行 push。
- 规则全文见 `E:\yuanma\AGENTS.md` §10。

### 2026-12-26 木言投稿与皮肤图标

星夜球棒和苦力怕、乐魂、末影龙三款史诗玩偶使用按需模型及独立的 64×64 图标。女仆装沿用 PR #2 的背饰注册与裙摆动画，帽子资源只供兼容；樱花手枪采用花纹更清晰的本地图标。


### 2026-12-26 木言投稿：流萤

刀类皮肤 `knife/pifu_liuying`。33 个方块使用基础模型，106 个方块由自定义几何渲染，以保留投稿的特殊角度。沿用 5 张原始贴图，保留作者第三人称姿势，第一人称按刀类专用校验规则使用标准刀姿，64×64 图标由完整模型渲染。
