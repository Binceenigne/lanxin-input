"""Prepare the pinned native runtime and small metadata. Large weights download on-device."""
import argparse
import json
import shutil
import tarfile
from pathlib import Path
from fetch_verified import download, sha

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--offline', action='store_true')
    parser.add_argument('--include-models', action='store_true', help='Fetch large weights/audio fixtures for tests; APK still omits weights')
    args = parser.parse_args()
    lock = json.loads((ROOT / 'third_party/speech.lock.json').read_text(encoding='utf-8'))
    cache = ROOT / 'third_party/archives'
    cache.mkdir(parents=True, exist_ok=True)
    runtime = lock['runtime']
    runtime_file = download(runtime['url'], cache / runtime['name'], runtime['sha256'], sources=runtime['sources'], offline=args.offline)
    libs = ROOT / 'app/libs'; libs.mkdir(exist_ok=True)
    shutil.copyfile(runtime_file, libs / 'sherpa-onnx.aar')
    model = lock['model']
    assets = ROOT / 'app/src/main/assets/speech'; assets.mkdir(parents=True, exist_ok=True)
    files = model['files']
    for name, entry in files.items():
        if name.endswith('.onnx') and not args.include_models:
            continue
        download(entry['url'], assets / name, entry['sha256'], size=entry['bytes'], offline=args.offline)
    # Official audio fixtures remain useful for on-device inference verification. Do not fetch the
    # 228MB model archive on a normal slim build; reuse it only after its existing SHA passes.
    archive_file = cache / model['name']
    if args.include_models:
        download(model['url'], archive_file, model['sha256'], sources=model['sources'], offline=args.offline)
    if archive_file.is_file() and sha(archive_file) == model['sha256']:
        samples = ROOT / '.dev/speech-fixtures'; samples.mkdir(parents=True, exist_ok=True)
        test_samples = ROOT / 'app/src/androidTest/assets/speech'; test_samples.mkdir(parents=True, exist_ok=True)
        with tarfile.open(archive_file) as archive:
            for member in archive.getmembers():
                if member.isfile() and (member.name.endswith('/zh.wav') or member.name.endswith('/en.wav')):
                    name = Path(member.name).name
                    with archive.extractfile(member) as source, (samples / name).open('wb') as out:
                        shutil.copyfileobj(source, out)
                    shutil.copyfile(samples / name, test_samples / name)
    pack = {'name': 'SenseVoiceSmall int8 2024-07-17',
            'author': 'Alibaba Group / FunAudioLLM; ONNX conversion by k2-fsa',
            'archiveSha256': model['sha256'], 'files': {name: entry['sha256'] for name, entry in files.items()}}
    (assets / 'PACK.json').write_text(json.dumps(pack, ensure_ascii=False, indent=2), encoding='utf-8')
    for item in (ROOT / 'third_party/speech-licenses').glob('*'):
        shutil.copyfile(item, assets / item.name)
    shutil.copyfile(ROOT / 'third_party/resource-downloads.lock.json', ROOT / 'app/src/main/assets/resource-downloads.json')
    print('Speech runtime/metadata verified. Weights are excluded from the APK; no Android build was run.')


if __name__ == '__main__':
    main()
