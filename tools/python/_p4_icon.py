# -*- coding: utf-8 -*-
import os, shutil
from PIL import Image
A=r"E:\pifu\pifu-mod\src\main\resources\assets"
BK=r"E:\pifu\备份\pifu_p4_icon_20261126"
os.makedirs(BK,exist_ok=True)
rows=[]
for dp,dn,fn in os.walk(A):
    for f in fn:
        if not f.endswith("_icon.png"): continue
        p=os.path.join(dp,f)
        with Image.open(p) as im: w,h=im.size
        if max(w,h)<=64: continue
        rel=os.path.relpath(p,A)
        dst=os.path.join(BK,rel)
        os.makedirs(os.path.dirname(dst),exist_ok=True)
        shutil.copy2(p,dst)
        old=os.path.getsize(p)
        im=Image.open(p).convert("RGBA").resize((64,64),Image.LANCZOS)
        im.save(p,optimize=True)
        rows.append((rel,(w,h),old,os.path.getsize(p)))
print(f"resized {len(rows)}")
for r,(w,h),o,n in rows: print(f"  {r}  {w}x{h} -> 64x64   {o:,} -> {n:,} B")
print(f"total bytes {sum(o for *_ ,o,_ in [(r,wh,o,n) for r,wh,o,n in rows]):,} -> {sum(n for *_,n in rows):,}")
