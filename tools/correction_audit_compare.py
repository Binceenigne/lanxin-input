"""Summarize fixed synthetic correction measurements; not a general accuracy benchmark.

Screen OCR, native decoder and whole-keyboard observations remain separate sources.
"""
import argparse
import csv
import json
from pathlib import Path

ROOT=Path(__file__).resolve().parents[1]
MUTATIONS={'neighbor_horizontal','neighbor_diagonal','transpose','delete','duplicate','insert_extra'}

def load(path):return [json.loads(x) for x in path.read_text(encoding='utf-8').splitlines() if x]

def main():
    p=argparse.ArgumentParser(description=__doc__)
    p.add_argument('--ifly',required=True,type=Path,action='append',
        help='OCR profiles in order; a later verified replay replaces the same fixed case')
    p.add_argument('--native',required=True,type=Path)
    p.add_argument('--manual',type=Path)
    p.add_argument('--output',required=True,type=Path)
    args=p.parse_args();args.output.mkdir(parents=True,exist_ok=True)
    observed={}
    for path in args.ifly:
        for row in load(path):
            key=row['case']['id']
            if key in observed and observed[key]['case']!=row['case']:
                raise ValueError('Replay corpus/id mismatch')
            if key in observed and row.get('acceptedWith')!='enter':
                raise ValueError('An overriding replay must verify the raw return path')
            observed[key]=row
    native={x['case']['id']:x for x in load(args.native)}
    manual=json.loads(args.manual.read_text(encoding='utf-8')) if args.manual else {}
    syllables={token for line in (ROOT/'app/src/main/assets/rime/han_readings.tsv').read_text(encoding='utf-8').splitlines()
        for token in line.split('\t')[1:] if token.isascii() and token.isalpha()}
    syllables|={'nv','lv','nve','lve','jv','qv','xv','jve','qve','xve','jvn','qvn','xvn'}
    def valid(raw):
        def segment(s):
            reachable={0}
            for end in range(1,len(s)+1):
                if any(start in reachable and s[start:end] in syllables for start in range(max(0,end-6),end)):reachable.add(end)
            return len(s) in reachable
        return all(part and segment(part) for part in raw.split("'"))
    def first(row):return row['candidates'][0]['text'] if row['candidates'] else ''
    def override(row):return manual.get(row['profile'],{}).get(row['case']['id'],{})
    def ifly_first(row):return override(row).get('top1',row['ocr']['top1'])
    clean_ifly={x['case']['clean']:ifly_first(x) for x in observed.values() if x['case']['family']=='clean'}
    clean_native={x['case']['clean']:first(x) for x in native.values() if x['case']['family']=='clean'}
    table=[]
    for key,x in observed.items():
        y=native.get(key)
        if y is None or x['case']!=y['case']:raise ValueError('Corpus/id mismatch')
        case=x['case'];target=case['target'];left=ifly_first(x)
        needs_review=x['ocr']['needsReview'] and not override(x)
        before=case.get('before','');after=case.get('after','');returned=x.get('afterHostText','')
        disposition='not-tested'
        if x.get('acceptedWith')=='enter':
            if returned==before+case['raw']+after:disposition='exact'
            elif "'" in case['raw'] and returned==before+case['raw'].replace("'",'')+after:disposition='delimiters-elided'
            elif not before and not after and returned and len(returned)<len(case['raw']) and case['raw'].startswith(returned):disposition='prefix-shortened'
            else:disposition='other'
        table.append(dict(id=key,family=case['family'],raw=case['raw'],target=target,
            fullySegmentable=valid(case['raw']),iflyTop1=left,iflyNeedsReview=needs_review,nativeTop1=first(y),
            iflyProfile=x['profile'],iflyPreedit=x['ocr']['preedit'],
            iflyRawReturnVerified=disposition=='exact',iflyReturnDisposition=disposition,
            iflyReturnedHost=returned,
            iflyUnexpectedHostWrite=x['hostText']!=case.get('before','')+case.get('after',''),
            iflyHostText=x['hostText'],
            iflyTargetHit=bool(target and target==left),nativeTargetHit=bool(target and target==first(y)),
            nativeTop5Hit=bool(target and target in [c['text'] for c in y['candidates'][:5]]),
            iflyMatchesOwnClean=bool(case['clean'] in clean_ifly and left==clean_ifly[case['clean']]),
            nativeMatchesOwnClean=bool(case['clean'] in clean_native and first(y)==clean_native[case['clean']]),
            nativeRawCommit=y['rawCommit'],nativeTop8=json.dumps([c['text'] for c in y['candidates']],ensure_ascii=False)))
    with (args.output/'comparison.csv').open('w',encoding='utf-8-sig',newline='') as f:
        w=csv.DictWriter(f,fieldnames=list(table[0]));w.writeheader();w.writerows(table)
    summary={}
    for family in dict.fromkeys(x['family'] for x in table):
        rows=[x for x in table if x['family']==family]
        summary[family]=dict(cases=len(rows),iflyNeedsReview=sum(x['iflyNeedsReview'] for x in rows),
            iflyTargetTop1=sum(x['iflyTargetHit'] for x in rows),nativeTargetTop1=sum(x['nativeTargetHit'] for x in rows),
            nativeTargetTop5=sum(x['nativeTop5Hit'] for x in rows),
            iflyOwnCleanTop1=sum(x['iflyMatchesOwnClean'] for x in rows),nativeOwnCleanTop1=sum(x['nativeMatchesOwnClean'] for x in rows))
    split={}
    for segmentable in [False,True]:
        rows=[x for x in table if x['family'] in MUTATIONS and x['fullySegmentable']==segmentable]
        split['segmentable' if segmentable else 'not_fully_segmentable']=dict(cases=len(rows),
            iflyTargetTop1=sum(x['iflyTargetHit'] for x in rows),nativeTargetTop1=sum(x['nativeTargetHit'] for x in rows),
            iflyOwnCleanTop1=sum(x['iflyMatchesOwnClean'] for x in rows),nativeOwnCleanTop1=sum(x['nativeMatchesOwnClean'] for x in rows))
    (args.output/'summary.json').write_text(json.dumps(dict(cases=len(table),families=summary,mutationSplits=split,
        iflyProfiles={profile:sum(x['iflyProfile']==profile for x in table) for profile in dict.fromkeys(x['iflyProfile'] for x in table)},
        rawReturnsVerified=sum(x['iflyRawReturnVerified'] for x in table),
        rawReturnDispositions={kind:sum(x['iflyReturnDisposition']==kind for x in table) for kind in dict.fromkeys(x['iflyReturnDisposition'] for x in table)},
        caveats=['Fixed 14-anchor mutation corpus, not population accuracy.',
                 'A first-candidate hit is not proof that selection consumes the full spelling.',
                 'Native private-schema output is not the complete application candidate pipeline.',
                 'Fully segmentable is an offline reading-table classification, not the iFlytek internal parser.']),ensure_ascii=False,indent=2)+'\n',encoding='utf-8')
    print(json.dumps(dict(cases=len(table),unreviewed=sum(x['iflyNeedsReview'] for x in table)),ensure_ascii=True))

if __name__=='__main__':main()
