# -*- coding: utf-8 -*-
"""体积审计（带中文名）：输出可直接发到聊天里的文字清单，并重写桌面报告。"""
import json, os, io, sys, csv

sys.stdout.reconfigure(encoding='utf-8')

ROOT = r'E:\pifu\pifu-mod\src\main\resources\assets'
OUT_MD = r'E:\桌面\皮肤体积报告.md'
OUT_CSV = r'E:\桌面\皮肤体积报告.csv'

def load_json(p):
    with io.open(p, 'r', encoding='utf-8-sig') as f:
        return json.load(f)

# ---------- 中文名 ----------
names = {}
def add_name(i, n):
    if i and n and i not in names:
        names[i] = n

for f in ('zh_cn.json',):
    for ns in ('pifu', 'hats'):
        p = os.path.join(ROOT, ns, 'lang', f)
        if not os.path.exists(p):
            continue
        try:
            d = load_json(p)
        except Exception:
            continue
        for k, v in d.items():
            if k.endswith('.desc') or not isinstance(v, str):
                continue
            parts = k.split('.')
            # item.hats.<id> / screen.sre.skins.<kind>.<id>.name / skin.habitrain_lottery.back.<id>
            if k.startswith('item.hats.'):
                add_name(parts[-1], v)
            elif k.startswith('screen.sre.skins.') and k.endswith('.name'):
                add_name(parts[-2], v)
            elif k.startswith('skin.habitrain_lottery.back.'):
                add_name(parts[-1], v)

def zh(i):
    return names.get(i, '')

# ---------- 扫描 ----------
def faces_of(m):
    return sum(len(el.get('faces', {}) or {}) for el in (m.get('elements') or []))

def tex_path(ref):
    ns, path = ref.split(':', 1)
    return os.path.join(ROOT, ns, 'textures', path.replace('/', os.sep) + '.png')

def tex_info(m):
    best, total, frames = (0, 0), 0, 1
    seen = set()
    for v in (m.get('textures') or {}).values():
        if not isinstance(v, str) or v.startswith('#'):
            continue
        p = tex_path(v)
        if not os.path.exists(p) or p in seen:
            continue
        seen.add(p)
        total += os.path.getsize(p)
        w = h = 0
        try:
            from PIL import Image
            with Image.open(p) as im:
                w, h = im.size
        except Exception:
            pass
        if w * h > best[0] * best[1]:
            best = (w, h)
        mc = p + '.mcmeta'
        if os.path.exists(mc):
            try:
                anim = load_json(mc).get('animation') or {}
                fr = anim.get('frames')
                f = len(fr) if isinstance(fr, list) else max(1, int(h / (anim.get('height') or w or h)))
                frames = max(frames, f)
            except Exception:
                pass
    return best[0], best[1], total, frames

recs = []
def stat(path, cat, kind, sid):
    try:
        m = load_json(path)
    except Exception:
        return
    r = dict(cat=cat, kind=kind, id=sid, zh=zh(sid))
    r['elements'] = len(m.get('elements') or [])
    r['faces'] = faces_of(m)
    r['json'] = os.path.getsize(path)
    geo = os.path.join(ROOT, 'pifu', 'geometry', kind, sid + '.json')
    r['geo_faces'] = r['geo_bytes'] = 0
    if os.path.exists(geo):
        try:
            g = load_json(geo)
            r['geo_faces'] = faces_of(g) if isinstance(g, dict) else 0
        except Exception:
            pass
        r['geo_bytes'] = os.path.getsize(geo)
    r['total_faces'] = r['faces'] + r['geo_faces']
    w, h, tb, fr = tex_info(m)
    r.update(tex_w=w, tex_h=h, tex_bytes=tb, frames=fr)
    ih = path[:-5] + '_in_hand.json'
    r['inhand_bytes'] = os.path.getsize(ih) if os.path.exists(ih) else 0
    r['total_bytes'] = r['json'] + r['inhand_bytes'] + r['geo_bytes'] + tb
    recs.append(r)

hdir = os.path.join(ROOT, 'hats', 'models', 'item')
for f in sorted(os.listdir(hdir)):
    if f.endswith('.json') and not f.endswith('_in_hand.json'):
        stat(os.path.join(hdir, f), '帽子', 'hat', f[:-5])
for f in sorted(os.listdir(os.path.join(hdir, 'skins', 'back'))):
    if f.endswith('.json'):
        stat(os.path.join(hdir, 'skins', 'back', f), '背饰', 'back', f[:-5])
sdir = os.path.join(ROOT, 'starrailexpress', 'models', 'item', 'skins')
KIND_CN = {'knife': '刀', 'revolver': '左轮', 'bat': '球棒', 'grenade': '手雷'}
for kind, cn in KIND_CN.items():
    kd = os.path.join(sdir, kind)
    for f in sorted(os.listdir(kd)):
        if f.endswith('.json') and not f.endswith('_in_hand.json'):
            stat(os.path.join(kd, f), cn, kind, f[:-5])

def kb(b):
    return '%.0f KB' % (b / 1024.0) if b < 1024 * 1024 else '%.2f MB' % (b / 1048576.0)

HEAVY, MID, TEX = 3000, 1500, 512
heavy = sorted([r for r in recs if r['total_faces'] >= HEAVY], key=lambda r: -r['total_faces'])
mid = sorted([r for r in recs if MID <= r['total_faces'] < HEAVY], key=lambda r: -r['total_faces'])
bigtex = [r for r in recs if max(r['tex_w'], r['tex_h']) > TEX]
anim = sorted([r for r in recs if r['frames'] >= 8], key=lambda r: -r['frames'])

def nm(r):
    return '`%s`（%s）' % (r['id'], r['zh']) if r['zh'] else '`%s`' % r['id']

print('=== A 超重（≥%d 面）%d 件 ===' % (HEAVY, len(heavy)))
for cat in ('帽子', '背饰', '刀', '左轮', '球棒', '手雷'):
    sub = [r for r in heavy if r['cat'] == cat]
    if not sub:
        continue
    print('【%s %d 件】' % (cat, len(sub)))
    for r in sub:
        print('  %s %d 面｜%s｜贴图 %dx%d' % (nm(r), r['total_faces'], kb(r['total_bytes']), r['tex_w'], r['tex_h']))
print()
print('=== B 偏重（%d~%d 面）%d 件 ===' % (MID, HEAVY - 1, len(mid)))
for cat in ('帽子', '背饰', '刀', '左轮', '球棒', '手雷'):
    sub = [r for r in mid if r['cat'] == cat]
    if not sub:
        continue
    print('【%s %d 件】' % (cat, len(sub)))
    for r in sub:
        print('  %s %d 面｜%s' % (nm(r), r['total_faces'], kb(r['total_bytes'])))
print()
print('=== C 贴图 >%d 像素（按面积）%d 件 ===' % (TEX, len(bigtex)))
for r in sorted(bigtex, key=lambda r: -(r['tex_w'] * r['tex_h'])):
    mib = r['tex_w'] * r['tex_h'] * 4 / 1048576.0
    print('  %s %dx%d｜%d 帧｜显存≈%.1f MiB｜贴图 %s' % (nm(r), r['tex_w'], r['tex_h'], r['frames'], mib, kb(r['tex_bytes'])))
print()
print('=== D 动画帧条 ≥8 帧 ===')
for r in anim:
    print('  %s %d 帧｜%dx%d｜%s' % (nm(r), r['frames'], r['tex_w'], r['tex_h'], kb(r['total_bytes'])))
print()
print('合计 %d 件 %d 面 %s' % (len(recs), sum(r['total_faces'] for r in recs), kb(sum(r['total_bytes'] for r in recs))))

# ---------- 报告文件（带中文名） ----------
lines = ['# pifu 皮肤体积清单（带中文名）', '',
         '口径：面数 = 主体 + 自建几何（实际绘制）；贴图为该模型引用的最大一张。', '']
for cat in ('帽子', '背饰', '刀', '左轮', '球棒', '手雷'):
    sub = sorted([r for r in recs if r['cat'] == cat], key=lambda r: -r['total_faces'])
    lines += ['## %s（%d 件，合计 %d 面）' % (cat, len(sub), sum(r['total_faces'] for r in sub)), '',
              '| # | 中文名 | id | 面数 | 贴图 | 帧 | 体积 |', '| --- | --- | --- | --- | --- | --- | --- |']
    for i, r in enumerate(sub[:25], 1):
        lines.append('| %d | %s | `%s` | %d | %dx%d | %d | %s |' % (i, r['zh'] or '—', r['id'], r['total_faces'], r['tex_w'], r['tex_h'], r['frames'], kb(r['total_bytes'])))
    lines.append('')
with io.open(OUT_MD, 'w', encoding='utf-8') as f:
    f.write('\n'.join(lines))
with io.open(OUT_CSV, 'w', encoding='utf-8-sig', newline='') as f:
    w = csv.writer(f)
    w.writerow(['类别', 'id', '中文名', '主体面', '几何面', '总面数', '贴图宽', '贴图高', '帧数', '总字节'])
    for r in recs:
        w.writerow([r['cat'], r['id'], r['zh'], r['faces'], r['geo_faces'], r['total_faces'], r['tex_w'], r['tex_h'], r['frames'], r['total_bytes']])
