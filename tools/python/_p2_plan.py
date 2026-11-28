import json, os
from PIL import Image
ROOT = r"E:\pifu\pifu-mod\src\main\resources\assets"

# 1) 收集被模型引用的贴图（json textures + pifu3d 目录 + java 拼路径）
refs = set()
for ns in os.listdir(ROOT):
    mdir = os.path.join(ROOT, ns, "models")
    if not os.path.isdir(mdir): continue
    for dp, _, fns in os.walk(mdir):
        for fn in fns:
            if not fn.endswith(".json"): continue
            try: d = json.load(open(os.path.join(dp, fn), encoding="utf-8"))
            except Exception: continue
            for v in (d.get("textures") or {}).values():
                if not isinstance(v, str) or v.startswith("#"): continue
                parts = v.split(":")
                tns, path = (parts[0], parts[1]) if len(parts) == 2 else (ns, v)
                f = os.path.join(ROOT, tns, "textures", path + ".png")
                if os.path.isfile(f): refs.add(f)
# pifu3d 迁出的 16 张（运行时按 <kind>/<id> 拼路径）
p3 = os.path.join(ROOT, "starrailexpress", "textures", "pifu3d", "skins")
for dp, _, fns in os.walk(p3):
    for fn in fns:
        if fn.endswith(".png"): refs.add(os.path.join(dp, fn))

def frames_of(png):
    mc = png + ".mcmeta"
    w, h = Image.open(png).size
    if os.path.isfile(mc):
        try:
            d = json.load(open(mc, encoding="utf-8"))
            a = d.get("animation") or {}
            fr = a.get("frames")
            if isinstance(fr, list) and fr: return w, h, len(fr), True
            fh = a.get("height") or w
            return w, h, max(1, h // fh), True
        except Exception: pass
    if h > w and h % w == 0: return w, h, h // w, False
    return w, h, 1, False

def kind_of(f):
    low = f.lower()
    if "pifu3d" in low: return "骨骼(3D)"
    if "gui" in low: return "GUI"
    if os.sep + "hats" + os.sep in low and "skins" not in low.replace("hats" + os.sep + "textures", ""):
        pass
    if "textures" + os.sep + "item" + os.sep + "hats" + os.sep in low: return "帽子"
    if "skins" + os.sep + "back" + os.sep in low: return "背饰"
    for k in ("knife", "revolver", "bat", "grenade"):
        if "skins" + os.sep + k + os.sep in low: return "武器"
    if "textures" + os.sep + "item" + os.sep in low: return "帽子"
    return "其它"

TARGET = {"骨骼(3D)": 1024, "武器": 512, "帽子": 512, "背饰": 512, "其它": 512}
rows, skipped = [], []
for f in sorted(refs):
    w, h, frames, anim = frames_of(f)
    fh = h // frames
    fmax = max(w, fh)
    kind = kind_of(f)
    if kind == "GUI": skipped.append((f, w, h, "GUI 不进图集")); continue
    if fmax <= 512: continue
    tgt = TARGET.get(kind, 512)
    if anim and tgt < 256: tgt = 256
    if fmax <= tgt: continue
    s = tgt / fmax
    nw = max(16, int(round(w * s / 16)) * 16)
    nh_frame = max(16, int(round(fh * s / 16)) * 16)
    before = w * h
    after = nw * nh_frame * frames
    rows.append((before - after, kind, w, h, frames, anim, nw, nh_frame, os.path.getsize(f), os.path.relpath(f, ROOT)))

rows.sort(reverse=True)
tot_before = sum(r[2]*r[3] for r in rows)
tot_after = sum(r[6]*r[7]*r[4] for r in rows)
lines = [f"共 {len(rows)} 张；像素 {tot_before:,} -> {tot_after:,}（-{tot_before-tot_after:,} px ≈ -{(tot_before-tot_after)*4/1048576:.1f} MiB）", "",
         "档位 | 改前 | 帧 | 改后 | 省 px | 省 MiB | 文件"]
for save, kind, w, h, frames, anim, nw, nhf, size, rel in rows:
    lines.append(f"{kind} | {w}x{h} | {frames}{'帧(动画)' if anim else ''} | {nw}x{nhf*1} x{frames} | {save:,} | {save*4/1048576:.2f} | {rel}")
open(r"E:\桌面\P2_待改清单.txt", "w", encoding="utf-8").write("\n".join(lines))
print(f"count={len(rows)}  save_px={tot_before-tot_after:,}  save_MiB={(tot_before-tot_after)*4/1048576:.1f}")
from collections import Counter
c = Counter(r[1] for r in rows)
print("by kind:", dict(c))
for save, kind, w, h, frames, anim, nw, nhf, size, rel in rows[:15]:
    print(f"{kind:6s} {w}x{h} f={frames} -> {nw}x{nhf}  save={save:,}  {rel}")
