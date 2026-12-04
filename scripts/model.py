"""Vendor the pinned WebGPU checkpoint as ordinary Git blobs and reconstruct it offline."""
import argparse
import hashlib
import json
from pathlib import Path
import shutil
import tempfile
import urllib.request

ROOT = Path(__file__).resolve().parents[1]
VENDOR = ROOT / 'vendor' / 'lfm3'
REPO = 'daveycodez/LFM3-1.7B-Web-ONNX'
REV = '9cda8fa27706d239b9c58f53a867d398e313b961'
WEIGHTS = 'onnx/model_q4f16.onnx_data'
WEIGHT_SIZE = 900_061_184
WEIGHT_SHA = '22f799fde85e925c979a44e3a7323801095c5cc378a20c66bfc81d15ac7bf79e'
FILES = ('LICENSE', 'README.md', 'config.json', 'generation_config.json', 'chat_template.jinja', 'special_tokens_map.json', 'tokenizer.json', 'tokenizer_config.json', 'onnx/model_q4f16.onnx', WEIGHTS)
CHUNK_SIZE = 48 * 1024 * 1024
LIMIT = 1_000_000_000


def split_stream(source, destination, chunk_size=CHUNK_SIZE):
    """Write bounded blobs and return their ordered lengths and digests."""
    destination.mkdir(parents=True, exist_ok=True)
    chunks, digest, size = [], hashlib.sha256(), 0
    while data := source.read(chunk_size):
        name = f'{len(chunks):04d}.part'
        (destination / name).write_bytes(data)
        chunks.append({'name': name, 'size': len(data), 'sha256': hashlib.sha256(data).hexdigest()})
        digest.update(data)
        size += len(data)
    if not chunks:
        raise ValueError('Empty file')
    return {'chunks': chunks, 'size': size, 'sha256': digest.hexdigest()}


def join_file(source, destination, entry):
    """Verify each blob and the complete file; never leave a corrupt output."""
    destination.parent.mkdir(parents=True, exist_ok=True)
    digest, size = hashlib.sha256(), 0
    temp = destination.with_name(destination.name + '.tmp')
    try:
        with temp.open('wb') as out:
            for i, chunk in enumerate(entry['chunks']):
                name = f'{i:04d}.part'
                if chunk['name'] != name:
                    raise ValueError('Invalid chunk order')
                data = (source / name).read_bytes()
                if len(data) != chunk['size'] or len(data) > CHUNK_SIZE or hashlib.sha256(data).hexdigest() != chunk['sha256']:
                    raise ValueError(f'Invalid chunk: {source / name}')
                out.write(data)
                digest.update(data)
                size += len(data)
        if not size or size != entry['size'] or digest.hexdigest() != entry['sha256']:
            raise ValueError(f'Invalid reconstructed file: {destination}')
        temp.replace(destination)
    finally:
        temp.unlink(missing_ok=True)


def validate_manifest(manifest):
    """Require the exact approved revision, asset set and upstream weight checksum."""
    if manifest['repo'] != REPO or manifest['revision'] != REV or set(manifest['files']) != set(FILES):
        raise ValueError('Unexpected model revision or file set')
    weights = manifest['files'][WEIGHTS]
    if weights['size'] != WEIGHT_SIZE or weights['sha256'] != WEIGHT_SHA:
        raise ValueError('Upstream weights checksum or length differs')


def vendor():
    """Fetch upstream exactly once; keep the license and all tokenizer metadata."""
    if VENDOR.exists():
        raise SystemExit('Vendor directory exists; verify or remove it explicitly before replacing.')
    VENDOR.parent.mkdir(exist_ok=True)
    with tempfile.TemporaryDirectory(dir=VENDOR.parent) as temp:
        path = Path(temp) / 'lfm3'
        manifest = {'repo': REPO, 'revision': REV, 'files': {}}
        for name in FILES:
            print(f'Fetching {name}', flush=True)
            url = f'https://huggingface.co/{REPO}/resolve/{REV}/{name}'
            with urllib.request.urlopen(url, timeout=120) as stream:
                manifest['files'][name] = split_stream(stream, path / name)
        validate_manifest(manifest)
        (path / 'manifest.json').write_text(json.dumps(manifest, indent=2) + '\n')
        path.rename(VENDOR)


def assemble(output):
    """Reconstruct the model from checked-in chunks without contacting upstream."""
    manifest = json.loads((VENDOR / 'manifest.json').read_text())
    validate_manifest(manifest)
    for name in FILES:
        join_file(VENDOR / name, output / name, manifest['files'][name])


def build():
    """Build the static Pages tree; enforce the published size ceiling."""
    dist = ROOT / 'dist'
    runtime = ROOT / 'node_modules' / '@huggingface' / 'transformers' / 'dist'
    if not (runtime / 'transformers.web.min.js').is_file():
        raise SystemExit('Install the pinned Transformers.js runtime first (npm install).')
    if not (VENDOR / 'manifest.json').is_file():
        raise SystemExit('Model blobs missing; run python scripts/model.py vendor and commit vendor/lfm3.')
    with tempfile.TemporaryDirectory(dir=ROOT) as temp:
        stage = Path(temp) / 'site'
        shutil.copytree(ROOT / 'app', stage)
        target = stage / 'runtime'
        target.mkdir()
        # The browser entry and its sibling modules/WASM, not Node builds or source maps.
        for file in runtime.iterdir():
            if file.is_file() and (file.name == 'transformers.web.min.js' or file.suffix in {'.wasm', '.mjs'} or file.name.startswith('ort-') and file.suffix == '.js'):
                shutil.copy2(file, target / file.name)
        package = runtime.parent
        for name in ('LICENSE', 'LICENSE.md', 'NOTICE', 'NOTICE.txt'):
            if (package / name).is_file():
                shutil.copy2(package / name, target / name)
        assemble(stage / 'models' / ('lfm3-' + REV[:7]))
        from creativity import build_creativity
        build_creativity(stage / 'creativity-runtime')
        from browser import build_browser
        build_browser(stage / 'browser-runtime')
        (stage / '.nojekyll').touch()
        size = sum(p.stat().st_size for p in stage.rglob('*') if p.is_file())
        if size > LIMIT:
            raise SystemExit(f'Pages size {size:,} exceeds {LIMIT:,} bytes')
        if dist.exists():
            shutil.rmtree(dist)
        stage.rename(dist)
        print(f'Built {size:,} bytes of {LIMIT:,} allowed.')


if __name__ == '__main__':
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('action', choices=['vendor', 'build'])
    args = parser.parse_args()
    {'vendor': vendor, 'build': build}[args.action]()
