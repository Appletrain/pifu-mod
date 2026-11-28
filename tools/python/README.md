# tools\python —— 可复用脚本（2026-11-28 从 `E:\pifu\临时` 迁入）

一次性脚本留在 `临时`，做完当次归档；**这里只放会反复用的**。全部用
`C:\Users\yvjingyuan\.dsh\dsh-runtimes\dsh-primary-runtime\dependencies\python\python.exe` 跑
（Windows 商店的 `python.exe` 是假存根）。

| 脚本 | 作用 |
| --- | --- |
| `_weapon_ingest.py` | 普通武器皮肤入库：主体 + `_in_hand` + 贴图(+mcmeta) + lang，按模型 `textures` 三级匹配贴图 |
| `_weapon_ingest_as3.py` | 同上，作者一次给整批（at 那批用的） |
| `_geometry_split.py` | 把非法元素拆进 `assets/pifu/geometry/<kind>/<id>.json`（值 verbatim） |
| `_frames_to_30.py` | 动画抽帧到 30（旧规则，现役上限是 10，见 `_hat_anim10.py`） |
| `_hat_anim10.py` | 动画统一下降到 10 帧（均匀抽帧 + frametime 等比放大，删 `animation.frames`） |
| `_hat_anim_scan.py` | 扫 `assets/hats/textures/**` 的动画贴图与播放帧数 |
| `_mc_check.py` | 动画贴图自查：只报 `h % w != 0`（帧数非整数会让整张 sprite 加载失败） |
| `_mip_scan.py` | 扫 `textures/item/**` 里 `lowestOneBit < 16` 的图（会让整张 blocks 图集 mip 归零） |
| `_size_audit_named.py` | 体积台账：每件「面数 / 贴图尺寸 / 帧数 / 字节」，输出到 `E:\桌面` |
| `_heavy_models.py` | 找重度模型（基座 + 几何合并面数、json 字节、贴图像素） |
| `_pack_heavy.py` | 把重度模型导出成 Blockbench 可直接打开的完整 json（含贴图） |
| `_placement_heavy.py` | 生成摆放黑名单 `assets/pifu/placement/heavy.json` |
| `_check_red_residue.py` / `_count_reds.py` | 只读核对红皮在奖池里的残留 / 红皮总数 |
| `_preview_java.py` / `_preview_geo.py` | 离线预览：Java 物品模型 / Bedrock 1.12 geo 正交渲染（认图用，朝向不可信） |
| `_vram_audit.py` / `_vram_audit3.py` / `_anchor_tex.py` | 只读显存审计：引用/重复/锚点浪费/缩图收益 |
| `_opt_p0p1.py` / `_opt_p0_redo.py` / `_fix_p1_dup.py` | 2026-11-26 P0+P1：贴图尺寸对齐到 16 的倍数、骨骼贴图迁 `pifu3d`、清旧副本 |
| `_p2_plan.py` | 按"每帧尺寸"算 P2 待改清单 |
| `_p3_inhand.py` / `_p4_icon.py` | P3：`_in_hand` 等价副本转 parent；P4：`_icon` 256²→64² |
| `_fix_amiya.py` | 修 `pifu_amiya_spin` 动画竖条为 48×720（15 帧） |
| `cfr.jar` | 反编译器：`java -jar cfr.jar <jar> --outputdir <dir> --silent true` |

改这些脚本前先看 `docs/优化台账.md` 与 `AGENTS.md` §二 铁律（尤其第 1、4、8 条）。
