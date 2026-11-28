import os,glob
from PIL import Image
bak=r"E:\pifu\备份\pifu_贴图优化_20261126"
cands=glob.glob(os.path.join(bak,'**','pifu_amiya_spin.png'),recursive=True)
print('backup candidates:',cands)
src=cands[0]
dst=r"E:\pifu\pifu-mod\src\main\resources\assets\hats\textures\item\hats\pifu_amiya_spin.png"
im=Image.open(src).convert('RGBA')
print('orig',im.size)
out=im.resize((48,720),Image.LANCZOS)
out.save(dst)
print('saved',out.size,os.path.getsize(dst))
