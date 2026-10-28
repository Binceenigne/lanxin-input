"""Fetch official, SHA-256 pinned ONNX runtime/model. No model weights tracked by Git."""
import hashlib, json, shutil, tarfile, urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
def sha(path):
    with path.open('rb') as stream:
        return hashlib.file_digest(stream, 'sha256').hexdigest()

def main():
    lock = json.loads((ROOT/'third_party/speech.lock.json').read_text())
    cache = ROOT/'third_party/archives'
    cache.mkdir(parents=True, exist_ok=True)
    fetched = {}
    for kind, item in lock.items():
        dest = cache/item['name']
        if not dest.exists() or sha(dest) != item['sha256']:
            print('Downloading', item['name'], flush=True)
            partial = dest.with_suffix(dest.suffix+'.part')
            with urllib.request.urlopen(item['url'], timeout=120) as source, partial.open('wb') as out:
                shutil.copyfileobj(source, out, 1024*1024)
            if sha(partial) != item['sha256']:
                raise RuntimeError('SHA-256 mismatch: '+item['name'])
            partial.replace(dest)
        print('Verified', kind, item['sha256'], flush=True)
        fetched[kind] = dest
    libs = ROOT/'app/libs'; libs.mkdir(exist_ok=True)
    shutil.copyfile(fetched['runtime'], libs/'sherpa-onnx.aar')
    assets = ROOT/'app/src/main/assets/speech'; assets.mkdir(exist_ok=True)
    samples = ROOT/'.dev/speech-fixtures'; samples.mkdir(parents=True, exist_ok=True)
    test_samples = ROOT/'app/src/androidTest/assets/speech'; test_samples.mkdir(parents=True, exist_ok=True)
    files = {}
    with tarfile.open(fetched['model']) as archive:
        for member in archive.getmembers():
            if not member.isfile():
                continue
            name = Path(member.name).name
            if name in ('model.int8.onnx','tokens.txt','LICENSE','README.md'):
                with archive.extractfile(member) as source, (assets/name).open('wb') as out:
                    shutil.copyfileobj(source,out)
                files[name] = sha(assets/name)
            elif member.name.endswith('/zh.wav') or member.name.endswith('/en.wav'):
                with archive.extractfile(member) as source, (samples/name).open('wb') as out:
                    shutil.copyfileobj(source,out)
                shutil.copyfile(samples/name, test_samples/name)
    assert {'model.int8.onnx','tokens.txt'} <= files.keys()
    (assets/'PACK.json').write_text(json.dumps({'name':'SenseVoiceSmall int8 2024-07-17','author':'Alibaba Group / FunAudioLLM; ONNX conversion by k2-fsa','archiveSha256':lock['model']['sha256'],'files':files},ensure_ascii=False,indent=2), encoding='utf-8')
    licenses = ROOT/'third_party/speech-licenses'
    for item in licenses.glob('*'):
        shutil.copyfile(item,assets/item.name)
    print('Speech assets ready:', sum(x.stat().st_size for x in assets.iterdir()), 'bytes',flush=True)

if __name__ == '__main__':
    main()
