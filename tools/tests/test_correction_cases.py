"""The audit's advertised coverage must match its deterministic synthetic fixtures."""
import importlib.util
import json
from pathlib import Path
import unittest

ROOT=Path(__file__).resolve().parents[2]
spec=importlib.util.spec_from_file_location('correction_cases',ROOT/'tools/correction_cases.py')
module=importlib.util.module_from_spec(spec);spec.loader.exec_module(module)

class CorrectionCorpusTest(unittest.TestCase):
    def test_independent_regression_anchors_and_checked_asset(self):
        spec=importlib.util.spec_from_file_location('correction_regression_cases',ROOT/'tools/correction_regression_cases.py')
        held=importlib.util.module_from_spec(spec);spec.loader.exec_module(held)
        cases=held.build();self.assertEqual(1229,len(cases));self.assertEqual(cases,held.build())
        self.assertFalse({x.replace("'",'') for x,_ in held.ANCHORS}&{x for x,_ in module.WORDS})
        checked=json.loads((ROOT/'app/src/androidTest/assets/correction-audit/heldout.json').read_text(encoding='utf-8'))
        self.assertTrue(checked['syntheticOnly']);self.assertEqual(cases,checked['cases'])
        self.assertEqual(len(cases),len({x['id'] for x in cases}))
    def test_stable_corpus_and_unique_ids(self):
        cases=module.build()
        self.assertEqual(cases,module.build())
        self.assertEqual(963,len(cases))
        self.assertEqual(26,len({x['family'] for x in cases}))
        self.assertEqual(len(cases),len({x['id'] for x in cases}))
        checked=json.loads((ROOT/'app/src/androidTest/assets/correction-audit/cases.json').read_text(encoding='utf-8'))
        self.assertTrue(checked['syntheticOnly']);self.assertEqual(cases,checked['cases'])

    def test_mutations_represent_their_claimed_edit(self):
        for case in module.build():
            family=case['family'];raw=case['raw'];clean=case['clean'];i=case.get('editAt')
            self.assertTrue(raw and set(raw)<=set("abcdefghijklmnopqrstuvwxyz'"))
            if i is None:continue
            if family=='delete':self.assertEqual(clean[:i]+clean[i+1:],raw)
            elif family=='duplicate':self.assertEqual(clean[:i]+clean[i]+clean[i:],raw)
            elif family=='transpose':self.assertEqual(clean[:i]+clean[i+1]+clean[i]+clean[i+2:],raw)
            elif family=='insert_extra':
                self.assertEqual(len(clean)+1,len(raw));self.assertEqual(clean,raw[:i]+raw[i+1:])
            else:
                self.assertEqual(len(clean),len(raw));self.assertEqual([i],[n for n,(a,b) in enumerate(zip(clean,raw)) if a!=b])

    def test_every_anchor_has_every_error_family(self):
        cases=module.build();families={'neighbor_horizontal','neighbor_diagonal','transpose','delete','duplicate','insert_extra'}
        for clean,_ in module.WORDS:
            self.assertTrue(families<={x['family'] for x in cases if x['clean']==clean})

    def test_t9_controls_are_the_declared_spelling(self):
        data=json.loads((ROOT/'app/src/androidTest/assets/correction-audit/interactions.json').read_text(encoding='utf-8'))
        cases={x['id']:x for x in data['cases']}
        keys={c:str(i) for i,row in enumerate(['abc','def','ghi','jkl','mno','pqrs','tuv','wxyz'],2) for c in row}
        for identifier,pinyin in [('0036','nihao'),('0037','shengqi'),('0038','zenmele'),('0039','pengyou'),('0043','kan'),('0044','woshi')]:
            self.assertEqual(''.join(keys[c] for c in pinyin),cases[identifier]['raw'])
        for identifier in ['0040','0041','0042']:
            self.assertEqual('64426',cases[identifier]['clean'])

    def test_length_boundary_has_a_terminal_sentinel(self):
        data=json.loads((ROOT/'app/src/androidTest/assets/correction-audit/interactions.json').read_text(encoding='utf-8'))
        cases=[x for x in data['cases'] if x['family']=='length_boundary']
        self.assertEqual([61,62,63,64,65,129],[len(x['raw']) for x in cases])
        for case in cases:
            self.assertTrue(case['raw'].endswith('k'))
            self.assertEqual(1,case['raw'].count('k'))

if __name__=='__main__':unittest.main()
