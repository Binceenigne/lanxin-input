#!/usr/bin/env python3
"""Real host librime integration smoke. Requires verified sources, CMake and a C++ compiler.
Not a substitute for Android JNI or OEM tests. Run on Linux/macOS, not Android cross build.
"""
from pathlib import Path
import shutil,subprocess,tempfile
ROOT=Path(__file__).resolve().parents[1]
if __name__=='__main__':
    build=ROOT/'.verification/native'
    subprocess.run(['cmake','-S',str(ROOT/'app/src/main/cpp'),'-B',str(build),'-G','Ninja','-DIME_HOST_TESTS=ON','-DCMAKE_BUILD_TYPE=Release'],check=True)
    subprocess.run(['cmake','--build',str(build),'--target','rime_smoke','-j','2'],check=True)
    with tempfile.TemporaryDirectory(prefix='modular-ime-rime-test-') as temp:
        shared=Path(temp)/'shared';user=Path(temp)/'user';shutil.copytree(ROOT/'app/src/main/assets/rime',shared);user.mkdir()
        subprocess.run([str(build/'rime_smoke'),str(shared),str(user)],check=True)
