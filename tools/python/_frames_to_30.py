# -*- coding: utf-8 -*-
"""把所有 >30 帧的动画贴图均匀抽样降到 30 帧（只选帧，不缩放、不插值）。"""
import io, os, json, shutil, sys
from PIL import Image

sys.stdout.reconfigure(encoding='utf-8')

ROOT = r'E:\pifu\pifu-mod\src\main\resources\assets'
BACKUP = r'E:\pifu\临时\_frame30_backup'
TARGET = 30

os.makedirs(BACKUP, exist_ok=True)

targets = []
for dp, dn, fn in os.walk(ROOT):
    for f in fn:
        if not f.endswith('.png.mcmeta'):
            continue
        mc = os.path.join(dp, f)
        png = mc[:-7]
        if not os.path.exists(png):
            continue
        meta = json.load(io.open(mc, encoding='utf-8-sig'))
        anim = meta.get('animation') or {}
        with Image.open(png) as im:
            w, h = im.size
        fh = anim.get('height') or w
        if isinstance(anim.get('frames'), list):
            # 显式帧表：长度就是帧数，>30 才处理；本包目前最大 27，直接跳过
            n = len(anim['frames'])
            if n > TARGET:
                raise SystemExit('explicit frames list >%d not handled: %s' % (TARGET, png))
            continue
        n = int(h / fh) if fh else 0
        if n > TARGET:
            targets.append((n, png, mc, w, h, fh, anim))

targets.sort(reverse=True)
print('will reduce %d textures:' % len(targets))
for n, png, mc, w, h, fh, anim in targets:
    print('  %3d -> %d  %s  (%dx%d, frame %dx%d, frametime %s)' % (
        n, TARGET, os.path.relpath(png, ROOT), w, h, w, fh, anim.get('frametime')))

for n, png, mc, w, h, fh, anim in targets:
    rel = os.path.relpath(png, ROOT)
    bak = os.path.join(BACKUP, rel)
    os.makedirs(os.path.dirname(bak), exist_ok=True)
    shutil.copy2(png, bak)
    shutil.copy2(mc, bak + '.mcmeta')

    idx = [int(round(i * (n - 1) / float(TARGET - 1))) for i in range(TARGET)]
    assert idx[0] == 0 and idx[-1] == n - 1 and len(set(idx)) == TARGET

    with Image.open(png) as im:
        im = im.convert('RGBA')
        out = Image.new('RGBA', (w, fh * TARGET), (0, 0, 0, 0))
        for slot, src in enumerate(idx):
            out.paste(im.crop((0, src * fh, w, src * fh + fh)), (0, slot * fh))
        out.save(png, format='PNG', optimize=True)

    old_ft = int(anim.get('frametime') or 1)
    new_ft = max(1, int(round(old_ft * n / float(TARGET))))
    anim2 = dict(anim)
    anim2['frametime'] = new_ft
    meta2 = dict(json.load(io.open(mc, encoding='utf-8-sig')))
    meta2['animation'] = anim2
    with io.open(mc, 'w', encoding='utf-8', newline='\n') as f:
        json.dump(meta2, f, ensure_ascii=False, indent=2)

    with Image.open(png) as chk:
        cw, ch = chk.size
    assert cw == w and ch == fh * TARGET, (cw, ch)
    print('  done %-58s %d->%d frames, frametime %d->%d, %d B -> %d B' % (
        rel, n, TARGET, old_ft, new_ft, os.path.getsize(bak), os.path.getsize(png)))

print('backup at', BACKUP)
