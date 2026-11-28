"""把 MC 解析不了的元素整段搬进自建几何文件（值 verbatim），主体模型只留能解析的元素。

判定（与门禁一致）：
  · rotation 用 1.21.4 多轴形式（含 x/y/z 键）      -> 几何
  · rotation.angle 不在 -45/-22.5/0/22.5/45 之内    -> 几何
  · from/to 任一坐标超出 -16..32                    -> 几何
其余元素留在主体模型里。主体模型没有合法元素时，连 elements 键一起去掉（几何加载器接管）。

几何文件格式（照 现役 assets/pifu/geometry/bat/pifu_excalibur_morgan.json）：
  {"model": "<命名空间:路径>", "textures": {...}, "elements": [原样元素...]}
"""
import json
import os
import shutil
import sys

sys.stdout.reconfigure(encoding='utf-8', errors='replace')

RES = r'E:\pifu\pifu-mod\src\main\resources'
GEO = os.path.join(RES, 'assets', 'pifu', 'geometry')
ALLOWED = {-45.0, -22.5, 0.0, 22.5, 45.0}

# (类型目录, 文件目录, 模型命名空间)
TARGETS = [
    ('hat', os.path.join(RES, 'assets', 'hats', 'models', 'item'), 'hats:item/'),
    ('knife', os.path.join(RES, 'assets', 'starrailexpress', 'models', 'item', 'skins', 'knife'), 'starrailexpress:item/skins/knife/'),
    ('bat', os.path.join(RES, 'assets', 'starrailexpress', 'models', 'item', 'skins', 'bat'), 'starrailexpress:item/skins/bat/'),
    ('revolver', os.path.join(RES, 'assets', 'starrailexpress', 'models', 'item', 'skins', 'revolver'), 'starrailexpress:item/skins/revolver/'),
    ('grenade', os.path.join(RES, 'assets', 'starrailexpress', 'models', 'item', 'skins', 'grenade'), 'starrailexpress:item/skins/grenade/'),
]

# 只处理本次新入库、且被门禁点名的那 7 个
WANTED = {
    'hats:item/pifu_tianshi_xiaoyan', 'hats:item/pifu_lingguang', 'hats:item/pifu_succubus_tail',
    'starrailexpress:item/skins/knife/pifu_daoqing_fan',
    'starrailexpress:item/skins/bat/pifu_shatter_hammer',
    'starrailexpress:item/skins/bat/pifu_green_feather_racket',
    'starrailexpress:item/skins/bat/pifu_qingling_guitar',
}


def unsafe(el):
    rot = el.get('rotation')
    if isinstance(rot, dict):
        if any(k in rot for k in ('x', 'y', 'z')):
            return 'multi-axis'
        angle = rot.get('angle')
        if angle is not None and float(angle) not in ALLOWED:
            return 'angle=%s' % angle
        axis = rot.get('axis')
        if axis is not None and axis not in ('x', 'y', 'z'):
            return 'axis=%s' % axis
    for key in ('from', 'to'):
        vals = el.get(key)
        if isinstance(vals, list):
            for v in vals:
                if v < -16 or v > 32:
                    return '%s out of bounds' % key
    return None


report = []
for kind, folder, ns in TARGETS:
    if not os.path.isdir(folder):
        continue
    for f in sorted(os.listdir(folder)):
        if not f.endswith('.json') or f.endswith('_in_hand.json'):
            continue
        model_id = ns + f[:-5]
        if model_id not in WANTED:
            continue
        path = os.path.join(folder, f)
        doc = json.load(open(path, encoding='utf-8'))
        elements = doc.get('elements') or []
        bad = [(i, el, unsafe(el)) for i, el in enumerate(elements) if unsafe(el)]
        if not bad:
            report.append((model_id, '无需拆分（全部元素合法）', 0, len(elements)))
            continue

        geo_path = os.path.join(GEO, kind, f)
        os.makedirs(os.path.dirname(geo_path), exist_ok=True)
        geometry = {
            'model': model_id,
            'textures': doc.get('textures') or {},
            'elements': [el for _i, el, _r in bad],
        }
        with open(geo_path, 'w', encoding='utf-8', newline='\n') as fh:
            json.dump(geometry, fh, ensure_ascii=False, indent=2)
            fh.write('\n')

        kept = [el for i, el in enumerate(elements) if i not in {i for i, _e, _r in bad}]
        if kept:
            doc['elements'] = kept
        else:
            doc.pop('elements', None)
        with open(path, 'w', encoding='utf-8', newline='\n') as fh:
            json.dump(doc, fh, ensure_ascii=False, indent=2)
            fh.write('\n')
        shutil.copyfile(path, os.path.join(folder, f[:-5] + '_in_hand.json'))
        # 铁律：只有主体模型带 hats:anchor；手持副本必须去掉（门禁会查）
        hand_path = os.path.join(folder, f[:-5] + '_in_hand.json')
        hand_doc = json.load(open(hand_path, encoding='utf-8'))
        if 'hats:anchor' in hand_doc:
            del hand_doc['hats:anchor']
            with open(hand_path, 'w', encoding='utf-8', newline='\n') as fh:
                json.dump(hand_doc, fh, ensure_ascii=False, indent=2)
                fh.write('\n')

        report.append((model_id, '; '.join(sorted({r for _i, _e, r in bad})), len(bad), len(kept)))

print('拆分结果：')
for model_id, why, moved, kept in report:
    print('  %-52s 搬入几何 %3d 个  主体保留 %3d 个  原因: %s' % (model_id, moved, kept, why))
missing = WANTED - {m for m, _w, _m2, _k in report}
if missing:
    print()
    print('未处理（找不到模型文件）:', missing)
