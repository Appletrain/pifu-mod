import json,os,shutil,zipfile
R=r"E:\pifu\pifu-mod\src\main\resources"
OUT=r"E:\桌面\大模型_逐个改"
if os.path.isdir(OUT): shutil.rmtree(OUT)
def load(p):
    with open(p,encoding='utf-8') as f: return json.load(f)
def faces(els):
    return sum(len(e.get('faces') or {}) for e in (els or []))
def texfile(ref):
    if not ref: return None
    if ':' in ref: ns,path=ref.split(':',1)
    else: ns,path='minecraft',ref
    cands=[]
    # full path already
    if path.startswith('textures/'):
        cands.append(os.path.join(R,'assets',ns,path+'.png'))
    else:
        cands.append(os.path.join(R,'assets',ns,'textures',path+'.png'))
    # p1 moved
    if path.startswith('item/skins/'):
        cands.append(os.path.join(R,'assets',ns,'textures',path.replace('item/skins/','pifu3d/skins/')+'.png'))
        cands.append(os.path.join(R,'assets','pifu','textures','bedrock',path.replace('item/skins/','')+'.png'))
    for c in cands:
        if os.path.exists(c): return c
    return None
JOBS=[
 ("帽子",[("pifu_feibi_jiubi","非比就比"),("crimson_moon_semblance","赤月之形"),("ring_of_the_end","终末之环"),("pifu_amiya_spin","旋转阿米娅"),("pifu_fish_moe","鱼生萌萌香"),("galaxy_spark","银河火花"),("war_god_blade","战神之刃"),("zhensha_talisman","镇煞符")],"hat"),
 ("背饰",[("crimson_moon_semblance","赤月之形"),("ring_of_the_end","终末之环"),("war_god_blade","战神之刃"),("staff_of_homa","护摩之杖")],"back"),
 ("武器",[("pifu_obsidian_dagger","黑曜石匕首","knife"),("pifu_black_rakshasa","黑罗刹","knife"),("pifu_meowmere","喵喵剑","knife"),("pifu_marlin_rifle","马林杠杆步枪","revolver"),("pifu_cherry_bomb","樱桃炸弹","grenade"),("pifu_medical_blade","医疗之刃","knife"),("pifu_ghost_sword","幽灵剑","knife"),("pifu_flame_trident","烈焰三叉戟","bat"),("pifu_fire_charge","烈焰弹","grenade"),("pifu_lightning_rod","避雷针","bat"),("pifu_phantom_scythe","幽灵镰刀","bat"),("pifu_trick","戏法","knife"),("pifu_phantom_spear","幽灵长矛","bat"),("pifu_clover","三叶草","revolver"),("pifu_peashooter","豌豆射手","revolver")],None),
]
report=[]
for grp,items,kind0 in JOBS:
    d=os.path.join(OUT,grp); os.makedirs(os.path.join(d,'textures'),exist_ok=True)
    for it in items:
        if grp=='武器':
            mid,name,kind=it
            model=os.path.join(R,'assets','starrailexpress','models','item','skins',kind,mid+'.json')
            geo=os.path.join(R,'assets','pifu','geometry',kind,mid+'.json')
        else:
            mid,name=it; kind=kind0
            if kind=='hat':
                model=os.path.join(R,'assets','hats','models','item',mid+'.json')
            else:
                model=os.path.join(R,'assets','hats','models','item','skins','back',mid+'.json')
            geo=os.path.join(R,'assets','pifu','geometry',kind,mid+'.json')
        if not os.path.exists(model):
            report.append("%s/%s  MISSING %s"%(grp,mid,model)); continue
        m=load(model)
        els=list(m.get('elements') or [])
        gfaces=0; basefaces=faces(els)
        if os.path.exists(geo):
            g=load(geo); gels=list(g.get('elements') or []); gfaces=faces(gels); els=els+gels
            tex=dict(m.get('textures') or {})
            for k,v in (g.get('textures') or {}).items(): tex.setdefault(k,v)
        else:
            tex=dict(m.get('textures') or {})
        # 拷贴图并改成相对路径
        newtex={}
        used=set()
        for k,v in tex.items():
            p=texfile(v)
            if not p: newtex[k]=v; continue
            fn=os.path.basename(p)
            tgt=os.path.join(d,'textures',fn)
            if not os.path.exists(tgt): shutil.copy2(p,tgt)
            newtex[k]='textures/'+fn
        m['textures']=newtex
        m['elements']=els
        m.pop('groups',None) if False else None
        outp=os.path.join(d,"%s_%s.json"%(name,mid))
        with open(outp,'w',encoding='utf-8') as f: json.dump(m,f,ensure_ascii=False,indent=1)
        report.append("%-4s %-22s %-22s base=%5d geo=%5d total=%5d  %s"%(grp,name,mid,basefaces,gfaces,basefaces+gfaces,os.path.basename(outp)))
open(os.path.join(OUT,'清单.txt'),'w',encoding='utf-8').write("\n".join(report))
# zip
zp=os.path.join(r"E:\桌面",'大模型_逐个改.zip')
if os.path.exists(zp): os.remove(zp)
with zipfile.ZipFile(zp,'w',zipfile.ZIP_DEFLATED) as z:
    for root,_,fs in os.walk(OUT):
        for f in fs:
            p=os.path.join(root,f)
            z.write(p,os.path.relpath(p,OUT))
print("done files=%d zip=%d"%(len(report),os.path.getsize(zp)))
