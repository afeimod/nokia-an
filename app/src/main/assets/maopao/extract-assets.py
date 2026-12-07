#!/usr/bin/env python3
"""Extract isolated Maopao artwork from user reference images; requires Pillow.
No complete screenshot is used as a rendered UI. Coordinates refer to source pixels.
"""
from pathlib import Path
from PIL import Image, ImageDraw
import json
import math

HERE = Path(__file__).resolve().parent
OBJECTS = Path('/root/projects/.dsh/attachments/v1/objects')
SOURCES = {
 'home': '82/82706a3a7c3659102314df341b76971549f7fe5301de8981437ea1933f3d4ef4',
 'placeholder': '60/6058968647b3af161f3b2833b42523de441234d5d151e78375b90e14fcf391e7',
 'tabs': '5e/5e6dab6104cdc2eac6b36bcbb5bdf21fb0894d41491f31d722c8adf1e67b0df9',
 'download': '33/3313045529525eccfe73a79191f3dacb2faf3bd0fd4304264a388011ec7469c2',
 'splash': '2b/2b3dcf3bc5ad759e0064c17be6d00faa3d96faa68bc4c367a420999d7a4df583',
}
images = {key: Image.open(OBJECTS / path).convert('RGBA') for key,path in SOURCES.items()}
records = []

def extract(name, source, rect, matte=None):
    image = images[source].crop(rect)
    if matte:
        # Remove only connected exterior pixels near the known local background.
        # Prevents holes in blue interiors of actual rounded-square game art.
        pixels=image.load(); w,h=image.size
        todo=[(x,0) for x in range(w)]+[(x,h-1) for x in range(w)]+[(0,y) for y in range(h)]+[(w-1,y) for y in range(h)]
        seen=set()
        while todo:
            x,y=todo.pop()
            if (x,y) in seen or x<0 or y<0 or x>=w or y>=h: continue
            seen.add((x,y))
            color=pixels[x,y]
            if matte=='black': match=max(color[:3])<35
            elif matte=='white': match=min(color[:3])>235
            elif matte=='blue':
                # Home blue is almost constant (35,73,110) despite JPEG ringing.
                match=math.dist(color[:3],(35,73,110))<26
            elif matte=='qq':
                # The selected QQ sits on the panel's varying blue gradient.
                match=color[2]>color[0]*1.35 and color[1]>color[0]*1.2 and color[0]<110 and color[2]<170
            else: match=False
            if match:
                pixels[x,y]=(0,0,0,0)
                todo.extend(((x-1,y),(x+1,y),(x,y-1),(x,y+1)))
    image.save(HERE/(name+'.png'))
    records.append({'file':name+'.png','source':source,'rect':rect,'matte':matte,'size':image.size})
    return image

# Nine original, loaded home icons, without their captions.
extract('appbox','home',(62,142,211,281),'blue')
extract('pvz','home',(262,142,408,281),'blue')
extract('kart','home',(460,142,609,281),'blue')
extract('netgame','home',(57,379,203,518),'blue')
extract('qq','home',(273,387,406,518),'qq')
extract('gamepad','home',(461,384,607,516),'blue')
extract('book','home',(61,620,207,754),'blue')
extract('hunt','home',(261,620,407,754),'blue')
extract('landlord','home',(460,620,610,754),'blue')
extract('package','placeholder',(59,160,226,311),'blue')
extract('music','placeholder',(296,161,455,310),'blue')
extract('gamepad-alt','placeholder',(296,444,457,583),'qq')
extract('downloads','placeholder',(531,716,694,868),'blue')
extract('list-package','tabs',(28,235,157,313))
extract('download-package','download',(18,348,156,489))
star=extract('tab-star','tabs',(60,88,121,144))
# The original star sits on white/cyan tab chrome, not a black background.
# Keep only its warm yellow/gold pixels and their antialiasing.
for y in range(star.height):
 for x in range(star.width):
  r,g,b,a=star.getpixel((x,y))
  warm=min(r-b,g-b)
  opacity=max(0,min(255,round((warm-10)*255/22))) if r>100 else 0
  star.putpixel((x,y),(r,g,b,opacity))
star.save(HERE/'tab-star.png');records[-1]['matte']='warm yellow/gold glyph alpha removes white/cyan tab panel'
extract('tab-new','tabs',(251,91,315,144),'black')
extract('tab-category','tabs',(446,88,512,145),'black')
extract('tab-mine','tabs',(639,88,708,145),'black')
extract('clock','placeholder',(289,1006,361,1079),'black')
extract('logo','splash',(232,160,498,321),'black')
extract('splash-mark','splash',(232,160,498,424),'black')
extract('header-logo','placeholder',(0,0,88,74),'black')
# Original pixel lettering; alpha follows brightness to remove the blue/black gradient.
title=images['placeholder'].crop((89,5,505,64))
for y in range(title.height):
 for x in range(title.width):
  r,g,b,a=title.getpixel((x,y))
  opacity=max(0,min(255,round((min(r,g,b)-30)*255/170)))
  title.putpixel((x,y),(255,255,255,opacity))
title.save(HERE/'title.png'); records.append({'file':'title.png','source':'placeholder','rect':(89,5,505,64),'matte':'white glyph brightness','size':title.size})

# Original selection rim plus original diagonal glass label panel, with dynamic text.
selection=images['placeholder'].crop((273,418,479,662))
p=selection.load();w,h=selection.size
for y in range(h):
 for x in range(w):
  if 14<x<w-15 and 14<y<h-15: p[x,y]=(0,0,0,0)
# Loaded-home panel has a short QQ label, leaving clean original glass on both sides.
# Keep its measured sloped upper edge. Replace only lettering, using clean same-row
# pixels to the right; the panel is flat within each row apart from JPEG ringing.
glass=images['home'].crop((257,515,408,558));gp=glass.load()
for y in range(glass.height):
 for x in range(glass.width):
  r,g,b,a=gp[x,y]
  # Original blue body is dark; glass starts at a visibly lighter diagonal edge.
  if r<55 or g<88:
   gp[x,y]=(0,0,0,0)
  elif 57<=x<=100 and y>=10:
   # Interpolate between unlettered neighbors to retain the slight horizontal tint.
   left=images['home'].getpixel((307,515+y))
   right=images['home'].getpixel((365,515+y))
   if left[0]<55 or left[1]<88:left=right
   t=(x-50)/58
   gp[x,y]=tuple(round(left[c]*(1-t)+right[c]*t) for c in range(3))+(255,)
# The inner panel spans x15..190,y15..229 in the larger placeholder reference.
glass=glass.resize((176,52),Image.Resampling.LANCZOS)
selection.alpha_composite(glass,(15,177))
selection.save(HERE/'selection.png');records.append({'file':'selection.png','source':'placeholder','rect':(273,418,479,662),'matte':'transparent body, original home diagonal glass without QQ lettering','glass_source':'home','glass_rect':(257,515,408,558),'size':selection.size})
# Original tab chrome with the star/word removed; the glyph and label remain separate UI parts.
tab=images['tabs'].crop((16,82,160,214));p=tab.load();w,h=tab.size
for y in range(h):
 for x in range(w):
  if 10<x<w-11 and 7<y<109:
   # Restore the original light-to-blue panel sampled from its clean left strip.
   p[x,y]=p[20,y]
tab.save(HERE/'tab-active.png');records.append({'file':'tab-active.png','source':'tabs','rect':(16,82,160,214),'matte':'clean interior sampled from original left strip','size':tab.size})
# Frame has transparent center; the eight rows are drawn individually by the View.
frame=images['tabs'].crop((0,214,736,999));p=frame.load();w,h=frame.size
for y in range(h):
 for x in range(w):
  if 13<x<w-15 and 13<y<h-15:p[x,y]=(0,0,0,0)
# Every interior side row uses the clean first-row edge. This also removes
# residual gold seams above/below the selected second row while retaining corners.
for y in range(14,h-15):
 for x in range(w):
  if x<=13 or x>=w-15:p[x,y]=p[x,50]
frame.save(HERE/'list-frame.png');records.append({'file':'list-frame.png','source':'tabs','rect':(0,214,736,999),'matte':'transparent center, all interior sides repeat clean first-row edge at source y264','size':frame.size})
row=images['download'].crop((0,227,736,323));p=row.load();w,h=row.size
for y in range(h):
 for x in range(15,720):p[x,y]=p[700,y]
row.save(HERE/'row-active.png');records.append({'file':'row-active.png','source':'download','rect':(0,227,736,323),'matte':'remove label and button with same-row clean sample','size':row.size})
extract('scroll-up','tabs',(753,232,793,271),'black')
extract('scroll-down','tabs',(753,944,793,983),'black')
extract('plus','download',(16,529,73,588))
extract('minus','download',(16,245,73,301))
extract('play','download',(649,359,718,427))
extract('close','download',(108,455,156,505))
extract('download-badge','home',(365,207,408,249))
# App menu image: original blue bubble m and orange outline, padded to a square.
logo=Image.open(HERE/'logo.png').convert('RGBA')
app=Image.new('RGBA',(96,96),(0,0,0,0));logo.thumbnail((92,92),Image.Resampling.LANCZOS)
app.alpha_composite(logo,((96-logo.width)//2,(96-logo.height)//2))
app.save(HERE.parent/'icons/maopao.png')
(HERE/'crops.json').write_text(json.dumps({'sources':SOURCES,'assets':records},ensure_ascii=False,indent=2)+'\n')
print('Extracted',len(records),'isolated original screenshot assets and original-logo menu icon')
