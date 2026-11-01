"""The association build must work with both slim and model-enabled Rime packs."""
from pathlib import Path
import hashlib
import json
import shutil
import subprocess
import sys
import tempfile
import unittest

SCRIPT = Path(__file__).resolve().parents[1] / 'prepare_associations.py'


class AssociationPreparationTest(unittest.TestCase):
    def run_fixture(self, grammar, corrupt_dictionary=False):
        with tempfile.TemporaryDirectory(prefix='lanxin-association-test-') as folder:
            root = Path(folder)
            tools = root / 'tools'; tools.mkdir()
            shutil.copyfile(SCRIPT, tools / SCRIPT.name)
            assets = root / 'app/src/main/assets'
            dictionaries = assets / 'rime/cn_dicts'; dictionaries.mkdir(parents=True)
            corpus = '测试\tce shi\t100\n测试词\tce shi ci\t60\n'.encode('utf-8')
            source = dictionaries / 'fixture.dict.yaml'; source.write_bytes(corpus)
            digest = hashlib.sha256(corpus).hexdigest()
            grammar_bytes = b'\xff\x80\x00\xd8binary-octagram'
            if grammar is not None:
                (assets / 'rime/fixture.gram').write_bytes(grammar_bytes)
            readings = '额外\textra\t999\n'.encode('utf-8')
            (assets / 'rime/han_readings.tsv').write_bytes(readings)
            manifest = {'revision': 'synthetic-fixture', 'files': {
                'cn_dicts/fixture.dict.yaml': '0' * 64 if corrupt_dictionary else digest,
                'fixture.gram': hashlib.sha256(grammar_bytes).hexdigest(),
                'han_readings.tsv': hashlib.sha256(readings).hexdigest(),
            }}
            (assets / 'rime/PACK.json').write_text(json.dumps(manifest), encoding='utf-8')
            (assets / 'associations.tsv').write_bytes(b'previous-output')
            result = subprocess.run([sys.executable, str(tools / SCRIPT.name)], cwd=root, capture_output=True)
            output = (assets / 'associations.tsv').read_bytes()
            if corrupt_dictionary:
                self.assertNotEqual(0, result.returncode)
                self.assertIn(b'Dictionary checksum mismatch', result.stderr)
                self.assertEqual(b'previous-output', output)
                return
            self.assertEqual(0, result.returncode, result.stderr.decode('utf-8', errors='replace'))
            prepared = json.loads((assets / 'association-pack.json').read_text(encoding='utf-8'))
            self.assertEqual({'cn_dicts/fixture.dict.yaml': digest}, prepared['sourceFiles'])
            self.assertEqual(hashlib.sha256(output).hexdigest(), prepared['sha256'])
            self.assertIn('测\t试', output.decode('utf-8'))
            self.assertNotIn('额外', output.decode('utf-8'))

    def test_slim_pack_does_not_require_the_downloadable_grammar(self):
        self.run_fixture(None)

    def test_binary_grammar_is_not_decoded_as_dictionary_text(self):
        self.run_fixture(True)

    def test_dictionary_checksum_failure_keeps_the_previous_output(self):
        self.run_fixture(None, corrupt_dictionary=True)


if __name__ == '__main__':
    unittest.main()
