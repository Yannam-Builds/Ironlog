import hashlib
import json
import tempfile
import unittest
from pathlib import Path
from verify_replay_assets import verify_assets


class ReplayAssetVerificationTest(unittest.TestCase):
    def fixture(self, base):
        root = Path(base) / 'replay'
        root.mkdir()
        content = {'replay.html': b'<html>player</html>', 'player.js': b'player', 'LICENSE-maplibre.txt': b'license'}
        for name, data in content.items():
            (root / name).write_bytes(data)
        manifest = {'protocolVersion': 1, 'sourceDigest': 'a' * 64,
                    'files': {name: hashlib.sha256(data).hexdigest() for name, data in content.items()}}
        (root / 'manifest.json').write_text(json.dumps(manifest), encoding='utf-8')
        return root, manifest

    def test_accepts_exact_packaged_bytes_without_sibling_checkout(self):
        with tempfile.TemporaryDirectory(prefix='ironlog-replay-') as base:
            root, manifest = self.fixture(base)
            self.assertEqual(manifest, verify_assets(root))

    def test_rejects_tampering_missing_and_unlisted_files(self):
        for mutation in ('tamper', 'missing', 'extra'):
            with tempfile.TemporaryDirectory(prefix='ironlog-replay-') as base:
                root, _ = self.fixture(base)
                if mutation == 'tamper': (root / 'player.js').write_bytes(b'changed')
                if mutation == 'missing': (root / 'player.js').unlink()
                if mutation == 'extra': (root / 'extra.js').write_bytes(b'unknown')
                with self.assertRaises(ValueError): verify_assets(root)

    def test_rejects_manifest_traversal_and_unknown_protocol(self):
        for mutation in ('path', 'protocol'):
            with tempfile.TemporaryDirectory(prefix='ironlog-replay-') as base:
                root, manifest = self.fixture(base)
                if mutation == 'path': manifest['files']['../outside'] = 'a' * 64
                else: manifest['protocolVersion'] = 2
                (root / 'manifest.json').write_text(json.dumps(manifest), encoding='utf-8')
                with self.assertRaises(ValueError): verify_assets(root)


if __name__ == '__main__': unittest.main()
