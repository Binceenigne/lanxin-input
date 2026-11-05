#!/usr/bin/env python3
"""Compare the opt-in fixed native audit with its untouched Beta9 evidence.

This consumes real metadata/screenshots. Stable-audit settling times are deliberately
excluded from latency claims; use BurstInputPerformanceTest for that comparison.
"""
import argparse
import csv
import hashlib
import json
import statistics
from collections import defaultdict
from pathlib import Path


def metrics(row):
    raw = row['case']['raw']
    native = row['native']
    literal = [(i + 1, c) for i, c in enumerate(native) if not c['edits']]
    prefix = [(i, c) for i, c in literal if 0 < c['consumedRaw'] < len(raw)]
    single = [(i, c) for i, c in prefix if len(c['text']) == 1 and '\u3400' <= c['text'] <= '\u9fff']
    return {
        'firstLiteralPrefix': next((i for i, _ in prefix), None),
        'firstLiteralSinglePrefix': next((i for i, _ in single), None),
        'top20Repairs': sum(bool(c['edits']) for c in native[:20]),
        'stripEmoji': sum(c['source'] == 'EMOJI' for c in row['frame']['candidates']),
        'stripEnglish': sum(c['source'] == 'ENGLISH' for c in row['frame']['candidates']),
        'primary': native[0]['text'] if native else '',
    }


def main():
    p = argparse.ArgumentParser(description=__doc__)
    p.add_argument('--baseline', type=Path, required=True, help='prior comparison.json')
    p.add_argument('--current', type=Path, required=True, help='pulled lanxin-profile directory')
    p.add_argument('--output', type=Path, required=True)
    args = p.parse_args()
    before = {r['case']['id']: r['lanxin'] for r in json.loads(args.baseline.read_text(encoding='utf-8'))['rows']}
    after = {}
    for path in sorted(args.current.glob('results-*.jsonl')):
        text = path.read_text(encoding='utf-8')
        assert text.endswith('\n'), f'Incomplete measurement: {path}'
        for line in text.splitlines():
            row = json.loads(line)
            key = row['case']['id']
            assert key not in after, f'Duplicate measurement: {key}'
            after[key] = row
    assert before.keys() == after.keys(), 'The fixed corpus must match exactly'
    groups = defaultdict(list)
    rows, images = [], []
    for key, current in sorted(after.items()):
        prior = before[key]
        assert prior['case'] == current['case']
        assert current['rawVerified'] and current['frame']['raw'] == current['case']['raw'], key
        strip = current['frame']['candidates']
        board = current['expanded']['candidates']
        assert board[:len(strip)] == strip, f'Expanded page changed the presented prefix: {key}'
        native = current['native']
        assert all(c['nativeAbsolute'] for c in native + [c for c in board if c['source'] == 'NATIVE']), key
        assert len({c['index'] for c in native}) == len(native), key
        old, new = metrics(prior), metrics(current)
        assert new['stripEmoji'] <= 1 and new['stripEnglish'] <= 1, key
        item = {'id': key, 'category': current['case']['category'], 'raw': current['case']['raw'], 'before': old, 'after': new}
        rows.append(item)
        groups[item['category']].append(item)
        for shot in [current['strip']] + current['pages']:
            path = args.current / shot['image']
            # Pillow verifies PNG chunks and dimensions without changing the evidence.
            from PIL import Image
            with Image.open(path) as image:
                assert image.size == (1080, 1102), path
                image.verify()
            images.append({'file': path.name, 'sha256': hashlib.sha256(path.read_bytes()).hexdigest()})
    summary = []
    for category, values in groups.items():
        item = {'category': category, 'cases': len(values)}
        for version in ('before', 'after'):
            item[version] = {}
            for metric in ('firstLiteralPrefix', 'firstLiteralSinglePrefix'):
                seen = [r[version][metric] for r in values if r[version][metric] is not None]
                item[version][metric] = {'observed': len(seen), 'medianIfObserved': statistics.median(seen) if seen else None}
        summary.append(item)
    result = {'syntheticOnly': True, 'cases': len(rows), 'rawVerified': len(rows), 'imagesVerified': len(images),
              'sharedPoolVerified': len(rows), 'primaryChanges': [r for r in rows if r['before']['primary'] != r['after']['primary']],
              'groups': summary, 'rows': rows}
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / 'comparison.json').write_text(json.dumps(result, ensure_ascii=False, indent=2) + '\n', encoding='utf-8')
    (args.output / 'images.json').write_text(json.dumps(images, indent=2) + '\n', encoding='utf-8')
    with (args.output / 'cases.csv').open('w', encoding='utf-8-sig', newline='') as f:
        columns = ['id', 'category', 'raw'] + [f'{side}_{k}' for side in ('before', 'after') for k in metrics(next(iter(after.values())))]
        writer = csv.DictWriter(f, fieldnames=columns)
        writer.writeheader()
        for row in rows:
            writer.writerow({**{k: row[k] for k in ('id', 'category', 'raw')},
                             **{f'{side}_{k}': v for side in ('before', 'after') for k, v in row[side].items()}})
    print(json.dumps({k: v for k, v in result.items() if k != 'rows'}, ensure_ascii=False, indent=2))


if __name__ == '__main__':
    main()
