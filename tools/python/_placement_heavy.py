# -*- coding: utf-8 -*-
"""生成 assets/pifu/placement/heavy.json：面数 > 1000 的帽子/背饰黑名单。

口径：物品模型 elements 的面数 + 自建几何 elements 的面数（几何接管时原版只画锚点，
所以按两者相加是偏保守的估计 —— 宁可多禁一件，也不让 3 件高模叠在一个人身上）。
用法：python 临时\_placement_heavy.py
"""
import io, json, os

RES = r"E:\pifu\pifu-mod\src\main\resources"
PRIV = r"E:\pifu\private-assets"
LIMIT = 1000
MODELS = [os.path.join(RES, "assets", "hats", "models", "item"),
          os.path.join(PRIV, "assets", "hats", "models", "item")]


def faces_of(path):
    try:
        with io.open(path, encoding="utf-8") as fh:
            data = json.load(fh)
    except Exception:
        return 0
    return sum(len(el.get("faces") or {}) for el in data.get("elements") or [])


heavy = []
for directory in MODELS:
    if not os.path.isdir(directory):
        continue
    for name in sorted(os.listdir(directory)):
        if not name.endswith(".json") or name.endswith("_in_hand.json"):
            continue
        sid = name[:-5]
        try:
            with io.open(os.path.join(directory, name), encoding="utf-8") as fh:
                model = json.load(fh)
        except Exception:
            continue
        if "elements" not in model:
            continue
        anchor = model.get("hats:anchor", "head")
        kind = "back" if anchor == "body" else "hat"
        total = faces_of(os.path.join(directory, name))
        for geometry_kind in ("hat", "back"):
            for root in (RES, PRIV):
                gp = os.path.join(root, "assets", "pifu", "geometry", geometry_kind, sid + ".json")
                if os.path.isfile(gp):
                    total += faces_of(gp)
                    break
        if total > LIMIT:
            heavy.append({"entry": "%s/%s" % (kind, sid), "faces": total})

heavy.sort(key=lambda x: -x["faces"])
out = {"faceLimit": LIMIT, "heavy": [h["entry"] for h in heavy]}
target = os.path.join(RES, "assets", "pifu", "placement", "heavy.json")
os.makedirs(os.path.dirname(target), exist_ok=True)
io.open(target, "w", encoding="utf-8", newline="\n").write(
    json.dumps(out, ensure_ascii=False, indent=2) + "\n")
print("wrote", target, "entries", len(out["heavy"]))
for h in heavy:
    print("   %-32s %6d" % (h["entry"], h["faces"]))
