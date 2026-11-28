# -*- coding: utf-8 -*-
"""找出「只被隐形锚点元素引用」的贴图 —— 它们进 blocks 图集纯属浪费（真实渲染另有 standalone 上传）。"""
import os, json
from collections import defaultdict
from PIL import Image

A = r"E:\pifu\pifu-mod\src\main\resources\assets"

def tex_path(ref):
    ns, path = (ref.split(":", 1) if ":" in ref else ("minecraft", ref))
    return os.path.join(A, ns, "textures", *path.split("/")) + ".png"

def is_anchor(el):
    fr = el.get("from") or [0, 0, 0]
    to = el.get("to") or [0, 0, 0]
    return min(fr) >= 31.8 and max(to) <= 32.01

where = defaultdict(list)     # png -> [(model, kind)]
for base, _, fs in os.walk(A):
    for f in fs:
        if not f.endswith(".json"):
            continue
        fp = os.path.join(base, f)
        try:
            js = json.load(open(fp, encoding="utf-8"))
        except Exception:
            continue
        if not isinstance(js, dict):
            continue
        els = js.get("elements") or []
        t = js.get("textures") or {}
        if not isinstance(t, dict):
            continue
        used = set()
        for el in els:
            for face in (el.get("faces") or {}).values():
                if isinstance(face.get("texture"), str):
                    used.add(face["texture"].lstrip("#"))
        anchors = bool(els) and all(is_anchor(e) for e in els)
        kind = "anchor-only" if anchors else "real"
        for k in used:
            v = t.get(k)
            if isinstance(v, str) and not v.startswith("#"):
                where[os.path.normpath(tex_path(v))].append((os.path.relpath(fp, A), kind))

rows = []
tot = 0
for png, uses in where.items():
    if not os.path.isfile(png):
        continue
    if all(k == "anchor-only" for _, k in uses) and any(k == "anchor-only" for _, k in uses):
        w, h = Image.open(png).size
        rows.append((w * h, w, h, os.path.relpath(png, A), len(uses)))
        tot += w * h
rows.sort(reverse=True)
print("=== 只被隐形锚点引用（真实 3D 另有 standalone 上传 → 这张图在这里是双份）===")
for px, w, h, rel, n in rows:
    print("  {:>5}x{:<5} {:>10,}px  x{}  {}".format(w, h, px, n, rel))
print("合计 {} 张 / {:,} px / {:.1f} MiB（图集里的纯浪费）".format(len(rows), tot, tot * 4 / 1024 / 1024))
