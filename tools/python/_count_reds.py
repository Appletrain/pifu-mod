import json, os, glob
res = r"E:\pifu\pifu-mod\src\main\resources"
skins = os.path.join(res, "assets", "starrailexpress", "models", "item", "skins")
prefs = {"knife": ("pifu_mcs_", "pifu_df_"), "bat": ("pifu_hs_", "pifu_df_"),
         "revolver": ("pifu_yzm", "pifu_mcs_"), "grenade": ("pifu_", "efikt_")}
red = [p for p in ("pifu_mcs_", "pifu_hs_", "pifu_yzm")]
out = []
for kind in ("knife", "bat", "revolver", "grenade"):
    d = os.path.join(skins, kind)
    if not os.path.isdir(d):
        continue
    for f in sorted(os.listdir(d)):
        if not f.endswith(".json") or "_in_hand" in f:
            continue
        sid = f[:-5]
        if any(sid.startswith(p) for p in red):
            out.append(kind + "/" + sid)
        # hats/back 的 MYTHIC 由 hat_rarity.json 决定，另算
print("武器类红皮（按前缀）:", len(out))
for k in out: print("  ", k)
r = json.load(open(os.path.join(res, "data", "hats", "rarity", "hat_rarity.json"), encoding="utf-8-sig"))
mythic = [k for k, v in (r.get("rarity") or r).items() if str(v).upper() == "MYTHIC"]
print("hat_rarity MYTHIC:", mythic)
print("总计:", len(out) + len(mythic))
