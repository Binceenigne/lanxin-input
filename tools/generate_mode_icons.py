"""Original input-mode SVGs and matching native VectorDrawables. No runtime SVG engine."""
from pathlib import Path
ROOT=Path(__file__).resolve().parents[1]
def rect(x,y,w,h,r=1.2):
    return f'M{x+r} {y}H{x+w-r}Q{x+w} {y} {x+w} {y+r}V{y+h-r}Q{x+w} {y+h} {x+w-r} {y+h}H{x+r}Q{x} {y+h} {x} {y+h-r}V{y+r}Q{x} {y} {x+r} {y}Z'
frame=rect(5,8,38,30,5)
nine=[frame]+[rect(x,y,5,4,1) for y in (14,21,28) for x in (13,21.5,30)]
qwerty=[frame]+[f'M{x} {y}h2' for y,start,count in ((15,11,7),(21,13,6),(27,15,5)) for x in range(start,start+count*4,4)]+['M18 33h12']
english=[frame,'M21 15H14V29H21M14 22h6M26 29V15L34 29V15','M18 34h12']
# Handwriting canvases use a geometric nib and a small writing trace; half includes a keyboard strip.
pen='M17 28l2-6L30 11q1-1 2 0l3 3q1 1 0 2L24 27l-7 1ZM27 14l6 6M19 22l5 5'
full=[rect(7,4,34,38,5),pen,'M15 34q3-3 6 0t7 0']
half=[rect(7,4,34,38,5),pen,'M8 31h32','M13 36h2m4 0h2m4 0h2m4 0h2']
assets=ROOT/'app/src/main/assets/mode-icons';assets.mkdir(exist_ok=True)
res=ROOT/'app/src/main/res/drawable'
for name,paths in {'pinyin_9':nine,'pinyin_26':qwerty,'english_26':english,'ink_half':half,'ink_full':full}.items():
    svg='<svg xmlns="http://www.w3.org/2000/svg" width="48" height="48" viewBox="0 0 48 48" fill="none" stroke="currentColor" stroke-width="1.8" stroke-linecap="round" stroke-linejoin="round">\n'+''.join(f'  <path d="{p}"/>\n' for p in paths)+'</svg>\n'
    (assets/(name+'.svg')).write_text(svg,encoding='utf-8')
    xml='<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="48dp" android:height="48dp" android:viewportWidth="48" android:viewportHeight="48">\n'+''.join(f'  <path android:fillColor="@android:color/transparent" android:strokeColor="#FFFFFFFF" android:strokeWidth="1.8" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="{p}"/>\n' for p in paths)+'</vector>\n'
    (res/('mode_'+name+'.xml')).write_text(xml,encoding='utf-8')
