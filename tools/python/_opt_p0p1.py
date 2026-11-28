# -*- coding: utf-8 -*-
import os, json, shutil, io, time
from PIL import Image

ASSETS = r"E:\pifu\pifu-mod\src\main\resources\assets"
JAVA   = r"E:\pifu\pifu-mod\src\main\java\com\pifu\knife\client\McsKnifeAssets.java"
BACKUP = r"E:\pifu\备份\pifu_贴图优化_20261126"
os.makedirs(BACKUP, exist_ok=True)
log = []
def say(s):
    log.append(s); print(s)

def backup(path):
    rel = os.path.relpath(path, r"E:\pifu\pifu-mod")
    dst = os.path.join(BACKUP, rel)
    os.makedirs(os.path.dirname(dst), exist_ok=True)
    if not os.path.exists(dst):
        shutil.copy2(path, dst)

# ---------- P0: 尺寸对齐到 16 的倍数 ----------
bad = []
for line in open(r"E:\pifu\临时\_mip_bad.txt", encoding="utf-8").read().splitlines()[1:]:
    parts = line.split("\t")
    if len(parts) != 3: continue
    bad.append(parts[2].replace("\\", "/"))

def r16(v):
    t = int(round(v / 16.0)) * 16
    return max(16, t)

say(f"P0 targets: {len(bad)}")
p0_done = 0
for rel in bad:
    p = os.path.join(ASSETS, rel)
    if not os.path.exists(p):
        say(f"  MISS {rel}"); continue
    with Image.open(p) as im:
        w, h = im.size
        mode = im.mode
        im2 = im.convert("RGBA")
    nw, nh = r16(w), r16(h)
    if (nw, nh) == (w, h): continue
    backup(p)
    resized = im2.resize((nw, nh), Image.LANCZOS)
    resized.save(p, "PNG", optimize=True)
    p0_done += 1
    say(f"  {rel}: {w}x{h} -> {nw}x{nh}")
say(f"P0 resized: {p0_done}")

# ---------- P1: 骨骼皮 3D 贴图迁出 textures/item ----------
MOVED = [( "knife", x) for x in [
    "pifu_mcs_v5g8j1m","pifu_mcs_w2h6n4r","pifu_mcs_x8q0p5r","pifu_mcs_r4t2b8j","pifu_mcs_z9p3l7x",
    "pifu_mcs_k3f7d2q","pifu_mcs_q4t8y1b","pifu_mcs_u1b4n8f","pifu_mcs_y3c6x9p",
    "pifu_mcs_q7s1t4","pifu_mcs_o2d7h5l","pifu_mcs_r6s2k9c","pifu_mcs_e7m5v3d","pifu_mcs_l2q9j4",
]] + [("bat", "pifu_hs_sabre"), ("bat", "pifu_hs_bat")]

def is_anchor_stub(d):
    els = d.get("elements") or []
    if len(els) != 1: return False
    e = els[0]
    return e.get("from") == [31.9,31.9,31.9] and e.get("to") == [32,32,32]

SRE = os.path.join(ASSETS, "starrailexpress")
# 全量模型里对某贴图的引用（排除桩模型自身）
model_refs = {}
def walk_models():
    for dp, dn, fn in os.walk(ASSETS):
        for f in fn:
            if not f.endswith(".json"): continue
            p = os.path.join(dp, f)
            try:
                d = json.load(open(p, encoding="utf-8"))
            except Exception:
                continue
            if not isinstance(d, dict): continue
            texs = d.get("textures")
            if isinstance(texs, dict):
                for k, v in texs.items():
                    if isinstance(v, str) and not v.startswith("#"):
                        model_refs.setdefault(v, []).append(p)
walk_models()
say(f"models scanned: {len(model_refs)} distinct texture refs")

anchor_png = os.path.join(SRE, "textures", "item", "pifu_anchor.png")
if not os.path.exists(anchor_png):
    img = Image.new("RGBA", (16, 16), (0, 0, 0, 0))
    img.save(anchor_png, "PNG")
    say("created dummy anchor texture: textures/item/pifu_anchor.png")

moved = 0
for kind, sid in MOVED:
    src_png = os.path.join(SRE, "textures", "item", "skins", kind, sid + ".png")
    dst_png = os.path.join(SRE, "textures", "pifu3d", "skins", kind, sid + ".png")
    model   = os.path.join(SRE, "models", "item", "skins", kind, sid + ".json")
    if not os.path.exists(src_png):
        say(f"  SKIP(no png) {kind}/{sid}"); continue
    if not os.path.exists(model):
        say(f"  SKIP(no model) {kind}/{sid}"); continue
    d = json.load(open(model, encoding="utf-8"))
    if not is_anchor_stub(d):
        say(f"  SKIP(not anchor stub) {kind}/{sid}"); continue
    key = f"starrailexpress:item/skins/{kind}/{sid}"
    others = [p for p in model_refs.get(key, []) if os.path.normcase(p) != os.path.normcase(model)]
    if others:
        say(f"  SKIP(referenced elsewhere) {kind}/{sid} <- {[os.path.basename(x) for x in others][:3]}"); continue
    backup(src_png); backup(model)
    os.makedirs(os.path.dirname(dst_png), exist_ok=True)
    shutil.move(src_png, dst_png)
    texs = d.get("textures") or {}
    changed = False
    for k in ("0", "particle"):
        if texs.get(k) == key:
            texs[k] = "starrailexpress:item/pifu_anchor"; changed = True
    d["textures"] = texs
    with open(model, "w", encoding="utf-8", newline="\n") as f:
        json.dump(d, f, ensure_ascii=False, indent=2)
    moved += 1
    say(f"  moved {kind}/{sid}.png -> textures/pifu3d/skins/{kind}/  (model texs #0/particle -> pifu_anchor: {changed})")
say(f"P1 moved: {moved}")

# ---------- P1b: McsKnifeAssets 改路径 + 老路径兼容 ----------
src = open(JAVA, encoding="utf-8").read()
old = ('ResourceLocation texture =\n'
       '                ResourceLocation.parse("starrailexpress:textures/item/skins/" + kind + "/" + id + ".png");')
new = ('// 2026-11-26 服主批准：tacz 皮的 3D 贴图移出 textures/item/ —— 原版 blocks 图集按目录扫描\n'
       '        // （assets/*/textures/item/** 全收），放在那里会白白多占一份图集显存；改放 pifu3d/ 只由\n'
       '        // entityCutout 独立加载。老路径保留兜底，第三方皮肤包（pifu-df-pack 等）仍放原处也能用。\n'
       '        ResourceLocation texture = ResourceLocation.parse(\n'
       '                "starrailexpress:textures/pifu3d/skins/" + kind + "/" + id + ".png");\n'
       '        if (Minecraft.getInstance().getResourceManager().getResource(texture).isEmpty()) {\n'
       '            texture = ResourceLocation.parse("starrailexpress:textures/item/skins/" + kind + "/" + id + ".png");\n'
       '        }')
if old in src:
    backup(JAVA)
    src = src.replace(old, new, 1)
    open(JAVA, "w", encoding="utf-8", newline="\n").write(src)
    say("P1b patched McsKnifeAssets.java (pifu3d path + fallback)")
elif "textures/pifu3d/skins/" in src:
    say("P1b already patched")
else:
    say("P1b PATTERN NOT FOUND - inspect manually")

open(os.path.join(BACKUP, "_run_log.txt"), "w", encoding="utf-8").write("\n".join(log))
say("backup dir: " + BACKUP)
