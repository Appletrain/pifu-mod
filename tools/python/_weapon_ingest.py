"""武器皮肤批量入库（枪/刀/球棒/手雷），以及两顶帽子的非法旋转角吸附。

规则（照现有皮肤约定，见 efikt_banana / pifu_crescent_cat）：
  models/item/skins/<type>/<id>.json            主体模型（textures 指向 starrailexpress:item/skins/<type>/<id>）
  models/item/skins/<type>/<id>_in_hand.json    手持模型（内容 = 主体副本）
  textures/item/skins/<type>/<id>.png           贴图（+ 多个贴图时 _2/_3…；动画则带 .png.mcmeta）
  assets/pifu/lang/{zh_cn,en_us}.json           screen.sre.skins.<type>.<id>.name / .desc

贴图配对：不靠文件名，按模型 textures 段里的引用名去整棵 入库 树里找同名 png（作者常把模型和贴图分开给）。
非法旋转角：MC 只接受 22.5 的倍数，就近吸附并报告（否则模型根本加载不了）。
"""
import json
import os
import shutil
import sys

sys.stdout.reconfigure(encoding='utf-8', errors='replace')

INBOX = r'E:\pifu\临时\_inbox7'
MOD = r'E:\pifu\pifu-mod\src\main\resources'
MODELS = os.path.join(MOD, 'assets', 'starrailexpress', 'models', 'item', 'skins')
TEX = os.path.join(MOD, 'assets', 'starrailexpress', 'textures', 'item', 'skins')
LANG = os.path.join(MOD, 'assets', 'pifu', 'lang')
NS = 'starrailexpress'

# (类型, 入库目录名, 模型文件名, id, 中文名, 中文描述, 英文名, 英文描述)
JOBS = [
    ('revolver', '哈基1（作者一一月饼）', '哈基1.json', 'pifu_haji_one', '哈基1', '（作者一一月饼）', 'Haji 1', '(by yiyi & mooncake)'),
    ('revolver', '哈气at（作者月饼一一）', '哈气at.json', 'pifu_haqi_at', '哈气at', '（作者月饼一一）', 'Haqi AT', '(by mooncake & yiyi)'),
    ('revolver', '哈气咪（作者月饼一一）', '哈气咪.json', 'pifu_haqi_mi', '哈气咪', '（作者月饼一一，动态贴图）', 'Haqi Mi', '(by mooncake & yiyi, animated)'),

    ('knife', '以太砍刀（作者浩辰）', '以太砍刀（作者浩辰）.json', 'pifu_ether_machete', '以太砍刀', '（作者浩辰，动态贴图）', 'Ether Machete', '(by Haochen, animated)'),
    ('knife', '咕咕嘎嘎 彼方 刀皮', 'model.json', 'pifu_gugugaga', '咕咕嘎嘎·彼方', '（作者彼方）', 'Gugugaga Kanata', '(by Kanata)'),
    ('knife', '喵喵剑（作者月饼一一）', '喵喵剑.json', 'pifu_meowmere', '喵喵剑', '（作者月饼一一）', 'Meowmere', '(by mooncake & yiyi)'),
    ('knife', '影刃', '影刃.json', 'pifu_shadow_blade', '影刃', '', 'Shadow Blade', ''),
    ('knife', '蔑完意剑（作者长青）', '蔑俩完已剑.json', 'pifu_miewan_yijian', '蔑完意剑', '（作者长青）', 'Miewan Yijian', '(by Changqing)'),
    ('knife', '道青扇（作者长青）', 'unknown.geo - Converted.json', 'pifu_daoqing_fan', '道青扇', '（作者长青）', 'Daoqing Fan', '(by Changqing)'),

    ('bat', '寰宇支配之剑,作者 皓尘', '寰宇支配之剑,作者 皓尘.json', 'pifu_huanyu_sword', '寰宇支配之剑', '（作者皓尘，动态贴图）', 'Sword of the Universe', '(by Haochen, animated)'),
    ('bat', '幻锋（作者冷眸）', '幻锋（作者冷眸）.json', 'pifu_huanfeng', '幻锋', '（作者冷眸，动态贴图）', 'Phantom Edge', '(by Lengmou, animated)'),
    ('bat', '幻影紫刃', '幻影紫刃.json', 'pifu_phantom_purple', '幻影紫刃', '（作者冷眸）', 'Phantom Purple Blade', '(by Lengmou)'),
    ('bat', '灵魂巨剑（作者浩辰）', '灵魂巨剑（作者浩辰）.json', 'pifu_soul_greatsword', '灵魂巨剑', '（作者浩辰，动态贴图）', 'Soul Greatsword', '(by Haochen, animated)'),
    ('bat', '暗眸剑', '暗眸剑.json', 'pifu_dark_eye_sword', '暗眸剑', '', 'Dark Eye Sword', ''),
    ('bat', '清灵吉他（作者长青）', 'model - Converted.geo - Converted.json', 'pifu_qingling_guitar', '清灵吉他', '（作者长青）', 'Qingling Guitar', '(by Changqing)'),
    ('bat', '碎影锤（作者长青）', '锤子 - Converted.geo - Converted.json', 'pifu_shatter_hammer', '碎影锤', '（作者长青）', 'Shatter Hammer', '(by Changqing)'),
    ('bat', '陨石光剑（作者一一）', '陨石光剑.json', 'pifu_meteor_saber', '陨石光剑', '（作者一一）', 'Meteor Saber', '(by yiyi)'),
    ('bat', '青羽球拍(作者长青)', 'model - Converted.geo - Converted.json', 'pifu_green_feather_racket', '青羽球拍', '（作者长青）', 'Green Feather Racket', '(by Changqing)'),

    ('grenade', '冰红茶', '冰红茶.json', 'pifu_ice_tea', '冰红茶', '', 'Ice Tea', ''),
    ('grenade', '热带冰红茶', '热带冰红茶.json', 'pifu_tropical_ice_tea', '热带冰红茶', '', 'Tropical Ice Tea', ''),
    ('grenade', '樱桃炸弹', '樱桃炸弹.json', 'pifu_cherry_bomb', '樱桃炸弹', '（植物大战僵尸）', 'Cherry Bomb', '(Plants vs. Zombies)'),
    ('grenade', '火爆辣椒', '火爆辣椒.json', 'pifu_jalapeno', '火爆辣椒', '（植物大战僵尸）', 'Jalapeno', '(Plants vs. Zombies)'),
    ('grenade', '蹦蹦炸弹', '蹦蹦炸弹.json', 'pifu_bouncing_bomb', '蹦蹦炸弹', '', 'Bouncing Bomb', ''),
    ('grenade', '化学手雷', 'model - Converted.geo - Converted.json', 'pifu_chemical_grenade', '化学手雷', '', 'Chemical Grenade', ''),
    ('grenade', '魔爪', '魔爪.json', 'pifu_monster_claw', '魔爪', '', 'Monster Claw', ''),

    # --- 2026-10-09 第二批 ---
    ('revolver', 'blg战队标配', 'blg战队标配.json', 'pifu_blg_standard', 'BLG战队标配', '（战队配色）', 'BLG Standard', '(team colors)'),
    ('revolver', '三叶草', '三叶草.json', 'pifu_clover', '三叶草', '', 'Clover', ''),
    ('revolver', 'p喵', 'model.json', 'pifu_p_miao', 'p喵', '', 'P-Miao', ''),
    ('knife', '冥蛇', '冥蛇（作者冷眸）.json', 'pifu_nether_snake', '冥蛇', '（作者冷眸）', 'Nether Snake', '(by Lengmou)'),
    ('knife', '戏法', '戏法（作者冷眸）.json', 'pifu_trick', '戏法', '（作者冷眸）', 'Trick', '(by Lengmou)'),
    ('bat', '奶龙', '奶龙.json', 'pifu_milk_dragon', '奶龙', '', 'Milk Dragon', ''),
    ('bat', '进化者依赖', '进化者依赖（作者浩辰）.json', 'pifu_evolver_relic', '进化者依赖', '（作者浩辰，动态贴图）', 'Evolver Relic', '(by Haochen, animated)'),
    ('grenade', '呆猫手雷', '呆猫手雷.json', 'pifu_daimao_grenade', '呆猫手雷', '', 'Daimao Grenade', ''),
    ('grenade', '历石', 'model.json', 'pifu_lishi', '历石', '', 'Lishi', ''),
    ('grenade', '魔力炸弹', 'model.json', 'pifu_magic_bomb', '魔力炸弹', '', 'Magic Bomb', ''),

    # --- 2026-10-09 第三批（含 zip 投稿）---
    ('revolver', '灵狩', '灵狩（作者冷眸）.json', 'pifu_lingshou', '灵狩', '（作者冷眸）', 'Lingshou', '(by Lengmou)'),
    ('revolver', '符箓', '符箓.json', 'pifu_talisman', '符箓', '', 'Talisman', ''),
    ('revolver', '赤电', '赤电（作者冷眸）.json', 'pifu_red_lightning', '赤电', '（作者冷眸）', 'Red Lightning', '(by Lengmou)'),
    ('revolver', 'SHPC', 'model.json', 'pifu_shpc', 'SHPC', '（夜之主）', 'SHPC', '(by Lord of Night)'),
    ('revolver', '大比目鱼', 'model.json', 'pifu_halibut', '大比目鱼', '（夜之主）', 'Halibut', '(by Lord of Night)'),
    ('knife', '胜利火花棱镜', '胜利火花棱镜（作者浩辰）.json', 'pifu_victory_prism', '胜利火花棱镜', '（作者浩辰，动态贴图）', 'Victory Spark Prism', '(by Haochen, animated)'),
    ('knife', '干将', '干将.json', 'pifu_ganjiang', '干将', '（作者浩辰）', 'Ganjiang', '(by Haochen)'),
    ('knife', '莫邪', '莫邪.json', 'pifu_moye', '莫邪', '（作者浩辰）', 'Moye', '(by Haochen)'),
    ('knife', '圆环之臂', '圆环之臂.json', 'pifu_ring_arm', '圆环之臂', '（作者浩辰）', 'Ring Arm', '(by Haochen)'),
    ('knife', '猫爪', '猫爪.json', 'pifu_cat_claw', '猫爪', '（作者浩辰）', 'Cat Claw', '(by Haochen)'),
    ('knife', '神龙剑', '神龙剑.json', 'pifu_dragon_sword', '神龙剑', '（作者浩辰）', 'Dragon Sword', '(by Haochen)'),
    ('knife', '绯想之剑', '绯想之剑.json', 'pifu_scarlet_sword', '绯想之剑', '（作者浩辰）', 'Scarlet Sword', '(by Haochen)'),
    ('knife', '莱瓦汀', '莱瓦汀.json', 'pifu_laevatain', '莱瓦汀', '（作者浩辰）', 'Laevatain', '(by Haochen)'),
    ('bat', '原始大棒', '原始大棒.json', 'pifu_primal_club', '原始大棒', '（作者一一）', 'Primal Club', '(by yiyi)'),
    ('bat', '悔悟之棒', '悔悟之棒.json', 'pifu_repent_rod', '悔悟之棒', '（作者浩辰）', 'Rod of Repentance', '(by Haochen)'),
    ('bat', '红宝石', '红宝石.json', 'pifu_ruby', '红宝石', '（作者浩辰）', 'Ruby', '(by Haochen)'),
    ('bat', '衔珠海皇', '衔珠海皇.json', 'pifu_pearl_emperor', '衔珠海皇', '（作者浩辰）', 'Pearl Emperor', '(by Haochen)'),
    ('bat', '破灭魔王剑', 'model.json', 'pifu_destroyer_sword', '破灭魔王剑', '（夜之主）', 'Demon Destroyer', '(by Lord of Night)'),
    ('bat', '糖果法杖', '糖果法杖.json', 'pifu_candy_staff', '糖果法杖', '（作者一一）', 'Candy Staff', '(by yiyi)'),
    ('grenade', '奶雷', '奶雷.json', 'pifu_milk_bomb', '奶雷', '', 'Milk Bomb', ''),
    ('grenade', '大师球', '大师球.json', 'pifu_master_ball', '大师球', '（精灵球）', 'Master Ball', '(Pokeball)'),
    ('grenade', '究极异兽球', '究极异兽球.json', 'pifu_ultra_beast_ball', '究极异兽球', '（精灵球）', 'Ultra Beast Ball', '(Pokeball)'),
]

# ---- 全局贴图索引（按基名），供"模型与贴图分开放"的情况使用 ----
png_index = {}
for dirpath, _, files in os.walk(INBOX):
    for f in files:
        if f.lower().endswith('.png'):
            png_index.setdefault(os.path.splitext(f)[0], os.path.join(dirpath, f))
print('贴图索引：%d 个 png' % len(png_index))

ALLOWED = [-45.0, -22.5, 0.0, 22.5, 45.0]


def snap(angle):
    best = min(ALLOWED, key=lambda a: abs(a - angle))
    return best


def snap_rotations(doc, log):
    """把元素旋转角吸附到 MC 允许的 22.5 倍数（否则模型加载失败）。"""
    for i, el in enumerate(doc.get('elements') or []):
        rot = el.get('rotation')
        if not rot:
            continue
        angle = rot.get('angle')
        if angle is None:
            continue
        if round(angle, 4) not in ALLOWED:
            rot['angle'] = snap(angle)
            log.append('element#%d %s -> %s' % (i, angle, rot['angle']))


zh = json.load(open(os.path.join(LANG, 'zh_cn.json'), encoding='utf-8'))
en = json.load(open(os.path.join(LANG, 'en_us.json'), encoding='utf-8'))

done, skipped, skipped_mcmeta = [], [], []
for kind, folder, model_name, skin_id, zh_name, zh_desc, en_name, en_desc in JOBS:
    src_dir = os.path.join(INBOX, kind, folder)
    model_path = os.path.join(src_dir, model_name)
    if not os.path.exists(model_path):
        skipped.append((skin_id, '缺模型 ' + model_name))
        continue
    doc = json.load(open(model_path, encoding='utf-8'))
    elements = doc.get('elements') or []
    if not elements:
        skipped.append((skin_id, 'elements 为空（mesh 模型？）'))
        continue

    # 贴图：作者常把贴图命名成哈希串、中文名，或放在另一个目录 —— 三级匹配：
    #   ① 全局同名  ② 模型自己目录里唯一的 png  ③ 全局前缀匹配（幻影紫刃 ↔ 幻影紫刃（作者冷眸））
    tex_refs = []
    for key, ref in (doc.get('textures') or {}).items():
        if key == 'particle' or not isinstance(ref, str) or ref.startswith('#'):
            continue
        base = ref.split(':')[-1].split('/')[-1]
        if base not in tex_refs:
            tex_refs.append(base)
    local_pngs = [f for f in sorted(os.listdir(src_dir)) if f.lower().endswith('.png')]

    def locate(base):
        if base in png_index:
            return png_index[base]
        if len(local_pngs) == 1:
            return os.path.join(src_dir, local_pngs[0])
        for name, path in png_index.items():
            if name.startswith(base) or base.startswith(name):
                return path
        return None

    found = []
    for base in tex_refs:
        p = locate(base)
        if p and p not in [x[1] for x in found]:
            found.append((base, p))
    if not found and local_pngs:
        found.append((os.path.splitext(local_pngs[0])[0], os.path.join(src_dir, local_pngs[0])))
    if not found:
        skipped.append((skin_id, '找不到贴图 ' + str(tex_refs)))
        continue

    os.makedirs(os.path.join(MODELS, kind), exist_ok=True)
    os.makedirs(os.path.join(TEX, kind), exist_ok=True)

    # 1) textures 段：按顺序改成 <type>/<id>、<type>/<id>_2 …
    #    贴图张数少于引用个数时，剩下的引用统一指向第一张（否则指向不存在的路径 = 紫黑马赛克）。
    new_refs = {}
    for i in range(len(found)):
        new_refs[i] = '%s:item/skins/%s/%s%s' % (NS, kind, skin_id, '' if i == 0 else '_%d' % (i + 1))
    ordered_keys = [k for k, v in (doc.get('textures') or {}).items()
                    if k != 'particle' and isinstance(v, str) and not v.startswith('#')]
    for i, key in enumerate(ordered_keys):
        doc['textures'][key] = new_refs[i] if i in new_refs else new_refs[0]
    doc['textures']['particle'] = new_refs[0]      # 缺 particle 时补上（MC 会警告）

    # 2) 旋转角：不在这里吸附 —— MC 解析不了的模型走"自建几何"管线
    #    （assets/pifu/geometry/<type>/<id>.json，由 PifuMeshModel 自己拼四边形，允许任意角度），
    #    作者原值必须原封不动。第一步先按原样写出，随后由 Split-ModelGeometry.ps1 拆分。
    log = []

    # 3) 写模型（主体 + 手持副本）
    base_out = os.path.join(MODELS, kind, skin_id + '.json')
    with open(base_out, 'w', encoding='utf-8', newline='\n') as fh:
        json.dump(doc, fh, ensure_ascii=False, indent=2)
        fh.write('\n')
    shutil.copyfile(base_out, os.path.join(MODELS, kind, skin_id + '_in_hand.json'))

    # 4) 贴图（+ 动画 mcmeta）
    #    mcmeta 必须配对：作者常给哈希名，或者只给帧条不给 mcmeta —— 按"目录里任意 <名字>.png.mcmeta"
    #    兜底，并对多帧帧条（高 > 宽）强制要求有 mcmeta，否则 MC 会把整条当静态图 → 花屏。
    from PIL import Image as _Image
    for i, (base, p) in enumerate(found):
        out_png = os.path.join(TEX, kind, skin_id + ('' if i == 0 else '_%d' % (i + 1)) + '.png')
        shutil.copyfile(p, out_png)
        mc = os.path.join(os.path.dirname(p), base + '.png.mcmeta')
        if not os.path.exists(mc):
            candidates = [f for f in os.listdir(os.path.dirname(p)) if f.endswith('.png.mcmeta')]
            if len(candidates) == 1:
                mc = os.path.join(os.path.dirname(p), candidates[0])
        if os.path.exists(mc):
            shutil.copyfile(mc, out_png + '.mcmeta')
        else:
            w, h = _Image.open(out_png).size
            if h > w:
                skipped_mcmeta.append('%s %dx%d（%d 帧）' % (skin_id, w, h, h // w))

    # 5) 语言
    zh['screen.sre.skins.%s.%s.name' % (kind, skin_id)] = zh_name
    en['screen.sre.skins.%s.%s.name' % (kind, skin_id)] = en_name
    if zh_desc:
        zh['screen.sre.skins.%s.%s.desc' % (kind, skin_id)] = zh_desc
    if en_desc:
        en['screen.sre.skins.%s.%s.desc' % (kind, skin_id)] = en_desc

    done.append((skin_id, kind, len(elements), len(found), log))

for f, d in (('zh_cn.json', zh), ('en_us.json', en)):
    with open(os.path.join(LANG, f), 'w', encoding='utf-8', newline='\n') as fh:
        json.dump(d, fh, ensure_ascii=False, indent=2)
        fh.write('\n')

print()
print('入库 %d 个武器皮肤：' % len(done))
for skin_id, kind, els, tex, log in done:
    print('  %-26s %-9s 面=%-5d 贴图=%d %s' % (skin_id, kind, els, tex, ('角吸附: ' + '; '.join(log)) if log else ''))
if skipped:
    print()
    print('跳过 %d 个：' % len(skipped))
    for skin_id, why in skipped:
        print('  %-26s %s' % (skin_id, why))
if skipped_mcmeta:
    print()
    print('⚠ 多帧帧条但没有 mcmeta（会被当静态图 → 花屏，必须补 .png.mcmeta）：')
    for line in skipped_mcmeta:
        print('  ' + line)
