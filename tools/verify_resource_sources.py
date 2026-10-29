"""Probe only pinned public resource URLs; record byte/hash evidence without user data.

Default: full dictionary/tokenizer downloads, first 64KiB of large models. Pass
--full-speech to verify both complete ONNX transfers. No fetched weights are saved.
"""
from concurrent.futures import ThreadPoolExecutor
from datetime import datetime, timezone
from pathlib import Path
import argparse
import hashlib
import json
import time
import urllib.request

ROOT = Path(__file__).resolve().parents[1]


def main():
    parser = argparse.ArgumentParser()
    parser.add_argument('--full-speech', action='store_true')
    parser.add_argument('--output', type=Path, default=ROOT / '.dev/resource-source-audit.json')
    args = parser.parse_args()
    lock = json.loads((ROOT / 'third_party/resource-downloads.lock.json').read_text(encoding='utf-8'))
    speech = json.loads((ROOT / 'third_party/speech.lock.json').read_text(encoding='utf-8'))
    items = list(lock['files'])
    tokenizer = speech['model']['files']['tokens.txt']
    items.append({**tokenizer, 'id': 'speech-tokenizer', 'group': 'speech-small', 'path': 'speech/tokens.txt',
                  'sources': [{'label': 'HF-Mirror', 'url': tokenizer['url'].replace('huggingface.co', 'hf-mirror.com', 1)},
                              {'label': 'Hugging Face origin', 'url': tokenizer['url']}]})

    def verify(pair):
        item, source = pair
        full = item['bytes'] <= 20_000_000 or (args.full_speech and item['id'] == 'speech')
        started = time.monotonic()
        result = {'id': item['id'], 'source': source['label'], 'host': source['url'].split('/')[2], 'scope': 'full' if full else 'prefix-64KiB'}
        try:
            headers = {'User-Agent': 'LanxinIME-resource-audit/1', 'Accept-Encoding': 'identity'}
            if not full: headers['Range'] = 'bytes=0-65535'
            digest = hashlib.sha256(); count = 0
            with urllib.request.urlopen(urllib.request.Request(source['url'], headers=headers), timeout=30) as response:
                result.update(status=response.status, contentRange=response.headers.get('Content-Range'))
                if full:
                    while block := response.read(1024 * 1024):
                        count += len(block); digest.update(block)
                    result.update(readBytes=count, sha256=digest.hexdigest(), fullShaVerified=count == item['bytes'] and digest.hexdigest() == item['sha256'])
                else:
                    data = response.read(65536)
                    result['readBytes'] = len(data)
                    cached = ROOT / 'app/src/main/assets' / item['path']
                    if cached.is_file():
                        with cached.open('rb') as stream: result['matchesCachedPrefix'] = data == stream.read(len(data))
                    result['fullShaVerified'] = False
        except Exception as error:
            result['error'] = str(error)
        result['seconds'] = round(time.monotonic() - started, 3)
        print(json.dumps(result, ensure_ascii=True), flush=True)
        return result

    with ThreadPoolExecutor(max_workers=4) as executor:
        results = list(executor.map(verify, ((item, source) for item in items for source in item['sources'])))
    output = {'verifiedAtUtc': datetime.now(timezone.utc).isoformat(), 'fullSpeechRequested': args.full_speech, 'results': results}
    args.output.parent.mkdir(parents=True, exist_ok=True)
    args.output.write_text(json.dumps(output, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')


if __name__ == '__main__':
    main()
