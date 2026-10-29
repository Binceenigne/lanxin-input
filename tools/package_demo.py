#!/usr/bin/env python3
"""Verify bundled native engines/dictionaries, and copy a built demo to dist/."""
from pathlib import Path
import hashlib
import json
import shutil
import subprocess
import zipfile

ROOT = Path(__file__).resolve().parents[1]


def main():
    apk = ROOT / 'app/build/outputs/apk/debug/app-debug.apk'
    metadata = json.loads((apk.parent / 'output-metadata.json').read_text(encoding='utf-8'))
    version = metadata['elements'][0]['versionName']
    with zipfile.ZipFile(apk) as package:
        pack = json.loads(package.read('assets/rime/PACK.json'))
        for relative, expected in pack['files'].items():
            actual = hashlib.sha256(package.read('assets/rime/' + relative)).hexdigest()
            if actual != expected:
                raise ValueError('Bundled Rime resource checksum mismatch: ' + relative)
        grammar = json.loads((ROOT / 'third_party/grammar.lock.json').read_text(encoding='utf-8'))['model']
        if pack.get('grammar') != grammar or pack['files'].get(grammar['file']) != grammar['sha256']:
            raise ValueError('Bundled grammar differs from pinned resource lock')
        for abi in ['arm64-v8a', 'x86_64']:
            if package.getinfo(f'lib/{abi}/libmodular_rime.so').file_size == 0:
                raise ValueError('Empty native Rime library: ' + abi)
        if not package.read('assets/english.txt').strip():
            raise ValueError('Missing English lexicon')
        if not package.read('assets/emoji.tsv').strip():
            raise ValueError('Missing Emoji alias index')
        lookup = json.loads(package.read('assets/lookup-pack.json'))
        for name, expected in lookup['files'].items():
            if hashlib.sha256(package.read('assets/' + name)).hexdigest() != expected:
                raise ValueError('Bundled lookup checksum mismatch: ' + name)
        associations = json.loads(package.read('assets/association-pack.json'))
        if hashlib.sha256(package.read('assets/associations.tsv')).hexdigest() != associations['sha256']:
            raise ValueError('Bundled association checksum mismatch')
        speech = json.loads(package.read('assets/speech/PACK.json'))
        for name, expected in speech['files'].items():
            if hashlib.sha256(package.read('assets/speech/' + name)).hexdigest() != expected:
                raise ValueError('Bundled speech checksum mismatch: ' + name)
        for name in ['Lucide.txt', 'SCOWL.txt', 'Unicode-CLDR.txt', 'octagram-LICENSE', 'Wanxiang-CC-BY-4.0.txt', 'Wanxiang-NOTICE.txt']:
            if not package.read('assets/licenses/' + name).strip():
                raise ValueError('Missing lookup/icon license: ' + name)
        if 'assets/licenses/marisa-COPYING.md' not in package.namelist():
            raise ValueError('Missing Marisa license')
    destination = ROOT / 'dist'
    destination.mkdir(exist_ok=True)
    filename = f'jiayu-ime-alpha-{version}-debug.apk'
    output = destination / filename
    shutil.copyfile(apk, output)
    digest = hashlib.sha256(output.read_bytes()).hexdigest()
    (destination / 'SHA256SUMS.txt').write_text(f'{digest}  {filename}\n', encoding='utf-8')
    revision = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    dirty = bool(subprocess.check_output(['git', 'status', '--porcelain'], cwd=ROOT, text=True).strip())
    info = {'applicationId': metadata['applicationId'], 'displayName': '蓝心输入法',
            'versionName': version, 'sourceCommit': revision, 'sourceDirty': dirty, 'apkSha256': digest,
            'sizeBytes': output.stat().st_size, 'abis': ['arm64-v8a', 'x86_64'],
            'bundled': ['Rime Frost 8105/base/ext/others', 'Wanxiang LTS grammar + Octagram', 'SCOWL English lexicon',
                        'CLDR Emoji Chinese/English/pinyin aliases', 'Rime-derived local phrase continuations', 'SenseVoice int8 ONNX',
                        'sherpa-onnx 2.0.1', 'Vue settings + AgentWeb', 'Lucide native icons'],
            'notBundled': ['ML Kit handwriting: official dynamic download only',
                           'Remote AI: user-configured service'],
            'dictionaryPack': pack}
    (destination / 'BUILD-INFO.json').write_text(
        json.dumps(info, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(output)
    print(f'{output.stat().st_size / 1024 / 1024:.1f} MiB; SHA256 {digest}')


if __name__ == '__main__':
    main()
