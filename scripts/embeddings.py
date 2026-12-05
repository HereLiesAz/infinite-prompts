"""Generate genuine sentence embeddings for the public, curated concept catalog.

The encoder and its Python environment are build-only. No prompt, rating or
browser data is accepted. Only the resulting vectors are published.
"""
import hashlib
import json
from pathlib import Path
import subprocess
import sys
import tempfile
import urllib.request
import venv

ROOT = Path(__file__).resolve().parents[1]
MODEL = "sentence-transformers/all-MiniLM-L6-v2"
REVISION = "8b3219a92973c328a8e22fadcfa821b5dc75636a"
WEIGHT_SHA = "c01c3fb6f89996e15c1cb92ea3fa9cc3c76e9f385ed0b88ca71aebfad2be1547"
DIMENSION = 384
REQUIREMENTS = ("numpy==2.2.6", "onnxruntime==1.32.0", "tokenizers==0.23.3")


def curated_labels():
    """Read the app's single source of truth, not a copied vocabulary."""
    source = (
        "import {CONCEPT_ROWS} from './app/creativity.mjs';"
        "console.log(JSON.stringify(CONCEPT_ROWS.map(x=>x.split('\\t'))"
        ".filter(x=>x[1]!=='MECHANISM_BRIDGE').map(x=>x[0])));"
    )
    labels = json.loads(subprocess.check_output(
        ["node", "--input-type=module", "-e", source], cwd=ROOT, text=True
    ))
    if not labels or len(labels) != len(set(labels)):
        raise ValueError("Invalid concept catalog")
    return labels


def download(name, target, expected=None):
    """Fetch an immutable upstream revision, checking its published weight digest."""
    digest = hashlib.sha256()
    url = f"https://huggingface.co/{MODEL}/resolve/{REVISION}/{name}"
    with urllib.request.urlopen(url, timeout=120) as response, target.open("wb") as out:
        while block := response.read(1024 * 1024):
            digest.update(block)
            out.write(block)
    actual = digest.hexdigest()
    if expected is not None and actual != expected:
        raise ValueError(f"Digest mismatch: {name}")
    return actual


def build_embeddings(destination, labels=None, source_dir=None):
    """Build the vectors in an isolated dependency environment; publish no encoder.

    By default the labels are the app catalog and the encoder files are the pinned upstream revision.
    The otherwise skill passes its own labels and may pass source_dir (a folder holding model.onnx and
    tokenizer.json from another export of the same checkpoint); the metadata then records the digests
    and whether the weights are the pinned file.
    """
    destination = Path(destination)
    with tempfile.TemporaryDirectory() as tmp:
        work = Path(tmp)
        labels = list(labels) if labels is not None else curated_labels()
        (work / "labels.json").write_text(json.dumps(labels), encoding="utf-8")
        if source_dir is None:
            weight_sha = download("onnx/model.onnx", work / "model.onnx", WEIGHT_SHA)
            tokenizer_sha = download("tokenizer.json", work / "tokenizer.json")
        else:
            source = Path(source_dir)
            for name in ("model.onnx", "tokenizer.json"):
                (work / name).write_bytes((source / name).read_bytes())
            weight_sha = hashlib.sha256((work / "model.onnx").read_bytes()).hexdigest()
            tokenizer_sha = hashlib.sha256((work / "tokenizer.json").read_bytes()).hexdigest()
        env = work / "venv"
        venv.EnvBuilder(with_pip=True).create(env)
        python = env / ("Scripts/python.exe" if sys.platform == "win32" else "bin/python")
        subprocess.run([str(python), "-m", "pip", "install", "--disable-pip-version-check",
                        "--only-binary=:all:", *REQUIREMENTS], check=True)
        result = subprocess.check_output(
            [str(python), str(Path(__file__).resolve()), "--encode", str(work)], text=True
        )
        vectors = json.loads(result)
        if len(vectors) != len(labels) or any(len(v) != DIMENSION for v in vectors):
            raise ValueError("Invalid encoder output shape")
        metadata = {"model": MODEL, "revision": REVISION, "dimension": DIMENSION,
                    "weightsSha256": weight_sha, "tokenizerSha256": tokenizer_sha}
        if source_dir is not None:
            metadata["pinnedWeights"] = weight_sha == WEIGHT_SHA
            if not metadata["pinnedWeights"]:
                metadata["revision"] = "not the pinned upstream file: an export of the same checkpoint supplied by the caller"
        rows = [label + "\t" + ",".join(format(x, ".9g") for x in vector)
                for label, vector in zip(labels, vectors, strict=True)]
        destination.mkdir(parents=True, exist_ok=True)
        (destination / "embeddings.mjs").write_text(
            "export const embeddingMetadata=" + json.dumps(metadata) + ";\n"
            "export const embeddingRows=" + json.dumps(rows, separators=(",", ":")) + ";\n",
            encoding="utf-8")
        print(f"Encoded {len(rows)} curated concepts with {MODEL}@{REVISION} ({DIMENSION} dimensions).")


def encode(work):
    """Run the real ONNX encoder, pooling token outputs only when needed, then L2 normalize."""
    import numpy as np
    import onnxruntime as ort
    from tokenizers import Tokenizer

    labels = json.loads((work / "labels.json").read_text(encoding="utf-8"))
    tokenizer = Tokenizer.from_file(str(work / "tokenizer.json"))
    tokenizer.enable_truncation(max_length=256)
    tokenizer.enable_padding(pad_id=tokenizer.token_to_id("[PAD]"), pad_token="[PAD]")
    options = ort.SessionOptions()
    options.intra_op_num_threads = 2
    session = ort.InferenceSession(str(work / "model.onnx"), sess_options=options,
                                   providers=["CPUExecutionProvider"])
    input_names = {i.name for i in session.get_inputs()}
    output_names = {o.name for o in session.get_outputs()}
    output = next((name for name in ("sentence_embedding", "sentence_embeddings", "last_hidden_state", "token_embeddings") if name in output_names), None)
    if output is None:
        raise ValueError(f"Unexpected ONNX outputs: {sorted(output_names)}")
    print(f"Encoder output: {output}", file=sys.stderr)

    def batch(texts):
        encoded = tokenizer.encode_batch(texts)
        inputs = {
            "input_ids": np.array([e.ids for e in encoded], dtype=np.int64),
            "attention_mask": np.array([e.attention_mask for e in encoded], dtype=np.int64),
            "token_type_ids": np.array([e.type_ids for e in encoded], dtype=np.int64),
        }
        hidden = session.run([output], {k: v for k, v in inputs.items() if k in input_names})[0]
        mask = inputs["attention_mask"][..., None]
        if output in ("sentence_embedding", "sentence_embeddings"):
            if hidden.shape != (len(texts), DIMENSION):
                raise ValueError(f"Unexpected sentence embedding shape: {hidden.shape}")
            means = hidden.astype(np.float64)
        else:
            if hidden.shape != (*mask.shape[:2], DIMENSION):
                raise ValueError(f"Unexpected token embedding shape: {hidden.shape}")
            means = (hidden.astype(np.float64) * mask).sum(axis=1) / mask.sum(axis=1)
        norms = np.linalg.norm(means, axis=1, keepdims=True)
        if not np.isfinite(means).all() or (norms <= 0).any():
            raise ValueError("Non-finite or empty encoder result")
        return means / norms

    # Independent semantic smoke test, not generated by the ranking formula.
    check = batch(["A dog is running through a field.", "A dog runs in a meadow.",
                   "A legal contract governs property ownership."])
    if float(check[0] @ check[1]) <= float(check[0] @ check[2]) + 0.15:
        raise ValueError("Encoder failed the related/unrelated sentence check")
    # Library ids use underscores (surge_then_lull); the encoder reads them as words.
    texts = [label.replace("_", " ") for label in labels]
    vectors = np.concatenate([batch(texts[i:i + 16]) for i in range(0, len(texts), 16)])
    if not np.isfinite(vectors).all():
        raise ValueError("Non-finite vector")
    print(json.dumps(vectors.tolist(), allow_nan=False))


if __name__ == "__main__":
    if len(sys.argv) != 3 or sys.argv[1] != "--encode":
        raise SystemExit("Internal encoder; run npm run build:creativity")
    encode(Path(sys.argv[2]))
