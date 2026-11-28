# -*- coding: utf-8 -*-
import os, json, hashlib
from collections import defaultdict
from PIL import Image

A = r"E:\pifu\pifu-mod\src\main\resources\assets"

def tex_path(ref):
    ns, path = (ref.split(":", 1) if ":" in ref else ("minecraft", ref))
    return os.path.join(A, ns, "textures", *path.split("/")) + ".png"

refs = set()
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
        t = js.get("textures")
        if not isinstance(t, dict):
            continue
        for v in t.values():
            if isinstance(v, str) and not v.startswith("#"):
                refs.add(os.path.normpath(tex_path(v)))

sha = defaultdict(list)
for base, _, fs in os.walk(A):
    for f in fs:
        if not f.lower().endswith(".png"):
            continue
        fp = os.path.join(base, f)
        sha[hashlib.sha256(open(fp, "rb").read()).hexdigest()].append(fp)

print("=== 重复组：两份都被模型引用（真·双份显存）===")
waste = 0
for h, ps in sorted(sha.items(), key=lambda kv: -len(kv[1])):
    if len(ps) < 2:
        continue
    r = [p for p in ps if os.path.normpath(p) in refs]
    if len(r) < 2:
        continue
    w, h2 = Image.open(r[0]).size
    extra = (len(r) - 1) * w * h2
    waste += extra
    print("  {}x{} refs={} 多占 {} px  {}".format(w, h2, len(r), format(extra, ","), os.path.relpath(r[0], A)))
    for x in r[1:]:
        print("        dup: " + os.path.relpath(x, A))
print("referenced-duplicate waste total {} px = {:.2f} MiB".format(format(waste, ","), waste * 4 / 1024 / 1024))

print()
print("=== 只被『未被引用的模型』引用 / 完全没人管 ===")
print()

print("=== 假如把被引用且最长边 >256 的贴图缩到 256 ===")
tot = 0
save = 0
n = 0
for base, _, fs in os.walk(A):
    for f in fs:
        if not f.lower().endswith(".png"):
            continue
        fp = os.path.join(base, f)
        p = os.path.normpath(fp)
        if p not in refs:
            continue
        w, h = Image.open(fp).size
        tot += w * h
        if max(w, h) > 256:
            s = 256.0 / max(w, h)
            nw = max(1, int(round(w * s)))
            nh = max(1, int(round(h * s)))
            save += w * h - nw * nh
            n += 1
print("被引用贴图 {} px；>256 的 {} 张；缩到 256 可省 {} px = {:.1f} MiB".format(
    format(tot, ","), n, format(save, ","), save * 4 / 1024 / 1024))

print()
print("=== 只缩 >1024 的（保守方案）===")
save2 = 0
n2 = 0
for base, _, fs in os.walk(A):
    for f in fs:
        if not f.lower().endswith(".png"):
            continue
        fp = os.path.join(base, f)
        if os.path.normpath(fp) not in refs:
            continue
        w, h = Image.open(fp).size
        if max(w, h) > 1024:
            s = 1024.0 / max(w, h)
            nw = max(1, int(round(w * s)))
            nh = max(1, int(round(h * s)))
            save2 += w * h - nw * nh
            n2 += 1
print(">1024 的 {} 张；缩到 1024 可省 {} px = {:.1f} MiB".format(
    n2, format(save2, ","), save2 * 4 / 1024 / 1024))
