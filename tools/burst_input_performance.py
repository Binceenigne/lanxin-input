#!/usr/bin/env python3
"""Aggregate-only fixed burst/marker diagnostic on an explicit local emulator."""
import argparse
import hashlib
import json
import re
import subprocess
import zipfile
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--label',required=True)
    p.add_argument('--route',choices=('screen','physical'),default='screen')
    p.add_argument('--length',type=int,choices=range(32,193),default=96)
    p.add_argument('--pace',type=int,choices=range(51),default=10)
    p.add_argument('--rounds',type=int,choices=(1,2,3),default=1)
    p.add_argument('--cadence',type=int,choices=(0,16,32),default=16)
    p.add_argument('--apk',type=Path,default=ROOT/'app/build/outputs/apk/debug/app-debug.apk')
    args=p.parse_args()
    if not re.fullmatch(r'[a-zA-Z0-9][a-zA-Z0-9_.-]{0,63}',args.label):p.error('Use a metric label, never input content')
    adb=[str(ROOT/'.dev/android-sdk/platform-tools/adb.exe'),'-s','emulator-5554']
    def run(*cmd,timeout=40):
        proc=subprocess.run(adb+list(cmd),capture_output=True,text=True,encoding='utf-8',errors='replace',timeout=timeout)
        if proc.returncode:raise RuntimeError('Explicit emulator diagnostic command failed')
        return proc.stdout
    if run('shell','getprop','ro.kernel.qemu').strip()!='1':raise RuntimeError('Target must be an emulator')
    digest=hashlib.sha256(args.apk.read_bytes()).hexdigest()
    installed=run('shell','pm','path','me.djyx.modularime').strip().removeprefix('package:')
    if not installed.startswith('/data/app/') or '\n' in installed or run('shell','sha256sum',installed).split()[0]!=digest:
        raise RuntimeError('Installed main APK differs from the declared experiment artifact')
    text=run('shell','am','instrument','-w','-r','-e','class','me.djyx.modularime.BurstInputPerformanceTest',
        '-e','benchmarkBurst','true','-e','burstRoute',args.route,'-e','burstLength',str(args.length),
        '-e','burstPace',str(args.pace),'-e','burstRounds',str(args.rounds),'-e','burstCadence',str(args.cadence),
        'me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner',timeout=900)
    payload=[line.split('BURST_INPUT_PERF_JSON ',1)[1] for line in text.splitlines() if 'BURST_INPUT_PERF_JSON ' in line]
    if len(payload)!=1 or 'FAILURES!!!' in text or not re.search(r'OK \(\d+ tests?\)',text):
        raise RuntimeError('Fixed-fixture diagnostic failed; raw device output was not persisted')
    measurement=json.loads(payload[0])
    with zipfile.ZipFile(args.apk) as z:jni=hashlib.sha256(z.read('lib/x86_64/libmodular_rime.so')).hexdigest()
    report={'label':args.label,'sourceCommit':subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,text=True).strip(),
        'sourceDirty':bool(subprocess.check_output(['git','status','--porcelain'],cwd=ROOT,text=True).strip()),
        'apkSha256':digest,'jniSha256':jni,'measurement':measurement}
    out=ROOT/'.dev/burst-perf';out.mkdir(parents=True,exist_ok=True)
    (out/(args.label+'.json')).write_text(json.dumps(report,ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(report,ensure_ascii=False))

if __name__=='__main__':main()
