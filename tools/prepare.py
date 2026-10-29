#!/usr/bin/env python3
"""Fetch pinned Rime sources and a slim Frost dictionary. Python 3.10+, stdlib only.
No unsigned executable is run by this script. Extracted archive paths are confined.
The ZIP deliverable does NOT contain these third-party archives: network required.
"""
from pathlib import Path, PurePosixPath
import argparse, hashlib, json, shutil, tarfile, tempfile, urllib.request, sys
from fetch_verified import download as fetch_verified
ROOT=Path(__file__).resolve().parents[1]
def sha(path):
    h=hashlib.sha256()
    with path.open('rb') as f:
        for b in iter(lambda:f.read(1024*1024),b''): h.update(b)
    return h.hexdigest()
def download(url,dest,digest):
    return fetch_verified(url,dest,digest)
def relative(member):
    p=PurePosixPath(member)
    if p.is_absolute() or '..' in p.parts: raise ValueError('Unsafe archive path')
    parts=p.parts[1:]
    if any(':' in x or '\\' in x for x in parts): raise ValueError('Unsafe archive path')
    return Path(*parts) if parts else None

def extract(archive,dest):
    tmp=Path(tempfile.mkdtemp(prefix=dest.name+'-',dir=dest.parent))
    try:
        with tarfile.open(archive) as tar:
            total=0
            for m in tar.getmembers():
                rel=relative(m.name)
                if rel is None: continue
                target=tmp/rel
                if m.isdir(): target.mkdir(parents=True,exist_ok=True)
                elif m.isfile():
                    total+=m.size
                    if total>2*1024**3: raise ValueError('Archive unpacked size limit')
                    target.parent.mkdir(parents=True,exist_ok=True)
                    src=tar.extractfile(m)
                    if src is None: raise ValueError('Missing archive entry')
                    with src, target.open('wb') as out: shutil.copyfileobj(src,out)
                    if m.mode&0o111: target.chmod(0o755)
                elif m.issym() or m.islnk():
                    # Resolve only archive-contained links, materialize as regular files.
                    import posixpath
                    link=posixpath.normpath(posixpath.join(posixpath.dirname(m.name),m.linkname)) if m.issym() else m.linkname
                    relative(link)
                    try: linked=tar.getmember(link)
                    except KeyError: continue  # optional packaging symlinks, never used as code
                    if linked.isfile():
                        target.parent.mkdir(parents=True,exist_ok=True)
                        source=tar.extractfile(linked)
                        if source:
                            with source, target.open('wb') as out: shutil.copyfileobj(source,out)
        if dest.exists(): shutil.rmtree(dest)
        tmp.rename(dest)
    except BaseException:
        shutil.rmtree(tmp,ignore_errors=True); raise

def main():
    ap=argparse.ArgumentParser(); ap.add_argument('--offline',action='store_true'); ap.add_argument('--include-models',action='store_true',help='Cache/extract large fixture models; APK still omits them'); args=ap.parse_args()
    lock=json.loads((ROOT/'third_party/dependencies.lock.json').read_text(encoding='utf-8'))
    archives=ROOT/'third_party/archives'; src=ROOT/'third_party/src'
    archives.mkdir(parents=True,exist_ok=True); src.mkdir(parents=True,exist_ok=True)
    for d in lock['archives']:
        installed=src/d['name']; marker=installed/'.modular-source-sha256'
        if marker.exists() and marker.read_text().strip()==d['sha256']:
            print('cached',d['name']); continue
        ext='.tar.xz' if d['url'].endswith('.xz') else '.tar.gz'
        path=archives/(d['name']+'-'+d['revision']+ext)
        if args.offline:
            if not path.exists() or sha(path)!=d['sha256']: raise RuntimeError('Verified archive not cached: '+path.name)
        else:
            print('fetch',d['name'],flush=True); download(d['url'],path,d['sha256'])
        extract(path,installed); marker.write_text(d['sha256'])
    assets=ROOT/'app/src/main/assets'; rime=assets/'rime'; (rime/'cn_dicts').mkdir(parents=True,exist_ok=True)
    copied={}
    # Preserve Frost vocabulary; Octagram only scores its local sentence search.
    for name in ['8105','base','ext','others']:
        source=src/'frost/cn_dicts'/f'{name}.dict.yaml'
        if not source.is_file(): raise RuntimeError('Pinned dictionary layout changed: '+str(source))
        dest=rime/'cn_dicts'/source.name; shutil.copyfile(source,dest); copied['cn_dicts/'+source.name]=sha(dest)
    # Same pinned dictionary evidence, used only to validate an AI spelling result.
    readings={}
    for path in sorted((rime/'cn_dicts').glob('*.dict.yaml')):
        for line in path.read_text(encoding='utf-8').splitlines():
            fields=line.split('\t')
            if len(fields)>=2 and len(fields[0])==1 and fields[1].isascii() and fields[1].isalpha():
                readings.setdefault(fields[0],set()).add(fields[1].lower())
    reading_file=rime/'han_readings.tsv'
    reading_file.write_text(''.join(char+'\t'+','.join(sorted(values))+'\n' for char,values in sorted(readings.items())),encoding='utf-8')
    copied[reading_file.name]=sha(reading_file)
    license_dir=assets/'licenses'; license_dir.mkdir(exist_ok=True)
    for d in lock['archives']:
        for name in ['LICENSE','LICENSE.txt','LICENSE.md','COPYING','COPYING.txt','COPYING.md','LICENSE_1_0.txt']:
            p=src/d['name']/name
            if p.is_file(): shutil.copyfile(p,license_dir/(d['name']+'-'+name))
    grammar=json.loads((ROOT/'third_party/grammar.lock.json').read_text(encoding='utf-8'))['model']
    model=archives/grammar['file']
    if args.include_models:
        fetch_verified(grammar['url'],model,grammar['sha256'],size=grammar['bytes'],offline=args.offline)
        shutil.copyfile(model,rime/grammar['file'])
    copied[grammar['file']]=grammar['sha256']
    for name in ['Wanxiang-CC-BY-4.0.txt','Wanxiang-NOTICE.txt']:
        shutil.copyfile(ROOT/'third_party/licenses'/name,license_dir/name)
    (rime/'PACK.json').write_text(json.dumps({'version':2,'dictionary':'rime-frost','revision':'96278d8','license':'GPL-3.0','grammar':grammar,'files':copied},ensure_ascii=False,indent=2),encoding='utf-8')
    shutil.copyfile(ROOT/'third_party/resource-downloads.lock.json',assets/'resource-downloads.json')
    print('Sources and dictionary ready. No Android build has been run by prepare.py.')
if __name__=='__main__':
    try: main()
    except Exception as e: print('ERROR:',e,file=sys.stderr); sys.exit(1)
