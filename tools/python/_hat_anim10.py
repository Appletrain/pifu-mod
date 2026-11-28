import json,os,shutil,struct
from PIL import Image
R=r"E:\pifu\pifu-mod\src\main\resources"
BK=r"E:\pifu\备份\hats_动画10帧_20261126"
TARGET=10
def png_size(p):
    with open(p,'rb') as f:
        f.read(8);f.read(4);f.read(4);w,h=struct.unpack('>II',f.read(8))
    return w,h
log=[]
for root,_,fs in os.walk(os.path.join(R,'assets','hats','textures')):
    for f in fs:
        if not f.endswith('.png'): continue
        p=os.path.join(root,f); mp=p+'.mcmeta'
        if not os.path.exists(mp): continue
        meta=json.load(open(mp,encoding='utf-8'))
        anim=meta.get('animation') or {}
        w,h=png_size(p); fw=anim.get('width',w); fh=anim.get('height',fw)
        N=h//fh if fh else 0
        frames=anim.get('frames')
        explicit=isinstance(frames,list) and frames
        played=len(frames) if explicit else N
        if played<=TARGET: continue
        # 取 10 个均匀采样的播放位置
        idxs=[round(i*(played-1)/(TARGET-1)) for i in range(TARGET)]
        src=[]
        for i in idxs:
            if explicit:
                fr=frames[i]
                src.append(fr if isinstance(fr,int) else fr.get('index',0))
            else:
                src.append(i)
        im=Image.open(p).convert('RGBA')
        out=Image.new('RGBA',(fw,fh*TARGET),(0,0,0,0))
        for row,si in enumerate(src):
            if si>=N: si%=N
            out.paste(im.crop((0,si*fh,fw,si*fh+fh)),(0,row*fh))
        # 备份
        rel=os.path.relpath(p,R); dst=os.path.join(BK,rel)
        os.makedirs(os.path.dirname(dst),exist_ok=True)
        if not os.path.exists(dst):
            shutil.copy2(p,dst); shutil.copy2(mp,dst+'.mcmeta')
        out.save(p)
        oldft=int(anim.get('frametime',1) or 1)
        newft=max(1,round(oldft*played/TARGET))
        anim.pop('frames',None)
        anim['frametime']=newft
        meta['animation']=anim
        with open(mp,'w',encoding='utf-8') as fo: json.dump(meta,fo,ensure_ascii=False,indent=2)
        log.append("%-56s played %2d -> %d   ft %d -> %d"%(rel,played,TARGET,oldft,newft))
open(r"E:\pifu\临时\_hat_anim10_log.txt",'w',encoding='utf-8').write("\n".join(log))
print("changed:",len(log))
