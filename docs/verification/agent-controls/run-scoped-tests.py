from pathlib import Path
import subprocess
r=Path('D:/CodexRuntime/lanxin-agent-controls-20261104');root=Path('E:/modular-ime-0.1.0-alpha01');a=[str(root/'.dev/android-sdk/platform-tools/adb.exe'),'-s','emulator-5556']
for apk in ['app/build/outputs/apk/debug/app-debug.apk','app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk']:
 p=subprocess.run(a+['install','-r','-d',str(root/apk)],capture_output=True,text=True);assert p.returncode==0 and 'Success' in p.stdout,p.stdout+p.stderr
scope=','.join((r/'scoped-final-scope.txt').read_text().splitlines())
p=subprocess.run(a+['shell','am','instrument','-w','-r','-e','class',scope,'me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner'],capture_output=True)
(r/'native-scoped-final.txt').write_bytes(p.stdout+p.stderr)
t=p.stdout.decode(errors='replace');print(t[t.rfind('INSTRUMENTATION_RESULT:'):][-4000:]);assert p.returncode==0 and 'FAILURES!!!' not in t and 'OK (' in t
