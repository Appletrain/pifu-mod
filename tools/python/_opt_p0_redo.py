# -*- coding: utf-8 -*-
import os, shutil
from PIL import Image
ASSETS = r"E:\pifu\pifu-mod\src\main\resources\assets"
BACKUP = r"E:\pifu\备份\pifu_贴图优化_20261126"
MODROOT = r"E:\pifu\pifu-mod"

# 1) 还原上一轮改过的 31 张（备份里是原图）
restored = 0
for dp, dn, fn in os.walk(os.path.join(BACKUP, "src", "main", "resources", "assets")):
    for f in fn:
        if not f.endswith(".png"): continue
        b = os.path.join(dp, f)
        rel = os.path.relpath(b, os.path.join(BACKUP, "src", "main", "resources", "assets"))
        dst = os.path.join(ASSETS, rel)
        shutil.copy2(b, dst); restored += 1
print("restored:", restored)

# 2) P0 只做真正进 blocks 图集的目录：textures/item/、textures/block/、textures/entity/conduit/
def in_atlas(rel):
    return rel.startswith(("item/", "block/", "entity/conduit/")) or "/textures/item/" in rel or "/textures/block/" in rel

def r16(v):
    t = int(round(v / 16.0)) * 16
    return max(16, t)

def pick(w, h):
    cs = []
    for cw in {max(16, (w//16)*16), max(16, ((w+15)//16)*16)}:
        for ch in {max(16, (h//16)*16), max(16, ((h+15)//16)*16)}:
            asp = abs((cw/ch) / (w/h) - 1.0)
            sc  = abs((cw/w) - 1.0) + abs((ch/h) - 1.0)
            cs.append((asp*3.0 + sc, cw, ch))
    cs.sort()
    return cs[0][1], cs[0][2]

rows = []
for line in open(r"E:\pifu\临时\_mip_bad.txt", encoding="utf-8").read().splitlines()[1:]:
    p = line.split("\t")
    if len(p) != 3: continue
    rel = p[2].replace("\\", "/")
    rows.append(rel)

done, skipped = 0, []
for rel in rows:
    if not rel.startswith(("starrailexpress/textures/item/", "hats/textures/item/")):
        skipped.append(rel); continue
    fp = os.path.join(ASSETS, rel)
    if not os.path.exists(fp):
        skipped.append(rel + " (missing)"); continue
    with Image.open(fp) as im:
        w, h = im.size
        im2 = im.convert("RGBA")
    nw, nh = pick(w, h)
    if (nw, nh) == (w, h): continue
    im2.resize((nw, nh), Image.LANCZOS).save(fp, "PNG", optimize=True)
    done += 1
    print(f"{rel}: {w}x{h} -> {nw}x{nh}")
print("P0 done:", done, "skipped:", skipped)

# 3) 复核：这些目录下是否还有 lowestOneBit<16 的图
bad = []
for rel in rows:
    fp = os.path.join(ASSETS, rel)
    if not os.path.exists(fp): continue
    with Image.open(fp) as im: w, h = im.size
    lob = min(w & -w, h & -h)
    if lob < 16: bad.append((rel, w, h, lob))
print("still bad:", bad)
