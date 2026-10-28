#!/usr/bin/env python3
"""Run the SAME core checks as Gradle/JUnit, without Android, Gradle or network access."""
from pathlib import Path
import os,shutil,subprocess,sys
ROOT=Path(__file__).resolve().parents[1]
def main():
    kotlin=shutil.which("kotlinc");java=shutil.which("java")
    if not kotlin or not java: raise SystemExit("Install JDK 17+ and Kotlin CLI, or use ./gradlew :core:test")
    out=ROOT/".verification";out.mkdir(exist_ok=True)
    sources=sorted((ROOT/"core/src/main/kotlin").rglob("*.kt"))+[ROOT/"core/src/test/kotlin/me/djyx/modularime/core/PortableChecks.kt"]
    jar=out/"core-checks.jar"
    env={**os.environ,"JAVA_TOOL_OPTIONS": "-Dfile.encoding=UTF-8"}
    subprocess.run([kotlin,*map(str,sources),"-jvm-target","17","-include-runtime","-d",str(jar)],check=True,env=env)
    result=subprocess.run([java,"-cp",str(jar),"me.djyx.modularime.core.PortableChecks"],text=True,encoding="utf-8",capture_output=True,env=env)
    (out/"core-checks.log").write_text(result.stdout+result.stderr,encoding="utf-8")
    print(result.stdout);print(result.stderr,file=sys.stderr);return result.returncode
if __name__=="__main__":raise SystemExit(main())
