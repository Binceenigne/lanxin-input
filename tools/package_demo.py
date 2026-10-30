#!/usr/bin/env python3
"""Verify the slim native APK, pinned downloadable metadata and licenses, then copy to dist/."""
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
        downloads = json.loads(package.read('assets/resource-downloads.json'))
        if downloads != json.loads((ROOT / 'third_party/resource-downloads.lock.json').read_text(encoding='utf-8')):
            raise ValueError('Download metadata differs from pinned lock')
        external = {item['path']: item for item in downloads['files']}
        pack = json.loads(package.read('assets/rime/PACK.json'))
        for relative, expected in pack['files'].items():
            path = 'rime/' + relative
            if path in external:
                if expected != external[path]['sha256'] or 'assets/' + path in package.namelist():
                    raise ValueError('Large Rime pack must be omitted and its fixed checksum retained: ' + relative)
                continue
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
            path = 'speech/' + name
            if path in external:
                if expected != external[path]['sha256'] or 'assets/' + path in package.namelist():
                    raise ValueError('Speech weights must be omitted and their fixed checksum retained: ' + name)
                continue
            if hashlib.sha256(package.read('assets/speech/' + name)).hexdigest() != expected:
                raise ValueError('Bundled speech checksum mismatch: ' + name)
        for name in ['Lucide.txt', 'SCOWL.txt', 'Unicode-CLDR.txt', 'octagram-LICENSE', 'Wanxiang-CC-BY-4.0.txt', 'Wanxiang-NOTICE.txt']:
            if not package.read('assets/licenses/' + name).strip():
                raise ValueError('Missing lookup/icon license: ' + name)
        if 'assets/licenses/marisa-COPYING.md' not in package.namelist():
            raise ValueError('Missing Marisa license')
    destination = ROOT / 'dist'
    destination.mkdir(exist_ok=True)
    channel = 'beta' if '-beta' in version else 'alpha'
    filename = f'lanxin-ime-{channel}-{version}-debug.apk'
    output = destination / filename
    shutil.copyfile(apk, output)
    digest = hashlib.sha256(output.read_bytes()).hexdigest()
    (destination / 'SHA256SUMS.txt').write_text(f'{digest}  {filename}\n', encoding='utf-8')
    revision = subprocess.check_output(['git', 'rev-parse', 'HEAD'], cwd=ROOT, text=True).strip()
    dirty = bool(subprocess.check_output(['git', 'status', '--porcelain'], cwd=ROOT, text=True).strip())
    info = {'applicationId': metadata['applicationId'], 'displayName': '蓝心输入法',
            'versionName': version, 'sourceCommit': revision, 'sourceDirty': dirty, 'apkSha256': digest,
            'privateBetaEnrollmentBundled': 'assets/beta-enrollment.json' in package.namelist(),
            'sizeBytes': output.stat().st_size, 'abis': ['arm64-v8a', 'x86_64'],
            'bundled': ['Rime + Octagram native runtime, schemas, pack manifest and licenses', 'SCOWL English lexicon',
                        'CLDR Emoji Chinese/English/pinyin aliases', 'Rime-derived local phrase continuations',
                        'sherpa-onnx 2.0.1 native runtime, tokenizer, manifests and licenses', 'Vue settings + AgentWeb', 'Lucide native icons'],
            'notBundled': ['Rime Frost 8105/base/ext/others: consented SHA-256 verified download',
                           'Wanxiang LTS grammar: consented SHA-256 verified download',
                           'SenseVoice int8 weights: consented SHA-256 verified download',
                           'ML Kit handwriting: official dynamic download only; no compatible mirror claimed',
                           'Remote AI: user-configured service'],
            'dictionaryPack': pack, 'downloadablePacks': downloads}
    (destination / 'BUILD-INFO.json').write_text(
        json.dumps(info, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    print(output)
    print(f'{output.stat().st_size / 1024 / 1024:.1f} MiB; SHA256 {digest}')


if __name__ == '__main__':
    main()
