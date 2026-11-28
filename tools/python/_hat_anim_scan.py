import json,os,struct
R=r"E:\pifu\pifu-mod\src\main\resources"
def png_size(p):
    with open(p,'rb') as f:
        f.read(8);f.read(4);f.read(4);w,h=struct.unpack('>II',f.read(8))
    return w,h
rows=[]
for root,_,fs in os.walk(os.path.join(R,'assets','hats','textures')):
    for f in fs:
        if not f.endswith('.png'): continue
        p=os.path.join(root,f)
        if not os.path.exists(p+'.mcmeta'): continue
        try: meta=json.load(open(p+'.mcmeta',encoding='utf-8'))
        except Exception as e:
            rows.append((f,0,0,'BADMETA')); continue
        anim=meta.get('animation') or {}
        w,h=png_size(p)
        fw=anim.get('width',w); fh=anim.get('height',fw)
        N=h//fh if fh else 0
        frames=anim.get('frames')
        played=len(frames) if isinstance(frames,list) and frames else N
        rows.append((os.path.relpath(p,R),w,h,N,played,anim.get('frametime',1),bool(frames),fw,fh))
out=[]
for r in sorted(rows,key=lambda x:-(x[4] or 0)):
    out.append("%-58s %4dx%-5d strip=%-3s played=%-3s ft=%-3s explicit=%-5s frame=%dx%d"%r)
open(r"E:\pifu\临时\_hat_anim_scan.txt",'w',encoding='utf-8').write("\n".join(out))
print("animated hat textures:",len(rows)," >10 frames:",sum(1 for r in rows if (r[4] or 0)>10))
