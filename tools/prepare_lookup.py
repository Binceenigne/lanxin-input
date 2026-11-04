"""Generate bundled lookup data and pick official Lucide vector resources.

Maintainers may create/update the lock explicitly with --lock. Normal builds only
read bundled outputs; regeneration verifies every downloaded byte against the lock.
Build-only dependency: pypinyin==0.54.0 (MIT), never installed on the phone.
"""
from pathlib import Path
import base64, hashlib, io, json, re, sys, tarfile, urllib.request
import xml.etree.ElementTree as ET
import importlib.metadata
from fetch_verified import download

ROOT=Path(__file__).resolve().parents[1]
CACHE=ROOT/'third_party/archives/lookup'
LOCK=ROOT/'third_party/lookup.lock.json'
updating='--lock' in sys.argv
icons_only='--icons-only' in sys.argv
lock={} if updating else json.loads(LOCK.read_text())
def fetch(name,url):
    CACHE.mkdir(parents=True,exist_ok=True)
    dest=CACHE/name
    if not updating:
        assert lock[name]['url']==url, 'Source differs from lock: '+name
        download(url,dest,lock[name]['sha256'])
    elif not dest.exists():
        req=urllib.request.Request(url,headers={'User-Agent':'Jiayu-build'})
        dest.write_bytes(urllib.request.urlopen(req,timeout=90).read())
    data=dest.read_bytes();digest=hashlib.sha256(data).hexdigest()
    if updating: lock[name]={'url':url,'sha256':digest}
    else:
        assert lock[name]['url']==url and lock[name]['sha256']==digest, 'Checksum mismatch: '+name
    return data

# Immutable release, npm's published integrity checked before extracting icons.
meta=json.loads(fetch('lucide-metadata.json','https://registry.npmjs.org/lucide-static/0.468.0'))
archive=fetch('lucide-static.tgz',meta['dist']['tarball'])
assert 'sha512-'+base64.b64encode(hashlib.sha512(archive).digest()).decode()==meta['dist']['integrity']
aliases={'menu':'grid-2x2','clipboard':'scissors','emoji':'smile','edit':'text-cursor','voice':'mic','space':'space','hide':'chevron-down','backspace':'delete','ime':'globe','language':'languages','layout':'keyboard','left':'chevron-left','right':'chevron-right','up':'chevron-up','down':'chevron-down','enter':'corner-down-left','settings':'settings','ink':'pencil','private':'shield','ai':'sparkles','theme':'palette','phrases':'messages-square','resize':'move','haptics':'vibrate','toolbar':'list-filter','night':'moon','return':'undo-2','lock':'lock','search':'search','plus':'plus','check':'check','shift':'arrow-big-up','copy':'copy','paste':'clipboard-paste','cut':'scissors','select_all':'text-select','clear':'x'}
aliases['menu']='layout-grid'
aliases['clipboard']='clipboard-list'
aliases['edit']='text-cursor-input'
aliases.update({'agent':'bot-message-square','quick_write':'pencil','quick_translate':'languages'})
aliases.update({'close_associations':'circle-x','collapse_preedit':'circle-minus','english_word':'book-a','ai_mode':'wand-sparkles','pencil':'pencil'})
aliases.update({'bottom_adjust':'list-filter','reply':'messages-square','write':'pencil','proofread':'wand-sparkles','translate':'languages','stop':'circle-x','demo_touch':'pointer'})
license_dir=ROOT/'app/src/main/assets/licenses';license_dir.mkdir(exist_ok=True)
drawable_dir=ROOT/'app/src/main/res/drawable'
originals=ROOT/'app/src/main/assets/icons';originals.mkdir(exist_ok=True)
pack_path=originals/'PACK.json'
previous_pack=json.loads(pack_path.read_text(encoding='utf-8')) if pack_path.is_file() else {}
previous_icons=previous_pack.get('icons',{}) if previous_pack.get('version')=='0.468.0' else {}
from xml.sax.saxutils import escape
with tarfile.open(fileobj=io.BytesIO(archive),mode='r:gz') as tar:
    # Keep verified legacy originals in the manifest even when an alias was renamed.
    for name,digest in previous_icons.items():
        original=tar.extractfile('package/icons/'+name+'.svg').read()
        assert hashlib.sha256(original).hexdigest()==digest
        assert originals.joinpath(name+'.svg').read_bytes()==original
    lic=next(n for n in tar.getnames() if n.endswith('/LICENSE'))
    license_dir.joinpath('Lucide.txt').write_bytes(tar.extractfile(lic).read())
    paths={}
    for alias,name in aliases.items():
        original=tar.extractfile('package/icons/'+name+'.svg').read()
        originals.joinpath(name+'.svg').write_bytes(original)
        svg=ET.fromstring(original)
        out=[]
        for e in svg:
            tag=e.tag.split('}')[-1];a=e.attrib
            if tag=='path': out.append(a['d'])
            elif tag=='circle':
                x=float(a['cx']);y=float(a['cy']);r=float(a['r']);out.append(f'M{x-r},{y}a{r},{r} 0 1,0 {2*r},0a{r},{r} 0 1,0 {-2*r},0')
            elif tag=='rect':
                x=float(a['x']);y=float(a['y']);w=float(a['width']);h=float(a['height']);r=float(a.get('rx',0));out.append(f'M{x+r},{y}h{w-2*r}q{r},0 {r},{r}v{h-2*r}q0,{r} {-r},{r}h{-w+2*r}q{-r},0 {-r},{-r}v{-h+2*r}q0,{-r} {r},{-r}z')
            elif tag=='line': out.append(f'M{a["x1"]},{a["y1"]}L{a["x2"]},{a["y2"]}')
            elif tag in ('polyline','polygon'): out.append('M'+a['points']+('z' if tag=='polygon' else ''))
            else: raise ValueError(tag)
        # Keep each SVG element as its own VectorDrawable path. Android renders
        # the official geometry; no hand-drawn runtime shapes or concatenation.
        vector='<vector xmlns:android="http://schemas.android.com/apk/res/android" android:width="24dp" android:height="24dp" android:viewportWidth="24" android:viewportHeight="24">\n'
        vector+=''.join('    <path android:fillColor="@android:color/transparent" android:strokeColor="#FF000000" android:strokeWidth="2" android:strokeLineCap="round" android:strokeLineJoin="round" android:pathData="'+escape(part, {'"':'&quot;'})+'"/>\n' for part in out)
        vector+='</vector>\n'
        resource='lucide_'+name.replace('-','_')
        drawable_dir.joinpath(resource+'.xml').write_text(vector,encoding='utf-8')
        paths[alias]=resource
icons=dict(previous_icons)
icons.update({name:hashlib.sha256(originals.joinpath(name+'.svg').read_bytes()).hexdigest() for name in sorted(set(aliases.values()))})
pack_path.write_text(json.dumps({'library':'lucide-static','version':'0.468.0','license':'ISC / MIT','source':meta['dist']['tarball'],'icons':icons},indent=2)+'\n',encoding='utf-8')
data=',\n'.join('        '+json.dumps(k)+ ' to R.drawable.'+v for k,v in paths.items())
code='''package me.djyx.modularime.ui
import android.content.Context
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.drawable.Drawable
import android.util.LongSparseArray
import me.djyx.modularime.R
import kotlin.math.roundToInt

/** Official Lucide resources, rendered by Android VectorDrawable. No hand-drawn icons.
 * Original SVGs, source hashes and ISC/MIT notices are bundled for inspection. */
object LucideIcons {
    private val resources=mapOf(
DATA
    )
    private val cache=LongSparseArray<Drawable>()
    fun drawable(context:Context,id:String,color:Int,size:Int):Drawable = context.getDrawable(resources[id]?:resources.getValue("settings"))!!.mutate().apply {setTint(color);setBounds(0,0,size,size)}
    fun draw(context:Context,c:Canvas,p:Paint,id:String,x:Float,y:Float,size:Float) {
        val res=resources[id]?:resources.getValue("settings")
        val key=(res.toLong() shl 32) or (p.color.toLong() and 0xffffffffL)
        val icon=cache[key]?:context.getDrawable(res)!!.mutate().also {it.setTint(p.color);cache.put(key,it)}
        icon.setBounds((x-size/2).roundToInt(),(y-size/2).roundToInt(),(x+size/2).roundToInt(),(y+size/2).roundToInt())
        icon.draw(c)
    }
}
'''.replace('DATA',data)
ROOT.joinpath('app/src/main/java/me/djyx/modularime/ui/LucideIcons.kt').write_text(code,encoding='utf-8')
if icons_only:
    print(json.dumps({'lucide_icons':len(paths),'lookup_data_unchanged':True}))
    sys.exit(0)

from pypinyin import lazy_pinyin
entries={}
for locale in ('en','zh'):
    for folder in ('annotations','annotationsDerived'):
        xml=fetch(f'cldr-{folder}-{locale}.xml',f'https://raw.githubusercontent.com/unicode-org/cldr/release-47/common/{folder}/{locale}.xml')
        for a in ET.fromstring(xml).iter('annotation'):
            emoji=a.attrib['cp']
            if emoji.startswith('['): continue
            row=entries.setdefault(emoji,set())
            for term in (a.text or '').split('|'):
                term=term.strip().lower();row.add(term)
                if locale=='zh':row.add(''.join(lazy_pinyin(term)))
# User-facing synonyms complement CLDR's formal names. These are aliases, not sample results.
entries.setdefault('😊',set()).update(('smile','xiaolian','笑脸','微笑','weixiao'))
entries.setdefault('👍',set()).update(('zan','点赞','dianzan','thumbsup'))
assets=ROOT/'app/src/main/assets'
assets.joinpath('emoji.tsv').write_text('\n'.join(e+'\t'+'|'.join(sorted(t for t in terms if t)) for e,terms in entries.items())+'\n',encoding='utf-8')
license_dir.joinpath('Unicode-CLDR.txt').write_bytes(fetch('Unicode-LICENSE','https://raw.githubusercontent.com/unicode-org/cldr/release-47/LICENSE'))
# LibreOffice's SCOWL dictionary includes the complete redistribution notices.
revision='dictionaries-revision.txt'
if updating:
    info=json.loads(urllib.request.urlopen(urllib.request.Request('https://api.github.com/repos/LibreOffice/dictionaries/commits/master',headers={'User-Agent':'Jiayu-build'})).read())
    commit=info['sha'];lock['libreoffice_commit']=commit
else: commit=lock['libreoffice_commit']
base=f'https://raw.githubusercontent.com/LibreOffice/dictionaries/{commit}/en/'
dictionary=fetch('en_US.dic',base+'en_US.dic').decode('utf-8-sig')
words=sorted({line.split('/')[0].lower() for line in dictionary.splitlines()[1:] if re.fullmatch("[A-Za-z']{1,32}(?:/[A-Za-z]*)?",line) and not ('/' in line and '!' in line.split('/')[1])})
assets.joinpath('english.txt').write_text('\n'.join(words)+'\n',encoding='utf-8')
license_dir.joinpath('SCOWL.txt').write_bytes(fetch('SCOWL-README',base+'README_en_US.txt'))
if updating: LOCK.write_text(json.dumps(lock,indent=2)+'\n')
license_dir.joinpath('pypinyin.txt').write_text(importlib.metadata.distribution('pypinyin').read_text('licenses/LICENSE.txt'),encoding='utf-8')
notices=ROOT/'third_party/lookup-licenses';notices.mkdir(exist_ok=True)
for name in ('Lucide.txt','SCOWL.txt','Unicode-CLDR.txt','pypinyin.txt'):
    notices.joinpath(name).write_bytes(license_dir.joinpath(name).read_bytes())
assets.joinpath('lookup-pack.json').write_text(json.dumps({'version':1,'sources':'third_party/lookup.lock.json','englishWords':len(words),'emoji':len(entries),'files':{name:hashlib.sha256(assets.joinpath(name).read_bytes()).hexdigest() for name in ('english.txt','emoji.tsv')}},ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
print(json.dumps({'lucide_icons':len(paths),'emoji':len(entries),'english_words':len(words)},ensure_ascii=False))
