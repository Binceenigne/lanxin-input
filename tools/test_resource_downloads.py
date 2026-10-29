"""Deterministic build-downloader tests; no real network and no Android build."""
import hashlib
import io
import tempfile
import unittest
import urllib.error
from pathlib import Path
from unittest.mock import patch
from fetch_verified import download


class Response(io.BytesIO):
    def __init__(self, data, status=200, headers=None):
        super().__init__(data)
        self.status = status; self.headers = headers or {}; self.url = 'https://fixture.invalid/file'


class ResourceDownloadsTest(unittest.TestCase):
    def setUp(self):
        self.temp = tempfile.TemporaryDirectory(); self.addCleanup(self.temp.cleanup)
        self.dest = Path(self.temp.name) / 'resource.bin'
        self.data = b'official verified public bytes' * 900
        self.digest = hashlib.sha256(self.data).hexdigest()
        self.mirror = 'https://mirror.invalid/file'; self.origin = 'https://origin.invalid/file'

    def fetch(self):
        return download(self.origin, self.dest, self.digest, sources=[self.mirror, self.origin], size=len(self.data))

    def test_http_error_falls_back(self):
        with patch('urllib.request.urlopen', side_effect=[urllib.error.HTTPError(self.mirror, 503, '', {}, None), Response(self.data)]) as network:
            self.fetch(); self.assertEqual(self.data, self.dest.read_bytes()); self.assertEqual(2, network.call_count)

    def test_wrong_digest_mirror_never_installs(self):
        self.dest.write_bytes(b'previous valid install')
        with patch('urllib.request.urlopen', side_effect=[Response(b'x' * len(self.data)), Response(self.data)]):
            self.fetch(); self.assertEqual(self.data, self.dest.read_bytes())

    def test_all_errors_preserve_previous_install(self):
        self.dest.write_bytes(b'previous install')
        with patch('urllib.request.urlopen', side_effect=OSError('offline')):
            with self.assertRaisesRegex(RuntimeError, 'All fixed sources failed'):
                self.fetch()
        self.assertEqual(b'previous install', self.dest.read_bytes())

    def test_process_restart_resumes_verified_manifest_and_range(self):
        import json
        offset = 1234
        Path(str(self.dest) + '.part').write_bytes(self.data[:offset])
        Path(str(self.dest) + '.part.json').write_text(json.dumps({'sha256': self.digest, 'source': self.mirror}))
        response = Response(self.data[offset:], 206, {'Content-Range': f'bytes {offset}-{len(self.data) - 1}/{len(self.data)}'})
        with patch('urllib.request.urlopen', return_value=response) as network:
            self.fetch()
            self.assertEqual(f'bytes={offset}-', network.call_args.args[0].get_header('Range'))
        self.assertEqual(self.data, self.dest.read_bytes())

    def test_range_ignored_restarts_at_zero(self):
        import json
        Path(str(self.dest) + '.part').write_bytes(b'incomplete bytes')
        Path(str(self.dest) + '.part.json').write_text(json.dumps({'sha256': self.digest, 'source': self.mirror}))
        with patch('urllib.request.urlopen', return_value=Response(self.data)):
            self.fetch()
        self.assertEqual(self.data, self.dest.read_bytes())

    def test_invalid_range_uses_clean_fallback(self):
        import json
        Path(str(self.dest) + '.part').write_bytes(self.data[:10])
        Path(str(self.dest) + '.part.json').write_text(json.dumps({'sha256': self.digest, 'source': self.mirror}))
        with patch('urllib.request.urlopen', side_effect=[Response(self.data, 206, {'Content-Range': 'bytes 0-9/10'}), Response(self.data)]):
            self.fetch()
        self.assertEqual(self.data, self.dest.read_bytes())

    def test_offline_never_contacts_network(self):
        with patch('urllib.request.urlopen') as network:
            with self.assertRaisesRegex(RuntimeError, 'not cached'):
                download(self.origin, self.dest, self.digest, offline=True)
            network.assert_not_called()


if __name__ == '__main__':
    unittest.main()
