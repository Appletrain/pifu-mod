# -*- coding: utf-8 -*-
"""扫描奖池配置，列出红皮残留。只读。"""
import json
import os

BASE = r"E:\pifu\pifu-mod\src\main\resources\assets\starrailexpress\models\item\skins"


def red_keys():
    out = set()
    for kind, pref in (("knife", "pifu_mcs_"), ("bat", "pifu_hs_"), ("revolver", "pifu_yzm")):
        for f in os.listdir(os.path.join(BASE, kind)):
            if f.endswith(".json") and "_in_hand" not in f and f.startswith(pref):
                out.add(kind + "/" + f[:-5])
    out.add("back/ring_of_the_end")
    return out


REDS = red_keys()


def load(p):
    with open(p, "r", encoding="utf-8-sig") as fh:
        return json.load(fh)


def report(path):
    d = load(path)
    print("==", path)
    for section in ("pools", "crates"):
        sec = d.get(section)
        if not isinstance(sec, dict):
            continue
        print("  -- section:", section)
        for cid, c in sec.items():
            w = c.get("skinWeights") or {}
            hits = {k: v for k, v in w.items() if k in REDS}
            flag = "" if not hits else "  <== 有红皮 %d" % len(hits)
            print("     %-12s enabled=%-5s 条目=%-4d 红皮=%-3d%s"
                  % (cid, c.get("enabled"), len(w), len(hits), flag))
            for k, v in sorted(hits.items()):
                print("         %-34s weight=%s" % (k, v))


for p in [
    r"E:\.minecraft\versions\列车自动更新\saves\新的世界\habitrain_lottery\config\crates.json",
    r"E:\pifu\临时\server-config\pools.json",
    r"E:\pifu\临时\红箱武器皮肤\crates-武器皮肤按类型分摊-红箱不动.json",
]:
    if os.path.exists(p):
        report(p)
    else:
        print("MISSING", p)

print()
print("红皮候选清单（%d 件）：" % len(REDS))
for k in sorted(REDS):
    print("  ", k)
