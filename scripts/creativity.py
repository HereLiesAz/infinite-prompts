"""Compile the shared Kotlin graph core for the PWA; never use a JS reimplementation."""
import argparse
import hashlib
import os
from pathlib import Path
import shutil
import subprocess
import tempfile
import urllib.request
import zipfile

ROOT = Path(__file__).resolve().parents[1]
MODULE = ROOT / "creativity"
VERSION = "8.10.2"
SHA256 = "31c55713e40233a8303827ceb42ca48a47267a0ad4bab9177123121e71524c26"


def build_creativity(destination, test=False):
    """Use a checksum-pinned Gradle distribution and stage the compiled ES module."""
    destination = Path(destination).resolve()
    with tempfile.TemporaryDirectory() as tmp:
        temp = Path(tmp)
        archive = temp / "gradle.zip"
        url = f"https://services.gradle.org/distributions/gradle-{VERSION}-bin.zip"
        digest = hashlib.sha256()
        with urllib.request.urlopen(url, timeout=120) as response, archive.open("wb") as out:
            while block := response.read(1024 * 1024):
                digest.update(block)
                out.write(block)
        if digest.hexdigest() != SHA256:
            raise ValueError("Gradle distribution checksum mismatch")
        with zipfile.ZipFile(archive) as package:
            package.extractall(temp)
        launcher = temp / f"gradle-{VERSION}" / "bin" / ("gradle.bat" if os.name == "nt" else "gradle")
        launcher.chmod(0o755)
        args = [str(launcher), "--no-daemon", "-p", str(MODULE)]
        subprocess.run([*args, "compileProductionExecutableKotlinJs", *(["jvmTest", "compileKotlinWasmJs"] if test else [])], check=True)
        # Kotlin's compiled production executable contains a browser-consumable
        # ES module; do not copy development bundles or node_modules.
        candidates = list((MODULE / "build" / "compileSync" / "js" / "main" / "productionExecutable").rglob("*.mjs"))
        if not candidates:
            candidates = list((MODULE / "build" / "js" / "packages" / "creativity" / "kotlin").glob("*.mjs"))
        entries = [p for p in candidates if "rankAssociations" in p.read_text() and "imageSynthesisInstruction" in p.read_text()]
        if len(entries) != 1:
            raise ValueError(f"Expected one exported Kotlin ES module, found {entries}")
        entry = entries[0]
        stage = temp / "runtime"
        stage.mkdir()
        for path in entry.parent.iterdir():
            if path.is_file() and path.suffix in {".mjs", ".js"}:
                shutil.copy2(path, stage / path.name)
        if entry.name != "index.mjs":
            (stage / "index.mjs").write_text(f'export {{ rankAssociations, imageSynthesisInstruction }} from "./{entry.name}";\n')
        from embeddings import build_embeddings
        build_embeddings(stage)
        destination.parent.mkdir(parents=True, exist_ok=True)
        if destination.exists():
            shutil.rmtree(destination)
        shutil.copytree(stage, destination)


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("action", choices=["build"])
    parser.add_argument("--output", type=Path, default=ROOT / "app" / "creativity-runtime")
    parser.add_argument("--test", action="store_true")
    args = parser.parse_args()
    build_creativity(args.output, args.test)
