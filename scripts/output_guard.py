"""Refuse to delete anything a build did not write. Both builders replace their output directory."""
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]


def check_output(output, is_previous_build):
    """Return the resolved output path, or raise if replacing it could destroy something else.

    Allowed: a path that does not exist, an empty directory, or a directory that is_previous_build
    recognises. Never the repository, one of its ancestors, or its git directory.
    """
    output = Path(output).resolve()
    if output == ROOT or output in ROOT.parents or output == ROOT / ".git" or ROOT / ".git" in output.parents:
        raise ValueError(f"Refusing to replace {output}: it contains the source tree")
    if output.exists() and not (output.is_dir() and (not any(output.iterdir()) or is_previous_build(output))):
        raise ValueError(f"Refusing to replace {output}: it is not an earlier build output")
    return output
