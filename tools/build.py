#!/usr/bin/env python3
from pathlib import Path
import os, subprocess, sys
ROOT=Path(__file__).resolve().parents[1]
if not (os.environ.get('ANDROID_HOME') or os.environ.get('ANDROID_SDK_ROOT') or (ROOT/'local.properties').exists()):
    sys.exit('Android SDK not configured. Open project in Android Studio or set ANDROID_HOME. See README.md.')
subprocess.run([sys.executable,str(ROOT/'tools/prepare.py')],cwd=ROOT,check=True)
subprocess.run([sys.executable,str(ROOT/'tools/prepare_speech.py')],cwd=ROOT,check=True)
subprocess.run([sys.executable,str(ROOT/'tools/prepare_lookup.py')],cwd=ROOT,check=True)
subprocess.run([sys.executable,str(ROOT/'tools/prepare_associations.py')],cwd=ROOT,check=True)
subprocess.run([sys.executable,str(ROOT/'tools/gradle.py'),':core:test',':app:assembleDebug',*sys.argv[1:]],cwd=ROOT,check=True)
print(ROOT/'app/build/outputs/apk/debug/app-debug.apk')
