import json,struct,os,sys
root=r"E:\pifu\pifu-mod\src\main\resources"
def png_size(p):
    with open(p,'rb') as f:
        f.read(8); f.read(4); f.read(4)
        w,h=struct.unpack('>II', f.read(8))
    return w,h
bad=[]; anim=0
for dp,_,fs in os.walk(root):
    for fn in fs:
        if not fn.endswith('.png.mcmeta'): continue
        mc=os.path.join(dp,fn); png=mc[:-7]
        if not os.path.exists(png): 
            bad.append((mc,'missing png')); continue
        try:
            meta=json.load(open(mc,encoding='utf-8'))
        except Exception as e:
            bad.append((mc,'bad json %s'%e)); continue
        a=meta.get('animation')
        if a is None: continue
        anim+=1
        w,h=png_size(png)
        if isinstance(a,dict):
            fw=a.get('width'); fh=a.get('height'); frames=a.get('frames')
            if fw and fh: continue
            if fps:=None: pass
        if h % w != 0:
            bad.append((os.path.relpath(png,root), '%dx%d  h%%w=%d  frames=%.3f'%(w,h,h%w,h/w)))
print('animated mcmeta:',anim)
print('BROKEN aspect:',len(bad))
for b in sorted(bad): print(' ',b[1],' ',b[0])
