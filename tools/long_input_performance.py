#!/usr/bin/env python3
"""Opt-in aggregate-only sustained Rime diagnostic; explicit local emulator, no editor/user input."""
import argparse
import hashlib
import json
import re
import subprocess
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]

def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--label', required=True)
    parser.add_argument('--stage', choices=('all', 'jni', 'queue'), default='all')
    parser.add_argument('--length', type=int, default=96, choices=range(32,193))
    parser.add_argument('--rounds', type=int, default=1, choices=(1,2,3))
    parser.add_argument('--correction-weights', choices=('none','empty','full','paired'), default='none', help='none: private schema; empty/full: learning schema with zero/128 rules; paired: warmed same-process balanced empty/full, requires --stage jni')
    parser.add_argument('--timeout', type=int, default=900)
    parser.add_argument('--apk',type=Path,default=ROOT/'app/build/outputs/apk/debug/app-debug.apk',help='Actual installed APK; IDE ABI builds use intermediates/apk, not outputs/apk')
    args = parser.parse_args()
    if not re.fullmatch(r'[A-Za-z0-9][A-Za-z0-9_.-]{0,63}',args.label):
        parser.error('Use a short metric label, never input content')
    adb=ROOT/'.dev/android-sdk/platform-tools/adb.exe'
    def run(*cmd,timeout=30):
        result=subprocess.run([str(adb),'-s','emulator-5554',*cmd],capture_output=True,text=True,encoding='utf-8',errors='replace',timeout=timeout)
        if result.returncode: raise RuntimeError('Diagnostic ADB command failed')
        return result.stdout
    if run('shell','getprop','ro.kernel.qemu').strip()!='1':raise RuntimeError('Explicit target is not an emulator')
    with args.apk.open('rb') as stream: apk_hash=hashlib.file_digest(stream,'sha256').hexdigest()
    installed=run('shell','pm','path','me.djyx.modularime').strip().removeprefix('package:')
    if not installed.startswith('/data/app/') or '\n' in installed:raise RuntimeError('Unexpected installed artifact path')
    if run('shell','sha256sum',installed).split()[0]!=apk_hash:raise RuntimeError('Installed APK does not match the declared experiment artifact')
    with zipfile.ZipFile(args.apk) as archive: jni_hash=hashlib.sha256(archive.read('lib/x86_64/libmodular_rime.so')).hexdigest()
    run('shell','am','force-stop','me.djyx.modularime')
    output=run('shell','am','instrument','-w','-r','-e','class','me.djyx.modularime.LongInputPerformanceTest',
        '-e','benchmarkLongInput','true','-e','longInputStage',args.stage,'-e','longInputMax',str(args.length),
        '-e','longInputRounds',str(args.rounds),'-e','longInputCorrectionWeights',args.correction_weights,'me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner',timeout=args.timeout)
    payload=[line.split('LONG_INPUT_PERF_JSON ',1)[1] for line in output.splitlines() if 'LONG_INPUT_PERF_JSON ' in line]
    if len(payload)!=1 or 'FAILURES!!!' in output or not re.search(r'OK \(\d+ tests?\)',output):
        raise RuntimeError('Diagnostic failed; arbitrary device output was not persisted')
    measurement=json.loads(payload[0])
    source=subprocess.check_output(['git','rev-parse','HEAD'],cwd=ROOT,text=True).strip()
    dirty=bool(subprocess.check_output(['git','status','--porcelain'],cwd=ROOT,text=True).strip())
    report={'label':args.label,'source_commit':source,'source_dirty':dirty,'apk_sha256':apk_hash,'jni_sha256':jni_hash,'apk_bytes':args.apk.stat().st_size,'measurement':measurement}
    directory=ROOT/'.dev/long-input-perf';directory.mkdir(parents=True,exist_ok=True)
    (directory/(args.label+'.json')).write_text(json.dumps(report,indent=2)+'\n',encoding='utf-8')
    metrics=measurement['metrics']
    print(json.dumps({'label':args.label,'commit':source,'stage':args.stage,'metrics':{k:v for k,v in metrics.items() if k.endswith(('ms','kib','bytes'))}},indent=2))

if __name__=='__main__':main()
