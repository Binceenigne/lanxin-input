#!/usr/bin/env python3
"""Small explicit Gradle distribution bootstrap, NOT the upstream gradle-wrapper.jar.
Downloads the official version's SHA256 over HTTPS and verifies the ZIP before running.
Use an installed `gradle` instead when offline. Java 17+ is required.
"""
from pathlib import Path
import urllib.request, zipfile, hashlib, subprocess, sys, os, shutil
ROOT=Path(__file__).resolve().parents[1]
VERSION='8.11.1'
def main():
    existing=shutil.which('gradle')
    if existing:
        version=subprocess.run([existing,'--version'],cwd=ROOT,text=True,capture_output=True)
        if f'Gradle {VERSION}' in version.stdout:
            return subprocess.call([existing,*sys.argv[1:]],cwd=ROOT)
        print(f'Ignoring installed Gradle: build is pinned to {VERSION}',file=sys.stderr)
    cache=ROOT/'.cache'; cache.mkdir(exist_ok=True)
    dist=cache/f'gradle-{VERSION}'
    exe=dist/'bin'/('gradle.bat' if os.name=='nt' else 'gradle')
    if not exe.exists():
        url=f'https://services.gradle.org/distributions/gradle-{VERSION}-bin.zip'
        with urllib.request.urlopen(url+'.sha256',timeout=60) as r: expected=r.read(256).decode().strip().split()[0]
        if len(expected)!=64 or any(x not in '0123456789abcdef' for x in expected): raise ValueError('Invalid official checksum')
        archive=cache/'gradle.zip'; temporary=cache/'gradle.zip.part'
        with urllib.request.urlopen(url,timeout=120) as r, temporary.open('wb') as f: shutil.copyfileobj(r,f)
        if hashlib.sha256(temporary.read_bytes()).hexdigest()!=expected: temporary.unlink(); raise ValueError('Gradle checksum mismatch')
        temporary.replace(archive)
        with zipfile.ZipFile(archive) as z:
            for info in z.infolist():
                target=(cache/info.filename).resolve()
                if not target.is_relative_to(cache.resolve()): raise ValueError('Unsafe distribution archive')
            z.extractall(cache)
        if os.name!='nt': exe.chmod(0o755)
    return subprocess.call([str(exe),*sys.argv[1:]],cwd=ROOT)
if __name__=='__main__':
    try: sys.exit(main())
    except Exception as e: print('Gradle bootstrap failed:',e,file=sys.stderr); sys.exit(1)
