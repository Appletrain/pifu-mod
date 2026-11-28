# -*- coding: utf-8 -*-
import os, json, shutil
BASE=r"E:\pifu\pifu-mod\src\main\resources\assets\hats\models\item"
BK=r"E:\pifu\备份\pifu_p3_inhand_20261126"
os.makedirs(BK,exist_ok=True)
converted=[]; skipped=[]
for f in sorted(os.listdir(BASE)):
    if not f.endswith("_in_hand.json"): continue
    p=os.path.join(BASE,f)
    d=json.load(open(p,encoding="utf-8"))
    bid=f[:-len("_in_hand.json")]
    bp=os.path.join(BASE,bid+".json")
    if not os.path.exists(bp): skipped.append((f,"no base")); continue
    b=json.load(open(bp,encoding="utf-8"))
    if d.get("elements") != b.get("elements"): skipped.append((f,"elements differ")); continue
    if not d.get("display"): skipped.append((f,"no display")); continue
    new={"parent": "hats:item/"+bid}
    for k in ("display","texture_size","gui_light","ambientocclusion","overrides"):
        if k in d: new[k]=d[k]
    shutil.copy2(p,os.path.join(BK,f))
    old=os.path.getsize(p)
    json.dump(new,open(p,"w",encoding="utf-8"),ensure_ascii=False,separators=(",",":"))
    converted.append((f,old,os.path.getsize(p)))
print(f"converted {len(converted)}  skipped {len(skipped)}")
print(f"bytes: {sum(o for _,o,_ in converted):,} -> {sum(n for _,_,n in converted):,}  (-{sum(o-n for _,o,n in converted):,})")
for f,o,n in converted[:6]: print(f"   {f} {o:,} -> {n:,}")
print("skipped:",skipped[:8])
json.dump([(f,o,n) for f,o,n in converted],open(r"E:\pifu\临时\_p3_inhand.json","w",encoding="utf-8"),indent=1)
