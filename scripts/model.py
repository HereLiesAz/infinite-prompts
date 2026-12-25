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
# Length and SHA-256 of every other file at REV, so editing chunks and manifest.json together cannot pass.
PINNED = {
    'LICENSE': (10574, '4d28ca14dedc0b3d0fcc2b3339f0e79931faa33874f3d24f522183a8fc70068c'),
    'README.md': (4489, '78253466153c5cfa535a2be04afb6f183609ae8736986d38e904ac128715146c'),
    'config.json': (1544, 'b992080d190c4588860b8f227b474dac5c21a4d01ead475f6678e1188b0c6878'),
    'generation_config.json': (237, '23f406f9ad41d06f957d72d9d75fb4f39b82fdf72bdf124bc6b05f9df6c405f1'),
    'chat_template.jinja': (12129, 'f45005c50cd2a97329722bf3a2dee9f16c04cdf825a589b280fb7e99e6827818'),
    'special_tokens_map.json': (92, '7946f864cbfb62a1b041bda937244210a1a87f4a6cab3a48b791131b2cd57f88'),
    'tokenizer.json': (3093392, '5c8f855df9c16bf447363f028c9ddb786d04d56ed302b4d36ac1ead3956dbb62'),
    'tokenizer_config.json': (14262, '4e1748d03b2162c6cf5d53b13cd0cf01aae0c98d47a8b99bfb737d7fdc3d1d05'),
    'onnx/model_q4f16.onnx': (298410, 'a7d648f8cae27951cd2acc161af8f49cab5c50de1e97911e46bd73635f16c33f'),
    WEIGHTS: (WEIGHT_SIZE, WEIGHT_SHA),
}
CHUNK_SIZE = 48 * 1024 * 1024
LIMIT = 1_000_000_000


def split_stream(source, destination, chunk_size=CHUNK_SIZE, expected_size=None):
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
    if expected_size is not None and size != expected_size:
        raise ValueError(f'Truncated download: {size} of {expected_size} bytes')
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
    for name in (WEIGHTS, *(n for n in FILES if n != WEIGHTS)):
        entry = manifest['files'][name]
        if (entry.get('size'), entry.get('sha256')) != PINNED[name]:
            raise ValueError(f'Upstream checksum or length differs: {name}')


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
                length = stream.headers.get('Content-Length')
                manifest['files'][name] = split_stream(stream, path / name,
                                                       expected_size=None if length is None else int(length))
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
