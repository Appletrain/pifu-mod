# -*- coding: utf-8 -*-
import os, json
SRE = r"E:\pifu\pifu-mod\src\main\resources\assets\starrailexpress"
MOVED = [("knife", x) for x in ["pifu_mcs_v5g8j1m","pifu_mcs_w2h6n4r","pifu_mcs_x8q0p5r","pifu_mcs_r4t2b8j","pifu_mcs_z9p3l7x","pifu_mcs_k3f7d2q","pifu_mcs_q4t8y1b","pifu_mcs_u1b4n8f","pifu_mcs_y3c6x9p","pifu_mcs_q7s1t4","pifu_mcs_o2d7h5l","pifu_mcs_r6s2k9c","pifu_mcs_e7m5v3d","pifu_mcs_l2q9j4"]] + [("bat","pifu_hs_sabre"),("bat","pifu_hs_bat")]

# 收集所有模型里出现的老路径引用
old_refs = {}
for dp, dn, fn in os.walk(r"E:\pifu\pifu-mod\src\main\resources\assets"):
    for f in fn:
        if not f.endswith(".json"): continue
        p = os.path.join(dp, f)
        try: d = json.load(open(p, encoding="utf-8"))
        except Exception: continue
        if not isinstance(d, dict): continue
        t = d.get("textures")
        if not isinstance(t, dict): continue
        for k, v in t.items():
            if isinstance(v, str) and "item/skins/" in v:
                old_refs.setdefault(v, []).append(os.path.basename(p))

removed = 0
for kind, sid in MOVED:
    src = os.path.join(SRE, "textures", "item", "skins", kind, sid + ".png")
    dst = os.path.join(SRE, "textures", "pifu3d", "skins", kind, sid + ".png")
    key = f"starrailexpress:item/skins/{kind}/{sid}"
    if not os.path.exists(dst):
        print("SKIP no pifu3d copy:", kind, sid); continue
    if not os.path.exists(src):
        print("already gone:", kind, sid); continue
    refs = old_refs.get(key, [])
    if refs:
        print("KEEP (still referenced by", refs[:3], "):", kind, sid); continue
    os.remove(src)
    removed += 1
print("removed stale item/ copies:", removed)

# 验证：stub 模型现在指向 pifu_anchor
bad = []
for kind, sid in MOVED:
    p = os.path.join(SRE, "models", "item", "skins", kind, sid + ".json")
    d = json.load(open(p, encoding="utf-8"))
    t = d.get("textures", {})
    if t.get("0") != "starrailexpress:item/pifu_anchor" or t.get("particle") != "starrailexpress:item/pifu_anchor":
        bad.append((kind, sid, t))
print("stub models still pointing elsewhere:", bad)
