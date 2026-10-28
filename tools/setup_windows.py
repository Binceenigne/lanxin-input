#!/usr/bin/env python3
"""Create a project-local toolchain. SDK licenses must already be accepted locally."""
from pathlib import Path
import argparse
import hashlib
import json
import os
import shutil
import subprocess
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
DEV = ROOT / '.dev'
JDK_URL = ('https://github.com/adoptium/temurin17-binaries/releases/download/'
           'jdk-17.0.17%2B10/OpenJDK17U-jdk_x64_windows_hotspot_17.0.17_10.zip')
PACKAGES = ['platforms/android-35', 'build-tools/35.0.0',
            'ndk/27.2.12479018', 'cmake/3.22.1', 'platform-tools']


def sha256(path):
    digest = hashlib.sha256()
    with path.open('rb') as stream:
        for block in iter(lambda: stream.read(1024 * 1024), b''):
            digest.update(block)
    return digest.hexdigest()


def main():
    if os.name != 'nt':
        raise SystemExit('Windows setup only; see README.md for other systems.')
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--sdk-source', type=Path,
                        default=Path(os.environ['LOCALAPPDATA']) / 'Android/Sdk')
    args = parser.parse_args()
    DEV.mkdir(exist_ok=True)
    if not (ROOT / '.venv/Scripts/python.exe').exists():
        subprocess.run([os.sys.executable, '-m', 'venv', str(ROOT / '.venv')], check=True)
    jdk = DEV / 'jdk-17'
    if not (jdk / 'bin/java.exe').exists():
        expected = urllib.request.urlopen(JDK_URL + '.sha256.txt', timeout=60).read().decode().split()[0]
        archive = DEV / 'jdk17.zip'
        if not archive.exists() or sha256(archive) != expected:
            print('Downloading pinned Temurin JDK 17.0.17+10', flush=True)
            urllib.request.urlretrieve(JDK_URL, archive)
        actual = sha256(archive)
        if actual != expected:
            raise ValueError('JDK checksum mismatch')
        with zipfile.ZipFile(archive) as source:
            for item in source.infolist():
                if not (DEV / item.filename).resolve().is_relative_to(DEV.resolve()):
                    raise ValueError('Unsafe JDK archive')
            source.extractall(DEV)
        (DEV / 'jdk-17.0.17+10').rename(jdk)
        (DEV / 'jdk17-provenance.json').write_text(
            json.dumps({'url': JDK_URL, 'sha256': actual}, indent=2), encoding='utf-8')
    sdk = DEV / 'android-sdk'
    cli = sdk / 'cmdline-tools/latest'
    if not cli.exists():
        original = args.sdk_source / 'cmdline-tools/latest'
        if not original.is_dir():
            raise SystemExit('Install Android SDK command-line tools, or pass --sdk-source PATH.')
        shutil.copytree(original, cli)
    licenses = args.sdk_source / 'licenses'
    if licenses.is_dir():
        shutil.copytree(licenses, sdk / 'licenses', dirs_exist_ok=True)
    env = {**os.environ, 'JAVA_HOME': str(jdk), 'ANDROID_HOME': str(sdk),
           'ANDROID_USER_HOME': str(DEV / 'android-user-home')}
    # CLI 23's sdkmanager.bat incorrectly splits semicolon package IDs on Windows.
    android = cli / 'bin/android.exe'
    if android.exists():
        subprocess.run([str(android), '--no-metrics', '--sdk=' + str(sdk), 'sdk', 'install', *PACKAGES],
                       check=True, env=env)
    else:
        subprocess.run([str(cli / 'bin/sdkmanager.bat'), '--sdk_root=' + str(sdk),
                        *[name.replace('/', ';') for name in PACKAGES]], check=True, env=env)
    for expected in ['platforms/android-35/android.jar', 'build-tools/35.0.0/aapt.exe',
                     'ndk/27.2.12479018/source.properties', 'cmake/3.22.1/bin/cmake.exe']:
        if not (sdk / expected).is_file():
            raise SystemExit('SDK install did not produce required file: ' + expected)
    print('Ready. PowerShell: . .\\tools\\dev.ps1')


if __name__ == '__main__':
    main()
