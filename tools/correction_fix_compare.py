"""Compare the same fixed synthetic decoder corpus, never production input logs."""
import argparse
import csv
import json
from pathlib import Path

MUTATIONS = {'neighbor_horizontal', 'neighbor_diagonal', 'transpose', 'delete', 'duplicate', 'insert_extra'}
STATE = ['case', 'raw', 'preedit', 'preview', 'candidates', 'waves', 'edits', 'nativeMetadata', 'rawCommit', 'committedDuringTyping']


def load(path):
    return [json.loads(line) for line in path.read_text(encoding='utf-8').splitlines() if line]


def compare(before, after):
    if len(before) != len(after) or any(a['case'] != b['case'] for a, b in zip(before, after)):
        raise ValueError('Corpus/order mismatch')
    families = {}
    details = []
    for a, b in zip(before, after):
        case = b['case']; target = case['target']; family = case['family']
        aa, bb = [c['text'] for c in a['candidates']], [c['text'] for c in b['candidates']]
        row = families.setdefault(family, dict(cases=0, beforeTop1=0, afterTop1=0, beforeTop5=0, afterTop5=0))
        row['cases'] += 1
        for side, values in [('before', aa), ('after', bb)]:
            row[side+'Top1'] += bool(target and values and target == values[0])
            row[side+'Top5'] += bool(target and target in values[:5])
        details.append(dict(id=case['id'], family=family, raw=case['raw'], target=target,
                            before=json.dumps(aa, ensure_ascii=False), after=json.dumps(bb, ensure_ascii=False)))
    mutation = {key: sum(row[key] for name, row in families.items() if name in MUTATIONS)
                for key in ['cases', 'beforeTop1', 'afterTop1', 'beforeTop5', 'afterTop5']}
    return dict(cases=len(after), families=families, mutations=mutation), details


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    for name in ['before', 'after', 'append', 'heldout-before', 'heldout-after', 'output']:
        parser.add_argument('--'+name, type=Path, required=True)
    args = parser.parse_args()
    before, after, appended = load(args.before), load(args.after), load(args.append)
    primary, primary_rows = compare(before, after)
    heldout, heldout_rows = compare(load(args.heldout_before), load(args.heldout_after))
    if len(after) != len(appended): raise ValueError('Feed sizes differ')
    equivalence = sum(any(a.get(k) != b.get(k) for k in STATE) for a, b in zip(after, appended))
    checks = dict(perKeyAppendMismatches=equivalence,
                  rawReturnMismatches=sum(r['rawCommit'] != r['case']['raw'] for r in after),
                  unexpectedCommits=sum(bool(r['committedDuringTyping']) for r in after),
                  firstSelections=sum('acceptance' in r for r in after),
                  wrongSelectedCommits=sum(r['acceptance']['selected'] != r['acceptance']['commit'] for r in after if 'acceptance' in r))
    args.output.mkdir(parents=True, exist_ok=True)
    for name, rows in [('original', primary_rows), ('heldout', heldout_rows)]:
        with (args.output/(name+'-comparison.csv')).open('w', encoding='utf-8-sig', newline='') as handle:
            writer = csv.DictWriter(handle, fieldnames=list(rows[0])); writer.writeheader(); writer.writerows(rows)
    result = dict(original=primary, heldout=heldout, checks=checks,
                  caveat='Fixed synthetic intentions; native private schema, not population accuracy or a whole-app/iFlytek equivalence claim.')
    (args.output/'summary.json').write_text(json.dumps(result, ensure_ascii=False, indent=2)+'\n', encoding='utf-8')
    if any(checks[k] for k in ['perKeyAppendMismatches', 'rawReturnMismatches', 'unexpectedCommits', 'wrongSelectedCommits']):
        raise AssertionError('Decoder semantic regression; see summary.json')
    print(json.dumps(result['checks']))


if __name__ == '__main__': main()
