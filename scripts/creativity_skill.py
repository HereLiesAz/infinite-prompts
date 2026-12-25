"""Build the otherwise skill from this repository, so the skill cannot drift from the app.

The skill's runtime is the same compiled Kotlin module the PWA calls; its data files are the ones in
creativity/data; the selection rule is the app's own (app/creativity.mjs, copied). The only thing built
here that the app does not ship is vectors.tsv: MiniLM vectors for every library and app concept, so the
skill can rank with a cosine term and never needs a model at run time.

    python3 scripts/creativity_skill.py build --output build/otherwise [--encoder-dir DIR] [--runtime-dir DIR]

--encoder-dir holds model.onnx and tokenizer.json of all-MiniLM-L6-v2 when the pinned upstream host is not
reachable; vectors.json then records the digests and whether the weights are the repository's pinned file.
--runtime-dir reuses an already compiled runtime (a folder of .mjs files) instead of running Gradle.
"""
import argparse
import json
import shutil
import sys
import tempfile
import zipfile
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(Path(__file__).resolve().parent))
DATA = ROOT / "creativity" / "data"
SKILL = ROOT / "creativity" / "skill"
DATA_FILES = ["library.tsv", "definitions.tsv", "lexicon.tsv", "swow-words.tsv", "idioms.tsv", "norms.tsv"]
APP_FILES = ["creativity.mjs", "creativity-data.mjs", "feedback.mjs"]


try:
    from output_guard import check_output
except ImportError:  # imported as scripts.creativity_skill
    from scripts.output_guard import check_output


def concept_ids():
    """Every non-bridge concept the skill can rank: the library's and the app's, in file order."""
    ids = []
    for name in ("library.tsv", "app-concepts.tsv"):
        for line in (DATA / name).read_text(encoding="utf-8").splitlines():
            fields = line.split("\t")
            if line and not line.startswith("#") and len(fields) == 4 and fields[1] != "MECHANISM_BRIDGE" and fields[0] not in ids:
                ids.append(fields[0])
    return ids


def build_vectors(references, encoder_dir):
    """Encode every concept with the repository's encoder and write vectors.tsv and vectors.json."""
    from embeddings import build_embeddings
    ids = concept_ids()
    with tempfile.TemporaryDirectory() as tmp:
        build_embeddings(Path(tmp), labels=ids, source_dir=encoder_dir)
        source = (Path(tmp) / "embeddings.mjs").read_text(encoding="utf-8").splitlines()
    metadata = json.loads(source[0].split("=", 1)[1].rstrip(";"))
    rows = json.loads(source[1].split("=", 1)[1].rstrip(";"))
    if [r.split("\t")[0] for r in rows] != ids:
        raise ValueError("Encoder returned a different concept list")
    lines = []
    for row in rows:
        key, raw = row.split("\t")
        lines.append(key + "\t" + ",".join(format(float(x), ".6f") for x in raw.split(",")))
    (references / "vectors.tsv").write_text(
        "# id<TAB>384 comma-separated floats: all-MiniLM-L6-v2 sentence embedding of the concept id (underscores read as spaces), L2-normalized. See vectors.json and NOTICE.md.\n"
        + "\n".join(lines) + "\n", encoding="utf-8")
    metadata["encodedText"] = "concept id with underscores replaced by spaces"
    (references / "vectors.json").write_text(json.dumps(metadata, indent=1) + "\n", encoding="utf-8")


SOURCE_DIRS = (".git", ".github", "android", "app", "creativity/data", "creativity/skill", "creativity/src", "creativity/tests",
               "desktop", "docs", "extension", "scripts", "shared", "tasks", "tests", "vendor")


def is_skill_output(path):
    """An earlier skill build: the bundle's four entries, with a compiled runtime (the source skill has none)."""
    return (path / "SKILL.md").is_file() and (path / "runtime").is_dir() and all(
        e.name in {"SKILL.md", "references", "runtime", "scripts"} for e in path.iterdir())


def build_skill(output, encoder_dir=None, runtime_dir=None):
    output = Path(output).resolve()
    # The output is deleted first: never inside a source directory, and never anything but an earlier skill build.
    for name in SOURCE_DIRS:
        path = ROOT / name
        if output == path or path in output.parents:
            raise ValueError(f"Refusing to replace {output}: it overlaps the source tree at {path}")
    output = check_output(output, is_skill_output)
    if output.exists():
        shutil.rmtree(output)
    (output / "references" / "swow").mkdir(parents=True)
    (output / "runtime" / "app").mkdir(parents=True)
    (output / "scripts").mkdir()
    with tempfile.TemporaryDirectory() as tmp:
        runtime = Path(runtime_dir) if runtime_dir else Path(tmp) / "runtime"
        if not runtime_dir:
            from creativity import build_creativity
            build_creativity(runtime, encode=False)
        for path in runtime.iterdir():
            if path.is_file() and path.suffix in {".mjs", ".js"} and path.name != "embeddings.mjs":
                shutil.copy2(path, output / "runtime" / path.name)
    for name in DATA_FILES:
        shutil.copy2(DATA / name, output / "references" / name)
    shutil.copy2(DATA / "swow" / "edges.tsv", output / "references" / "swow" / "edges.tsv")
    shutil.copy2(SKILL / "references" / "concepts.md", output / "references" / "concepts.md")
    for path in (SKILL / "scripts").iterdir():
        shutil.copy2(path, output / "scripts" / path.name)
    for name in APP_FILES:
        shutil.copy2(ROOT / "app" / name, output / "runtime" / "app" / name)
    shutil.copy2(SKILL / "SKILL.md", output / "SKILL.md")
    (output / "references" / "NOTICE.md").write_text(
        (DATA / "NOTICE.md").read_text(encoding="utf-8") + (SKILL / "NOTICE-vectors.md").read_text(encoding="utf-8"), encoding="utf-8")
    build_vectors(output / "references", encoder_dir)
    return output


def package(directory, archive):
    """Zip the skill folder as <archive> with the folder name at the top, the layout skills use."""
    directory = Path(directory)
    with zipfile.ZipFile(archive, "w", zipfile.ZIP_DEFLATED) as bundle:
        for path in sorted(directory.rglob("*")):
            if path.is_file():
                bundle.write(path, Path("otherwise") / path.relative_to(directory))
    return Path(archive)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__, formatter_class=argparse.RawDescriptionHelpFormatter)
    parser.add_argument("action", choices=["build"])
    parser.add_argument("--output", type=Path, default=ROOT / "build" / "otherwise")
    parser.add_argument("--encoder-dir", type=Path)
    parser.add_argument("--runtime-dir", type=Path)
    parser.add_argument("--archive", type=Path, help="also write a .skill archive")
    args = parser.parse_args()
    built = build_skill(args.output, args.encoder_dir, args.runtime_dir)
    if args.archive:
        package(built, args.archive)
    print(f"Built {built}")
