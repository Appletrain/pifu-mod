# TaCZ 类皮肤：制作规范与入库流程

> 写于 2026-11-15，给**下一个会话**看的操作手册。
> 适用对象：`knife`（刀）/`bat`（球棒）/`revolver`（枪）这三类**骨骼驱动**皮肤。
> 装饰类（帽子/背饰）不走这条链路，见 [`入库规范.md`](入库规范.md)。

---

## 0. 一句话总览

这些皮肤**不是原版物品模型**，而是"TaCZ rig"数据：几何（bone + cube + 逐面 UV）+ bedrock 1.8 动画
+ display 卡。运行时由 `com.pifu.knife` 这套移植自 TaCZ 1.1.4 的渲染器画（第一人称整只手接管、
第三人称两条链）。改数值不会让它变样，**改坐标系/UV 才会**。

| 环节 | 现役实现 |
| --- | --- |
| 数据加载 | `com/pifu/knife/client/McsKnifeAssets.java`（`ENTRY_PREFIXES` / `MANIFESTS` / `load`） |
| 模型构建 | `com/pifu/knife/client/McsKnifeModel.java`（定位组路径、骨隐藏、三层动画合成） |
| 渲染 | `com/pifu/knife/client/McsKnifeRenderer.java`（第一人称 / LR 链 / 节点链） |
| 第一人称接管 | `com/pifu/mixin/client/McsKnifeInHandMixin.java` |
| 第三人称接管 | `com/pifu/mixin/client/McsKnifeItemRendererMixin.java` |
| 枪皮准星 | `com/pifu/client/tacz/GunReticleHud.java` + `mixin/client/CrosshairMixin.java` |
| 位置微调 | `/pifutweak`（`com/pifu/client/TweakCommand.java`）、`display_offset` |

---

## 1. bbmodel → rig 的官方换算（照 Blockbench 自己的导出器）

来源：`E:\建模\Blockbench\resources\app.asar` 解出来的 `/dist/bundle.js`，
里面的 bedrock 导出函数 `F6`（组）与 `V6`（方块）。**别自己发明**：

```text
组（bone）:   pivot = [-origin.x,  origin.y,  origin.z]
              rotation = [-rx, -ry, rz]                # 只有 x、y 取反，z 不变

方块（cube）: origin = [-(from.x + size.x), from.y, from.z]
              size   = to - from
              有 rotation 时：pivot = [-origin.x, origin.y, origin.z]
                              rotation = [-rx, -ry, rz]

逐面 UV：     uv = [u, v]，uv_size = [w, h]            # 原样搬，uv_size 可以是负数（= 镜像）
              up / down 两面额外做：u += w; v += h; w = -w; h = -h
              texture == null 的面不导出
```

要点：

1. **是 x 镜像，不是 y 镜像**。最早我按"y 上下翻转"试过 `24 - y`，全错（2026-11-14 用 4 个变体
   `A/B/C/D` 实测才定下来，见 §6 坑 1）。
2. **`uv_size` 有符号**。引擎 `BedrockCubePerFace.getTexturedQuad` 里是
   `u2 = u1 + uvSize[0]`、`v2 = v1 + uvSize[1]`，把它 `abs()` 成 min/max 会让整把枪"色块全错"。
3. **`up`/`down` 两面必须翻转 UV**，漏了就是"顶面/底面贴图错位或镜像"。
4. **负尺寸 cube**（`to < from`）先归一成"最小角 + 正尺寸"，再按镜像轴翻对应面的 UV：
   x 负 → `up/down/north/south` 翻 u；y 负 → `north/south/east/west` 翻 v；z 负 → `up/down/east/west` 翻 u。
5. **零厚度 cube（某维 = 0）是 TaCZ 的定位 marker**，渲染出来就是一片浮空白板 → 直接丢弃。
6. **`camera` 骨里的 cube 不导出**：那是作者对准星用的，TaCZ 从不渲染它（见 §5）。
7. 单位：1 单位 = 1/16 格；`texture_width/height` 抄作者的 `texture_size`。
8. **作者如果直接给了 bedrock `geo.json`（`format_version 1.12.0`、`minecraft:geometry` 数组）→ 优先用它**，
   别再自己转。YZM-64 V1.1 就是这么接的，与我转出来的结果逐值一致（唯一差异是 `camera` 骨 pivot 与那个准星方块）。

---

## 2. 文件落位（新皮肤照这个表放）

| 路径 | 说明 |
| --- | --- |
| `assets/pifu/bedrock/geo/<name>.json` | 几何（rig 格式：`bones[]{name,parent,pivot,rotation,cubes[]}`） |
| `assets/pifu/bedrock/anim/<name>.animation.json` | bedrock 1.8 动画（`format_version 1.8.0`） |
| `assets/pifu/bedrock/display/<name>.json` | display 卡（TaCZ 的 `transform.scale`、我们的 `display_offset`） |
| `assets/pifu/bedrock/skins_*.json` | 皮肤清单，**文件名以 `skins` 开头、`.json` 结尾就会被自动发现** |
| `assets/starrailexpress/models/item/skins/<kind>/<id>.json` | 物品模型（图标 + 第三人称兜底 display） |
| `.../models/item/skins/<kind>/<id>_in_hand.json` | 手持模型，通常只有一行 `parent` |
| `.../textures/item/skins/<kind>/<id>.png` | 渲染用贴图（**路径由代码写死**，不能换目录） |
| `.../textures/item/skins/<kind>/<id>_icon.png` | 物品栏图标（离线渲染） |
| `.../textures/gui/reticle_<id>.png` | 枪皮准星（HUD 用，尺寸随意，居中画） |
| `assets/pifu/lang/{zh_cn,en_us}.json` | `screen.sre.skins.<kind>.<id>.name` / `.desc` |

清单 schema（`pifu_yzm64` 的真实内容）：

```json
{
  "skins": [
    {
      "id": "pifu_yzm64",
      "type": "revolver",
      "geo": "pifu_yzm64",
      "anim": "pifu_yzm64",
      "display": "pifu_yzm64",
      "thirdPerson": "node",
      "reticle": "starrailexpress:textures/gui/reticle_yzm64.png",
      "nameZh": "YZM-64（作者 元组）",
      "nameEn": "YZM-64 (by YuanZu)"
    }
  ]
}
```

- `type` 决定贴图目录（`knife` / `bat` / `revolver`），**必须与物品条目类型一致**。
- `thirdPerson": "node"` = 走"节点链"（无 `transforms` 的皮肤必须写）。

物品模型（图标消失的元凶就是漏了 `parent`）：

```json
{
  "parent": "minecraft:item/generated",
  "textures": {
    "layer0": "starrailexpress:item/skins/revolver/pifu_yzm64_icon",
    "particle": "starrailexpress:item/skins/revolver/pifu_yzm64"
  },
  "display": { ... 若作者给了 transforms/display 就照抄，但**不要**给 gui ... }
}
```

`_in_hand.json`：

```json
{ "parent": "starrailexpress:item/skins/revolver/pifu_yzm64" }
```

---

## 3. 动画段位：哪个键播哪一段

| clip 名 | 用途 | 触发时机 |
| --- | --- | --- |
| `static_idle` | **必备**，第一人称握持基底 | 常驻铺底（loop） |
| `idle` / `walk_*` / `run_*` | 移动叠加层 | 移动时叠在基底上 |
| `draw` / `draw_1` / `draw1` | 切刀（写多段就随机） | 换到这把武器时 |
| `inspect` / `inspect_1` | 检视（写多段就随机） | 空闲 10s，或招式结束后 0.5s |
| `melee_1` / `melee_2` | 左键 | 刀：DF 交替、MCS2 随机 |
| `melee_1..melee_8` | 左键 | 球棒（`isBat()`）：依次轮播 |
| `melee_3` | 右键 | 刀：松手播；**枪皮：右键按下立刻播**（`"revolver".equals(type)` 分支） |
| `*_angel` | 双形态 | `clipForm(name, angel)` 拼 `_angel` |

- 球棒类 `clipHeavy()` 直接返回 `null` → 右键不出动作。
- 段名可以自带下划线变体；`clipVariants()` 会收集 `base`、`base_1..3`、`base1..3`。
- **`inspect`/`draw` 的变体是"随机"还是"交替"由代码里的分支决定**，不要指望动画文件本身。

---

## 4. 代码接线清单（新增一个 kind / 前缀时必须全改）

1. `McsKnifeAssets.ENTRY_PREFIXES` —— 现在的值：
   ```java
   List.of("knife/pifu_mcs_", "knife/pifu_df_", "bat/pifu_hs_", "bat/pifu_df_",
           "revolver/pifu_yzm", "revolver/pifu_mcs_");
   ```
   **不加进这里 = `skinIdOf()` 永远返回 null = 皮肤在游戏里完全不生效。**
2. 清单：放 `assets/pifu/bedrock/skins_<x>.json` 即可，`loadManifest()` 用
   `listResources("bedrock", p -> p.startsWith("bedrock/skins") && p.endsWith(".json"))` 自动发现
   （`MANIFESTS` 只是三条固定项，不需要改）。
3. 品质：`com/pifu/compat/PifuSkinRegistrar.java` —— `RED_WEAPON_PREFIXES = List.of(MCS_WEAPON_PREFIX, "pifu_hs_", "pifu_yzm")`。
   想让某批皮肤是红皮，把前缀加进去；否则默认紫。
4. 门禁：`tools/Test-PifuJar.ps1`
   - `$boneDrivenPrefixes = @('pifu_mcs_', 'pifu_df_', 'pifu_yzm')` —— 骨骼驱动皮肤豁免第一人称 pose 规则 / texture-only / 几何检查。
   - `$ownerPosedIds`（约 556 行）—— 作者自己给了两套第一/第三人称位姿、且两者不同的，把 id 加进去，而不是改作者数值。
5. 第三人称走哪条链：
   ```java
   boolean nodePose = entry.thirdPersonNode() || !entry.hasItemTransforms();
   ```
   有 `transforms`（LR 格式）→ LR 链；没有 → 节点链（`thirdperson_hand` + `display_offset`）。
6. 位置微调：`/pifutweak off|add|rot|scale|reset` 改的是本机 `config/pifu.json` 的 `knifeTweak.perSkin.<id>`；
   调好后**写进 `display/<name>.json` 的 `display_offset`**，再把 config 里那条清掉（否则叠加两倍）。

---

## 5. 枪皮专属：准星

- TaCZ 的 `camera` 骨**只用来驱镜头**（`BedrockAnimatedModel.CAMERA_NODE_NAME` +
  `CameraAnimationObject.rotationQuaternion`），模型里 `camera` 下的 cube **不参与渲染**，
  准星在官方是 GUI 层 2D 贴图。所以：
  - 作者模型里 `camera` 下那块薄片 = **对位参考，不要导出**；
  - 真准星做成 `textures/gui/reticle_<id>.png` + 清单里的 `reticle` 字段；
  - `GunReticleHud` 每帧读主/副手皮肤的 `reticle()` 居中画，`CrosshairMixin` 取消原版准星；
  - **只在第一人称画**（`options.getCameraType().isFirstPerson()`），F5 下不画。
- 裁剪准星时要**以十字中心为准**做画布中心（YZM-64 的十字在贴图 (88,10)，画布取 80×40 让它在 (40,20)）。

---

## 6. 坑表（按踩坑顺序，都是真踩过的）

1. **bbmodel→bedrock 是 x 镜像**，不是 y。错用 y 镜像的症状：整把枪"歪着的一堆板块"。
2. **`uv_size` 有符号**，归一化/abs 会让"色块全错"（服主原话："这样改枪的色块都错了"）。
3. **`up`/`down` 面要翻 UV**，否则顶/底面镜像。
4. **零厚度 marker 会变成浮空白板**（开火时"两片青色薄板飘在空中"）。
5. **负尺寸 cube** 不归一 → 面朝向反、UV 反。
6. **geo 里必须保留定位组骨**（`thirdperson_hand` / `fixed` / `ground` / `idle_view` /
   `righthand_pos` / `lefthand_pos`）：`BedrockModel.getPath()` 找不到就返回 `null`，
   第一/第三人称位置就错。LOD 之类的改造**只能清 cubes，不能删骨**。
7. **物品模型必须 `"parent": "minecraft:item/generated"`**，否则 GUI 只剩隐形锚点 → "物品栏图标消失"。
   另外**不要**把作者的 `transforms.gui`（例如 `rotation [90,0,0]`）留在平面图标上，会让图标立起来。
8. **`sounds.json` 里的 `name` 必须带命名空间**（`katana:melee/...`），否则
   `Unable to play empty soundEvent`；包里根本没有 `sounds.json` 则是 `unknown soundEvent`。
9. **离线渲染器与游戏 y 方向相反**：出图标时屏幕 y 要用 `size/2 + (py - cy) * scale`，不是减。
   另外离线渲染**不能**用来判断"游戏里方向对不对"（2026-11-14 被它误导过一次）。
10. **`Split-ModelGeometry.ps1` 只认数组式 rotation**：Blockbench 导出的是
    `{"rotation": {"x":10,"y":0,"z":-15,"origin":[...]}}`，旧脚本会把它判成"合法"留在 base →
    原版整模拒载（帽子完全不显示）。已在 2026-11-14 修（`$objectRotation` 正则先判一次）。
11. **`add-skin.ps1` 的 `particle` 注入用旧文本下标**：当它同时删掉 element 时会写出
    `"textures": "particle": "..."` 这种坏 JSON；而且它对"对象式旋转"判断为合法，会把该拆的几何删掉
    （`pifu_crystal_dagger` 就中过）。**批量入库时优先用 Python 自己重写 base/geo**。
12. **第三人称 node 链的 offset 是逐皮肤的**：TaCZ 原版只做
    `applyPositioningNodeTransform(thirdperson_hand)`，我们另包了 `T(0.5,1.5,0.5)` + `scale(-1,-1,1)`，
    所以每把皮都要补 `display_offset`（YZM-64 定稿 `[0.8,-0.1,-0.8]`）。
13. **枪开火是右键**：`melee_3` 通过 `pickMainClip` 里的 `"revolver".equals(entry.type())` 分支
    跟"右键按下沿"立刻播，不走刀的"按住蓄力/松手"逻辑。

---

## 7. 入库标准流程（照着做）

```powershell
# 0) 解包到 ASCII 目录（zip 里常有中文名，Python 读出来会乱码，按 basename 平铺）
# 1) bbmodel -> rig（用本文件 §1 的规则；有作者 geo 就直接用）
python E:\pifu\_yzm_convert.py          # 范式参考（YZM-64 用的那个）
# 2) 放文件：geo / anim / display / skins_xxx.json / 物品模型 / 贴图 / 图标 / 准星 / lang
# 3) 接线：ENTRY_PREFIXES（新前缀）+ 品质前缀 + 门禁豁免
# 4) 构建 + 门禁
$env:JAVA_HOME='E:\桌面\整合包\java21'; $env:PATH="$env:JAVA_HOME\bin;$env:PATH"
cd E:\pifu\pifu-mod; .\gradlew.bat --offline --no-daemon build
# 期望：62 / 10 / 36 / 9、121 passed, 0 failed、626 registrable skin(s) audited
# 5) 装机（覆盖前必须确认没有 java 进程！）
```

装机路径（AutoModpack 真正在用的那个）：

```text
E:\.minecraft\versions\列车自动更新\automodpack\modpacks\play.simpfun.cn-20674\mods\pifu-1.21.1-1.0.0.jar
```

同时复制到 `E:\桌面\pifu-1.21.1-1.0.0.jar` 与 `E:\pifu\临时\`，报大小 + sha256。

---

## 8. 现在的库存（2026-11-15）

| 来源 | 数量 | id 前缀 | 类型 | 授权 |
| --- | --- | --- | --- | --- |
| MCS2 刀包（作者 放弃思考の乔孙 / Tmhgutsun） | 14 | `pifu_mcs_*` | knife（红皮） | 只能私用 |
| DeltaForce Melee Pack（LesRaisins Studio） | 11 | `pifu_df_*` | knife | All Rights Reserved |
| BladeOfShadow（作者 ㅣ影ㅣ） | 6 | `pifu_df_bos_*` | bat | All Rights Reserved |
| FMIC 枪包 | 2 | `pifu_hs_bat` / `pifu_hs_sabre` | bat | 无 license 字段 |
| YZM-64（作者 元组） | 1 | `pifu_yzm64` | revolver（红皮） | 无 license → 私用 |
| 马林杠杆步枪（作者 MoAEv） | 1 | `pifu_marlin_rifle` | revolver（原版模型 + 几何） | 无 license → 私用 |
| 犀牛手枪（投稿 安妍） | 1 | `pifu_rhino_pistol` | revolver（原版模型 + 几何） | 投稿，授权待补 |
| 杰西卡沙鹰（投稿 安妍） | 1 | `pifu_jessica_deagle` | revolver（原版模型 + 几何） | 投稿，授权待补 |

**未入库、待服主决定**：

- `wemql_knife.zip` 四把（`chi_xiao`/`ling_min`/`polaris`/`ying_feng`）：无 license，只能私用；与 DF 四把同名。
- 三角洲黑伤（Forge 1.20.1）：许可**明文禁止**提取模型/贴图/动画/音效；且是 mesh + 二进制动画，管线不兼容。

---

## 9. 相关文档

- [`入库规范.md`](入库规范.md) —— 帽子 / 背饰 / 原版模型武器的完整规范与门禁。
- [`快速上手.md`](快速上手.md) —— 上手操作手册（构建、三类资产流程）。
- [`tacz_wiki_摘要.md`](tacz_wiki_摘要.md) —— TaCZ 官方 wiki 的组名/定位组/动画规范摘要。
- `E:\桌面\MCS刀_接手清单.md` —— 最早期 MCS2 刀皮的交接记录（历史，部分已被本文件取代）。
