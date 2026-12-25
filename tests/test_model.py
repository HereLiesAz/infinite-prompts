import io
from pathlib import Path
import tempfile
import unittest
import copy
import json
from unittest import mock
from scripts import model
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

    def test_committed_manifest_passes_and_any_edit_to_it_fails(self):
        manifest = json.loads((model.VENDOR / 'manifest.json').read_text())
        validate_manifest(manifest)
        for name in FILES:
            edited = copy.deepcopy(manifest)
            edited['files'][name]['sha256'] = '0' * 64
            with self.assertRaisesRegex(ValueError, 'checksum', msg=name):
                validate_manifest(edited)
        for edit in (lambda m: m.update(revision='0' * 40), lambda m: m['files'].pop('config.json'),
                     lambda m: m['files'].update({'extra.json': {}})):
            edited = copy.deepcopy(manifest)
            edit(edited)
            with self.assertRaisesRegex(ValueError, 'revision or file set'):
                validate_manifest(edited)

    def test_truncated_download_is_refused(self):
        with tempfile.TemporaryDirectory() as temp:
            with self.assertRaisesRegex(ValueError, 'Truncated'):
                split_stream(io.BytesIO(b'x' * 100), Path(temp), expected_size=1000)

    def test_build_enforces_the_published_size_limit(self):
        with tempfile.TemporaryDirectory() as temp:
            root = Path(temp)
            runtime = root / 'node_modules/@huggingface/transformers/dist'
            runtime.mkdir(parents=True)
            (runtime / 'transformers.web.min.js').write_text('x' * 64)
            (root / 'app').mkdir()
            (root / 'vendor').mkdir()
            (root / 'vendor' / 'manifest.json').write_text('{}')
            with mock.patch.multiple(model, ROOT=root, VENDOR=root / 'vendor', LIMIT=8, assemble=mock.DEFAULT), \
                    mock.patch.dict('sys.modules', {'creativity': mock.Mock(), 'browser': mock.Mock()}):
                with self.assertRaisesRegex(SystemExit, 'exceeds'):
                    model.build()
            self.assertFalse((root / 'dist').exists())


if __name__ == '__main__':
    unittest.main()

