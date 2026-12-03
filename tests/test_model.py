import io
from pathlib import Path
import tempfile
import unittest
from scripts.model import split_stream, join_file, validate_manifest, FILES, REPO, REV, WEIGHTS

class ModelChunks(unittest.TestCase):
    def test_reconstruction_and_tamper_detection(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            original = b'abcdefghijk'
            entry = split_stream(io.BytesIO(original), root / 'chunks', 4)
            self.assertEqual([p['size'] for p in entry['chunks']], [4, 4, 3])
            join_file(root / 'chunks', root / 'out', entry)
            self.assertEqual((root / 'out').read_bytes(), original)
            (root / 'chunks' / '0001.part').write_bytes(b'zzzz')
            with self.assertRaisesRegex(ValueError, 'Invalid chunk'):
                join_file(root / 'chunks', root / 'out', entry)
            self.assertEqual((root / 'out').read_bytes(), original)
            self.assertFalse((root / 'out.tmp').exists())

    def test_unapproved_weights_rejected(self):
        manifest = {'repo': REPO, 'revision': REV, 'files': {name: {} for name in FILES}}
        manifest['files'][WEIGHTS] = {'size': 123, 'sha256': 'wrong'}
        with self.assertRaisesRegex(ValueError, 'checksum'):
            validate_manifest(manifest)
