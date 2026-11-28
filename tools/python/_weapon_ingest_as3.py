# -*- coding: utf-8 -*-
"""2026-11-22 入库三件武器皮肤（作者 at）：脉冲棍(球棒) / Stupid Gun(手枪) / 冰冰冰(手雷)。

规则（见 AGENTS.md §五「刀 display 的取值规则」与批量入库固定做法）：
  - 作者给的 thirdperson_righthand 原样照抄（rotation/translation/scale 一个数都不改）；
  - thirdperson_lefthand = 右手 rotation 的 y、z 取反，translation/scale 不变；
  - 非刀类武器：firstperson_* 必须等于 thirdperson_*（门禁 pose rule 会查）；
  - _in_hand = {"parent": "starrailexpress:item/skins/<kind>/<id>"}（与主体同 display，继承即可）；
  - 贴图按作者给的引用名显式指定（revolver 的模型引用 Sprite-0011，实际文件叫 Stupid Gun·.png）；
  - 元素值与 UV 一律 verbatim。
"""
import json
import os
import shutil
import sys

sys.stdout.reconfigure(encoding='utf-8', errors='replace')

SRC = r'E:\桌面\as\as'
MOD = r'E:\pifu\pifu-mod\src\main\resources'
MODELS = os.path.join(MOD, 'assets', 'starrailexpress', 'models', 'item', 'skins')
TEX = os.path.join(MOD, 'assets', 'starrailexpress', 'textures', 'item', 'skins')
LANG = os.path.join(MOD, 'assets', 'pifu', 'lang')
NS = 'starrailexpress'

# (kind, folder, model file, png file, id, zh, zh desc, en, en desc)
JOBS = [
    ('bat', 'Sprit脉冲棍 球棒 at制作 at投稿', 'Sprit脉冲棍 球棒 at制作 at投稿.json',
     'Sprit.png', 'pifu_sprit_bat', '脉冲棍', '（作者 at，动态贴图）',
     'Sprit Pulse Bat', '(by at, animated)'),
    ('revolver', 'Stupid Gun 手枪 at制作 at投稿', 'Stupid Gun 手枪 at制作 at投稿.json',
     'Stupid Gun·.png', 'pifu_stupid_gun', '蠢枪', '（作者 at，动态贴图）',
     'Stupid Gun', '(by at, animated)'),
    ('grenade', '冰冰冰 手雷 at制作 遥投稿', '冰冰冰 手雷 at制作 遥投稿.json',
     'bingbingbing.png', 'pifu_bing_bing_bing', '冰冰冰', '（作者 at，遥投稿）',
     'Bing Bing Bing', '(by at, submitted by Yao)'),
]

ALLOWED = {-45.0, -22.5, 0.0, 22.5, 45.0}


def check_legal(doc, skin_id):
    bad = []
    for i, el in enumerate(doc.get('elements') or []):
        rot = el.get('rotation')
        if isinstance(rot, dict):
            if set(rot.keys()) - {'angle', 'axis', 'origin'}:
                bad.append('element#%d 三轴旋转 %s' % (i, rot))
            elif float(rot.get('angle')) not in ALLOWED:
                bad.append('element#%d 角度 %s' % (i, rot.get('angle')))
        for v in list(el.get('from') or []) + list(el.get('to') or []):
            if v < -16 or v > 32:
                bad.append('element#%d 越界 %s' % (i, v))
    return bad


def mirror(slot):
    out = json.loads(json.dumps(slot))
    rot = out.get('rotation')
    if isinstance(rot, list) and len(rot) == 3:
        out['rotation'] = [rot[0], -rot[1], -rot[2]]
    return out


zh = json.load(open(os.path.join(LANG, 'zh_cn.json'), encoding='utf-8'))
en = json.load(open(os.path.join(LANG, 'en_us.json'), encoding='utf-8'))

done = []
for kind, folder, model_file, png_file, skin_id, zh_name, zh_desc, en_name, en_desc in JOBS:
    src_dir = os.path.join(SRC, folder)
    doc = json.load(open(os.path.join(src_dir, model_file), encoding='utf-8'))

    bad = check_legal(doc, skin_id)
    if bad:
        print('!! %s 有非法元素，需要走自建几何：%s' % (skin_id, bad[:5]))
        raise SystemExit(1)

    # 1) textures -> 包里命名空间
    ref = '%s:item/skins/%s/%s' % (NS, kind, skin_id)
    for key in list(doc.get('textures') or {}):
        doc['textures'][key] = ref
    doc.setdefault('textures', {})['particle'] = ref

    # 2) display：作者只手给了第三人称右手
    tpr = (doc.get('display') or {}).get('thirdperson_righthand')
    if not tpr:
        print('!! %s 没有 thirdperson_righthand，停手等服主' % skin_id)
        raise SystemExit(1)
    tpl = mirror(tpr)
    doc['display'] = {
        'thirdperson_righthand': tpr,
        'thirdperson_lefthand': tpl,
        'firstperson_righthand': json.loads(json.dumps(tpr)),
        'firstperson_lefthand': json.loads(json.dumps(tpl)),
    }

    # 3) 写模型 + 手持副本（display 相同 -> 直接继承）
    os.makedirs(os.path.join(MODELS, kind), exist_ok=True)
    os.makedirs(os.path.join(TEX, kind), exist_ok=True)
    out = os.path.join(MODELS, kind, skin_id + '.json')
    with open(out, 'w', encoding='utf-8', newline='\n') as fh:
        json.dump(doc, fh, ensure_ascii=False, indent=2)
        fh.write('\n')
    in_hand = os.path.join(MODELS, kind, skin_id + '_in_hand.json')
    with open(in_hand, 'w', encoding='utf-8', newline='\n') as fh:
        json.dump({'parent': '%s:item/skins/%s/%s' % (NS, kind, skin_id)}, fh,
                  ensure_ascii=False, indent=2)
        fh.write('\n')

    # 4) 贴图（+ 动画 mcmeta）
    src_png = os.path.join(src_dir, png_file)
    out_png = os.path.join(TEX, kind, skin_id + '.png')
    shutil.copyfile(src_png, out_png)
    mc = src_png + '.mcmeta'
    if os.path.exists(mc):
        shutil.copyfile(mc, out_png + '.mcmeta')

    # 5) 语言
    zh['screen.sre.skins.%s.%s.name' % (kind, skin_id)] = zh_name
    en['screen.sre.skins.%s.%s.name' % (kind, skin_id)] = en_name
    if zh_desc:
        zh['screen.sre.skins.%s.%s.desc' % (kind, skin_id)] = zh_desc
    if en_desc:
        en['screen.sre.skins.%s.%s.desc' % (kind, skin_id)] = en_desc

    from PIL import Image
    im = Image.open(out_png)
    done.append((skin_id, kind, len(doc.get('elements') or []), im.size,
                 os.path.exists(out_png + '.mcmeta'), json.dumps(doc['display'], ensure_ascii=True)))

for f, d in (('zh_cn.json', zh), ('en_us.json', en)):
    with open(os.path.join(LANG, f), 'w', encoding='utf-8', newline='\n') as fh:
        json.dump(d, fh, ensure_ascii=False, indent=2)
        fh.write('\n')

print('入库 %d 件：' % len(done))
for skin_id, kind, els, size, anim, disp in done:
    print('  %-20s %-9s 元素=%-3d 贴图=%s 动画=%s' % (skin_id, kind, els, size, anim))
