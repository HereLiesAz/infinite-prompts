"""Neither builder may delete a directory it did not write."""
import tempfile
import unittest
from pathlib import Path
from unittest import mock
from scripts import creativity, creativity_skill

ROOT = Path(__file__).resolve().parents[1]


class OutputGuard(unittest.TestCase):
    def refused(self, build, path):
        with mock.patch("shutil.rmtree", side_effect=AssertionError(f"would delete {path}")):
            with self.assertRaisesRegex(ValueError, "Refusing", msg=str(path)):
                build(path)

    def test_neither_builder_replaces_source_directories(self):
        for name in (".", "app", "docs", "android", "shared", "desktop", "vendor", "tests", "creativity/src", "creativity/skill"):
            self.refused(creativity_skill.build_skill, ROOT / name)
            self.refused(lambda p: creativity.build_creativity(p, encode=False), ROOT / name)
        self.refused(creativity_skill.build_skill, ROOT / "docs" / "new")

    def test_an_unrelated_directory_is_kept_and_an_earlier_build_is_replaceable(self):
        with tempfile.TemporaryDirectory() as tmp:
            other = Path(tmp) / "other"
            other.mkdir()
            (other / "notes.txt").write_text("keep", encoding="utf-8")
            self.refused(creativity_skill.build_skill, other)
            self.assertFalse(creativity.is_runtime_output(other))
            (other / "notes.txt").unlink()
            (other / "index.mjs").write_text("", encoding="utf-8")
            (other / "data").mkdir()
            self.assertTrue(creativity.is_runtime_output(other))


if __name__ == "__main__":
    unittest.main()
