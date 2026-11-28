import json,os,struct
R=r"E:\pifu\pifu-mod\src\main\resources"
def jload(p):
    with open(p,encoding='utf-8') as f: return json.load(f)
def faces(el_list):
    n=0
    for e in el_list or []:
        n+=len(e.get('faces') or {})
    return n
def png_px(p):
    try:
        with open(p,'rb') as f:
            f.read(8); f.read(4); f.read(4)
            w,h=struct.unpack('>II',f.read(8))
        return w*h,w,h
    except Exception: return 0,0,0
def texpx(ref):
    if not ref or ':' not in ref: return 0
    ns,path=ref.split(':',1)
    p=os.path.join(R,'assets',ns,'textures',path+'.png')
    return png_px(p)[0]
rows=[]
# hats + back
for kind,base in (('hat','assets\\hats\\models\\item'),('back','assets\\hats\\models\\item\\skins\\back')):
    d=os.path.join(R,base)
    if not os.path.isdir(d): continue
    for fn in os.listdir(d):
        if not fn.endswith('.json') or fn.endswith('_in_hand.json'): continue
        p=os.path.join(d,fn); mid=fn[:-5]
        try: m=jload(p)
        except Exception: continue
        f=faces(m.get('elements'))
        geo=os.path.join(R,'assets','pifu','geometry',kind,mid+'.json')
        gf=0
        if os.path.exists(geo):
            try: gf=faces(jload(geo).get('elements'))
            except Exception: gf=0
        tex=m.get('textures') or {}
        px=sum(texpx(v) for v in set(tex.values()))
        rows.append((kind,mid,f,gf,os.path.getsize(p)+(os.path.getsize(geo) if os.path.exists(geo) else 0),px))
# weapons
for kind in ('knife','revolver','bat','grenade'):
    d=os.path.join(R,'assets','starrailexpress','models','item','skins',kind)
    if not os.path.isdir(d): continue
    for fn in os.listdir(d):
        if not fn.endswith('.json') or fn.endswith('_in_hand.json'): continue
        p=os.path.join(d,fn); mid=fn[:-5]
        try: m=jload(p)
        except Exception: continue
        f=faces(m.get('elements'))
        geo=os.path.join(R,'assets','pifu','geometry',kind,mid+'.json')
        gf=0
        if os.path.exists(geo):
            try: gf=faces(jload(geo).get('elements'))
            except Exception: gf=0
        tex=m.get('textures') or {}
        px=sum(texpx(v) for v in set(tex.values()))
        rows.append((kind,mid,f,gf,os.path.getsize(p)+(os.path.getsize(geo) if os.path.exists(geo) else 0),px))
# bedrock rigs (cubes -> faces*6)
rigs=[]
gd=os.path.join(R,'assets','pifu','bedrock','geo')
if os.path.isdir(gd):
    for fn in os.listdir(gd):
        if not fn.endswith('.json'): continue
        try: g=jload(os.path.join(gd,fn))
        except Exception: continue
        cubes=0
        for geo in (g.get('minecraft:geometry') or []):
            for b in geo.get('bones',[]):
                for c in b.get('cubes',[]):
                    cubes+=1
        rigs.append((fn[:-5],cubes,cubes*6,os.path.getsize(os.path.join(gd,fn))))
rows.sort(key=lambda r:-(r[2]+r[3]))
rigs.sort(key=lambda r:-r[1])
out=[]
out.append("== TOP 25 帽子/背饰/武器（基座面数 + 几何面数）==")
for k,mid,f,gf,b,px in rows[:25]:
    out.append("%-9s %-34s base=%5d geo=%5d total=%5d json=%8d tex=%dpx"%(k,mid,f,gf,f+gf,b,px))
out.append("")
out.append("== 骨骼 rig（cubes）==")
for n,c,fc,by in rigs[:12]:
    out.append("%-34s cubes=%4d faces=%5d bytes=%7d"%(n,c,fc,by))
tot=sum(r[2]+r[3] for r in rows)
out.append("")
out.append("models=%d  total_faces=%d  >1000=%d  >3000=%d"%(len(rows),tot,sum(1 for r in rows if r[2]+r[3]>1000),sum(1 for r in rows if r[2]+r[3]>3000)))
txt="\n".join(out)
open(r"E:\桌面\大模型清单.txt","w",encoding="utf-8").write(txt)
print("written",len(txt))
