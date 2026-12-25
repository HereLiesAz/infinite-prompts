"""Compile the shared Kotlin graph core for the PWA; never use a JS reimplementation."""
import argparse
import hashlib
import os
import re
from pathlib import Path
import shutil
import subprocess
import tempfile
import time
import urllib.request
import zipfile

try:
    from output_guard import check_output
except ImportError:  # imported as scripts.creativity
    from scripts.output_guard import check_output

ROOT = Path(__file__).resolve().parents[1]
MODULE = ROOT / "creativity"
VERSION = "8.10.2"
SHA256 = "31c55713e40233a8303827ceb42ca48a47267a0ad4bab9177123121e71524c26"


def java_environment():
    """Select a supported installed JDK, including GitHub's versioned runner homes.

    Gradle 8.10.2 cannot run on the current hosted runner's default Java 25.
    Keep the admitted generic Pages caller unchanged and select JDK 17/21 here.
    """
    environment = os.environ.copy()
    candidates = [environment.get(f"JAVA_HOME_{version}_{arch}")
                  for version in (17, 21) for arch in ("X64", "ARM64")]
    candidates.append(environment.get("JAVA_HOME"))
    executable = shutil.which("java")
    if executable:
        candidates.append(str(Path(executable).resolve().parent.parent))
    for home in dict.fromkeys(filter(None, candidates)):
        java = Path(home) / "bin" / ("java.exe" if os.name == "nt" else "java")
        if not java.is_file():
            continue
        try:
            version = subprocess.check_output([str(java), "-version"], stderr=subprocess.STDOUT, text=True, timeout=15)
        except (OSError, subprocess.SubprocessError):
            continue
        match = re.search(r'version "(\d+)(?:[."]|$)', version)
        if match and int(match.group(1)) in (17, 21):
            environment["JAVA_HOME"] = str(Path(home).resolve())
            environment["PATH"] = str(java.parent) + os.pathsep + environment.get("PATH", "")
            print(f"Using Java {match.group(1)} from {environment['JAVA_HOME']}")
            return environment
    raise RuntimeError("Install JDK 17 or 21 and set JAVA_HOME; Gradle 8.10.2 does not support the runner's Java 25.")


def run_gradle(args, environment):
    """Retry only dependency resolution failures with transient HTTP statuses.

    Preserve diagnostics and the final exit status. Compilation and test failures
    are not retried, and versions/checksums are never relaxed.
    """
    for attempt in range(3):
        result = subprocess.run(args, env=environment, stdout=subprocess.PIPE,
                                stderr=subprocess.STDOUT, text=True, errors="replace")
        print(result.stdout, end="", flush=True)
        if result.returncode == 0:
            return
        transient = ("Could not resolve" in result.stdout and
                     re.search(r"Received status code (429|502|503|504) from server", result.stdout))
        if not transient or attempt == 2:
            result.check_returncode()
        delay = (15, 45)[attempt]
        print(f"Transient Gradle dependency failure; retrying in {delay} seconds.", flush=True)
        time.sleep(delay)


def is_runtime_output(path):
    """An earlier runtime build: ES modules, index.mjs among them, plus at most the data folder."""
    entries = list(path.iterdir())
    return (path / "index.mjs").is_file() and all(
        e.name == "data" if e.is_dir() else e.suffix in {".mjs", ".js"} for e in entries)


def build_creativity(destination, test=False, encode=True):
    """Use a checksum-pinned Gradle distribution and stage the compiled ES module."""
    destination = check_output(destination, is_runtime_output)  # before the slow compile
    environment = java_environment()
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
        run_gradle([*args, "compileProductionExecutableKotlinJs", *(["jvmTest", "compileKotlinWasmJs"] if test else [])], environment)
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
            (stage / "index.mjs").write_text(f'export {{ rankAssociations, imageSynthesisInstruction, synthesisInstructionFor, synthesisPromptFor, parseConceptRows, synthesisContextFor, synthesisPromptWithContext, AssociationIndex }} from "./{entry.name}";\n')
        # The SWOW graph the concept explorer reads lazily (see docs/DATASETS.md for its terms).
        (stage / "data").mkdir()
        shutil.copy2(MODULE / "data" / "swow" / "edges.tsv", stage / "data" / "swow-edges.tsv")
        if encode:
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
