"""The skill builder's inputs and packaging, without compiling the runtime or encoding vectors."""
import tempfile
import unittest
import zipfile
from pathlib import Path
from scripts import creativity_skill

ROOT = Path(__file__).resolve().parents[1]


class CreativitySkill(unittest.TestCase):
    def test_vector_list_covers_the_library_and_the_app_once(self):
        ids = creativity_skill.concept_ids()
        self.assertEqual(len(ids), len(set(ids)))
        library = [l.split("\t")[0] for l in (ROOT / "creativity/data/library.tsv").read_text(encoding="utf-8").splitlines()
                   if l and not l.startswith("#") and "\tMECHANISM_BRIDGE\t" not in l]
        self.assertTrue(set(library) <= set(ids))
        self.assertIn("the necessity of giving up", ids)
        app = [l.split("\t")[0] for l in (ROOT / "creativity/data/app-concepts.tsv").read_text(encoding="utf-8").splitlines()
               if l and not l.startswith("#") and "\tMECHANISM_BRIDGE\t" not in l]
        self.assertTrue(app)
        self.assertTrue(set(app) <= set(ids))
        self.assertNotIn("threshold", ids)

    def test_skill_sources_and_data_exist(self):
        for name in creativity_skill.DATA_FILES:
            self.assertTrue((creativity_skill.DATA / name).is_file(), name)
        for name in ("SKILL.md", "NOTICE-vectors.md", "references/concepts.md", "scripts/rank.mjs", "scripts/select.mjs", "scripts/rank.test.mjs"):
            self.assertTrue((creativity_skill.SKILL / name).is_file(), name)
        for name in creativity_skill.APP_FILES:
            self.assertTrue((ROOT / "app" / name).is_file(), name)

    def test_build_refuses_an_output_that_overlaps_the_source_tree(self):
        for bad in (ROOT, ROOT.parent, creativity_skill.SKILL, creativity_skill.DATA, ROOT / "app", ROOT / "app" / "x"):
            with self.assertRaises(ValueError, msg=str(bad)):
                creativity_skill.build_skill(bad)

    def test_archive_keeps_the_folder_name_at_the_top(self):
        with tempfile.TemporaryDirectory() as tmp:
            folder = Path(tmp) / "x"
            (folder / "references").mkdir(parents=True)
            (folder / "SKILL.md").write_text("s", encoding="utf-8")
            (folder / "references" / "a.tsv").write_text("a", encoding="utf-8")
            archive = creativity_skill.package(folder, Path(tmp) / "otherwise.skill")
            with zipfile.ZipFile(archive) as bundle:
                self.assertEqual(sorted(bundle.namelist()), ["otherwise/SKILL.md", "otherwise/references/a.tsv"])

    def test_skill_documents_every_script_flag(self):
        text = (creativity_skill.SKILL / "SKILL.md").read_text(encoding="utf-8")
        for flag in ("--library", "--anchors", "--vectors", "--swow", "--remote-weight", "--history", "--norms", "--idiom-min", "pick", "record", "vote"):
            self.assertIn(flag, text)


if __name__ == "__main__":
    unittest.main()
