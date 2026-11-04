import pathlib,subprocess,json,statistics
r=pathlib.Path(__file__).parent;adb=r"E:/modular-ime-0.1.0-alpha01/.dev/android-sdk/platform-tools/adb.exe";root=pathlib.Path(r"E:/modular-ime-0.1.0-alpha01")
base=[adb,"-s","emulator-5556"]
for version,label in [("beta6","e"),("beta7","d"),("beta6","f"),("beta7","e")]:
 app=root/("dist/lanxin-ime-beta-1.1.0-beta6-debug.apk" if version=="beta6" else "app/build/outputs/apk/debug/app-debug.apk")
 test=r/"baseline-compatible-tests.apk" if version=="beta6" else root/"app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk"
 for path in [app,test]:
  p=subprocess.run(base+["install","-r","-d",str(path)],capture_output=True,text=True)
  if p.returncode or "Success" not in p.stdout:raise SystemExit(p.stdout+p.stderr)
 print("START",version,label,flush=True)
 p=subprocess.run(base+["shell","am","instrument","-w","-r","-e","benchmarkBurst","true","-e","burstLength","96","-e","burstPace","10","-e","burstRoute","screen","-e","burstTouch","true","-e","burstRounds","3","-e","burstCadence","0","-e","burstLearnedWords","512","-e","burstSpellingChoices","512" if version=="beta7" else "0","-e","class","me.djyx.modularime.BurstInputPerformanceTest","me.djyx.modularime.test/androidx.test.runner.AndroidJUnitRunner"],capture_output=True)
 (r/("performance-"+version+"-"+label+".txt")).write_bytes(p.stdout+p.stderr)
 text=p.stdout.decode("utf-8",errors="replace")
 if p.returncode or "FAILURES!!!" in text or "OK (" not in text:raise SystemExit(text[-1600:])
 print("PASS",version,label,flush=True)
subprocess.run(["python",str(r/"performance-summary.py")],check=True)
