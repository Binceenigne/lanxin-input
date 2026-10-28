#!/usr/bin/env python3
"""Run installed-app checks on the isolated emulator, never an implicit ADB device."""
import argparse
from pathlib import Path
import subprocess

ROOT=Path(__file__).resolve().parents[1]
parser=argparse.ArgumentParser()
parser.add_argument('--serial',default='emulator-5554')
parser.add_argument('--prepare-ink',action='store_true')
args=parser.parse_args()
assert args.serial.startswith('emulator-'), 'This runner is restricted to emulators'
adb=ROOT/'.dev/android-sdk/platform-tools/adb.exe'
base=[str(adb),'-s',args.serial]
def run(*command,timeout=300):
    return subprocess.check_output(base+list(command),text=True,encoding='utf-8',timeout=timeout)
assert run('shell','getprop','ro.kernel.qemu').strip()=='1', 'Not an emulator'
assert run('shell','getprop','sys.boot_completed').strip()=='1', 'Emulator has not finished booting'
for apk in ['app/build/outputs/apk/debug/app-debug.apk','app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk']:
    print(run('install','-r',str(ROOT/apk)),flush=True)
print(run('shell','am','start','-W','-n','me.djyx.modularime.test/me.djyx.modularime.ImeHostActivity'),flush=True)
options=['-e','prepareInk','true'] if args.prepare_ink else []
result=run('shell','am','instrument','-w','-r',*options,'me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner',timeout=900)
log=ROOT/'.dev/emulator-tests.log';log.write_text(result,encoding='utf-8')
print(result,flush=True)
assert 'FAILURES!!!' not in result and 'INSTRUMENTATION_FAILED' not in result and 'OK (' in result, 'Instrumentation did not pass'
# Instrumentation tears down its target process; rebind on this isolated emulator before UI replay.
print(run('shell','ime','reset'),flush=True)
print(run('shell','ime','enable','me.djyx.modularime/.ime.ModularImeService'),flush=True)
print(run('shell','ime','set','me.djyx.modularime/.ime.ModularImeService'),flush=True)
print(run('shell','settings','put','secure','show_ime_with_hard_keyboard','1'),flush=True)
print(run('shell','am','start','-W','-n','me.djyx.modularime/.settings.MainActivity'),flush=True)
print(run('shell','am','force-stop','me.djyx.modularime.test'),flush=True)
print(run('shell','am','start','-W','-n','me.djyx.modularime.test/me.djyx.modularime.ImeHostActivity'),flush=True)
