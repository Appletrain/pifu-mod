# -*- coding: utf-8 -*-
"""只读审计：贴图引用 / 重复内容 / 显存占用 / 动画帧数 / 模型重复。"""
import json, os, re, hashlib, sys
from collections import defaultdict, Counter
from PIL import Image

ROOT = r"E:\pifu\pifu-mod\src\main\resources\assets"
out = []
def p(s=""):
    out.append(str(s))

def tex_path(ref):
    """'hats:item/hats/x' -> 真路径；也接受裸名。"""
    if ":" in ref:
        ns, path = ref.split(":", 1)
    else:
        ns, path = "minecraft", ref
    return os.path.join(ROOT, ns, "textures", *path.split("/")) + ".png"

# ---------- 1. 收集所有模型里的贴图引用 ----------
refs = Counter()          # 解析后的 png 绝对路径 -> 引用次数
ref_by_dir = Counter()    # 引用来源目录（hats/item、skins/knife ...）
missing = []
model_files = []
for base, _, files in os.walk(ROOT):
    for f in files:
        if not f.endswith(".json"):
            continue
        fp = os.path.join(base, f)
        try:
            data = json.load(open(fp, encoding="utf-8"))
        except Exception:
            continue
        if not isinstance(data, dict):
            continue
        model_files.append(fp)
        tex = data.get("textures")
        if not isinstance(tex, dict):
            continue
        # 该模型自己声明的键
        resolved = {}
        for k, v in tex.items():
            if isinstance(v, str) and not v.startswith("#"):
                resolved[k] = v
        used = set()
        # elements 里 face.texture = "#0"
        for el in data.get("elements", []) or []:
            faces = el.get("faces") or {}
            for face in faces.values():
                if isinstance(face, dict) and isinstance(face.get("texture"), str):
                    used.add(face["texture"].lstrip("#"))
        # 没用 elements 的（如父模型/纯 display），把所有键都算上（particle 等）
        keys = used if used else set(resolved.keys())
        for k in keys:
            v = resolved.get(k)
            if not v:
                continue
            path = tex_path(v)
            refs[path] += 1
            ref_by_dir[os.path.relpath(base, ROOT)] += 1
            if not os.path.isfile(path):
                missing.append((os.path.relpath(fp, ROOT), k, v))

# ---------- 2. 所有 png ----------
all_png = []
for base, _, files in os.walk(ROOT):
    for f in files:
        if f.lower().endswith(".png"):
            all_png.append(os.path.join(base, f))

sha = defaultdict(list)
info = {}
for fp in all_png:
    try:
        im = Image.open(fp)
        w, h = im.size
    except Exception:
        continue
    info[fp] = (w, h, os.path.getsize(fp))
    sha[hashlib.sha256(open(fp, "rb").read()).hexdigest()].append(fp)

# ---------- 3. 动画帧数 ----------
def frames_of(fp):
    meta = fp + ".mcmeta"
    if not os.path.isfile(meta):
        return None
    try:
        d = json.load(open(meta, encoding="utf-8"))
        a = d.get("animation", {})
        if isinstance(a.get("frames"), list):
            return len(a["frames"])
        w, h, _ = info[fp]
        # 竖条
        return None
    except Exception:
        return None

# ---------- 4. 输出 ----------
referenced = {p for p in refs if os.path.isfile(p)}
unreferenced = [p for p in all_png if p not in referenced]

def rel(p):
    return os.path.relpath(p, ROOT).replace("\\", "/")

p("=" * 78)
p("总览")
p("=" * 78)
p(f"模型 json 文件          : {len(model_files)}")
p(f"png 文件                : {len(all_png)}  ({sum(v[2] for v in info.values()):,} B)")
p(f"被模型引用的 png（去重）: {len(referenced)}")
p(f"完全没被任何模型引用    : {len(unreferenced)}  ({sum(info[x][2] for x in unreferenced if x in info):,} B)")
p(f"引用了但文件不存在      : {len(missing)}")

def pix(p_):
    w, h, _ = info[p_]
    return w * h
tot_ref_px = sum(pix(x) for x in referenced)
p(f"被引用贴图的总像素      : {tot_ref_px:,}  (~{tot_ref_px*4/1024/1024:.2f} MiB RGBA 常驻)")

p()
p("=" * 78)
p("A. 内容完全相同的贴图（同一张图存了多份 → 多份显存 + jar 体积）")
p("=" * 78)
dup_groups = {h: ps for h, ps in sha.items() if len(ps) > 1}
dup_px = 0
rows = []
for h, ps in dup_groups.items():
    ps = sorted(ps)
    w, hh, sz = info[ps[0]]
    extra = len(ps) - 1
    dup_px += pix(ps[0]) * extra
    rows.append((pix(ps[0]) * extra, extra, w, hh, ps))
rows.sort(reverse=True)
p(f"重复组数 {len(dup_groups)}，多余副本合计 {sum(r[1] for r in rows)} 个，多占像素 {dup_px:,} (~{dup_px*4/1024/1024:.2f} MiB)")
for px_, extra, w, hh, ps in rows[:15]:
    p(f"  {w}x{hh} x{len(ps)} 多占 {px_:,} px")
    for x in ps:
        p(f"      {rel(x)}")

p()
p("=" * 78)
p("B. 单张像素最大的 20 个被引用贴图")
p("=" * 78)
for fp in sorted(referenced, key=lambda x: -pix(x))[:20]:
    w, h, sz = info[fp]
    fr = frames_of(fp)
    p(f"  {w:>4}x{h:<5} {pix(fp):>9,}px  {sz:>8,}B  引用{refs[fp]:>3}次  {rel(fp)}" + (f"  frames={fr}" if fr else ""))

p()
p("=" * 78)
p("C. 动画贴图（帧数 / 尺寸）")
p("=" * 78)
anim = []
for fp in referenced:
    m = fp + ".mcmeta"
    if os.path.isfile(m):
        w, h, sz = info[fp]
        try:
            d = json.load(open(m, encoding="utf-8"))
        except Exception:
            d = {}
        a = d.get("animation", {})
        fr = len(a["frames"]) if isinstance(a.get("frames"), list) else (h // w if w else 0)
        anim.append((w * h, fr, w, h, sz, fp))
anim.sort(reverse=True)
p(f"动画贴图 {len(anim)} 张，合计像素 {sum(a[0] for a in anim):,} (~{sum(a[0] for a in anim)*4/1024/1024:.2f} MiB)")
for px_, fr, w, h, sz, fp in anim[:15]:
    p(f"  {w:>4}x{h:<5} 帧≈{fr:<3} {px_:>9,}px  {rel(fp)}")

p()
p("=" * 78)
p("D. 没被引用的 png（占 jar 体积，不占显存；若被父模型/代码引用则属误报）")
p("=" * 78)
un = sorted(unreferenced, key=lambda x: -info[x][2])
p(f"合计 {len(un)} 个 / {sum(info[x][2] for x in un):,} B")
for fp in un[:15]:
    w, h, sz = info[fp]
    p(f"  {w:>4}x{h:<5} {sz:>8,}B  {rel(fp)}")

p()
p("=" * 78)
p("E. 模型 json 内容完全相同")
p("=" * 78)
msha = defaultdict(list)
for fp in model_files:
    msha[hashlib.sha256(open(fp, "rb").read()).hexdigest()].append(fp)
mdup = {h: v for h, v in msha.items() if len(v) > 1}
p(f"重复组 {len(mdup)}，多余文件 {sum(len(v)-1 for v in mdup.values())}")
for h, v in sorted(mdup.items(), key=lambda kv: -len(kv[1]))[:10]:
    p(f"  x{len(v)}  {os.path.getsize(v[0]):,}B")
    for x in v:
        p(f"      {os.path.relpath(x, ROOT)}")

p()
p("=" * 78)
p("F. 贴图引用：按目录统计")
p("=" * 78)
for d, c in ref_by_dir.most_common(12):
    p(f"  {c:>5}  {d}")

open(r"E:\pifu\临时\_vram_audit.txt", "w", encoding="utf-8").write("\n".join(out))
print("\n".join(out))
