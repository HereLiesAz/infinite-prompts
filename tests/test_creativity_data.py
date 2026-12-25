"""The committed catalog module must match its sources and keep the pool rules."""
import unittest
from unittest import mock
from pathlib import Path
from scripts import creativity_data

ROOT = Path(__file__).resolve().parents[1]


class CreativityData(unittest.TestCase):
    def test_generated_module_is_current(self):
        self.assertEqual((ROOT / "app" / "creativity-data.mjs").read_text(encoding="utf-8"), creativity_data.render(),
                         "run: python3 scripts/creativity_data.py")

    def test_library_tensions_are_not_in_the_image_pool(self):
        rows, _, _ = creativity_data.build()
        library = {l.split("\t")[0] for l in (ROOT / "creativity/data/library.tsv").read_text(encoding="utf-8").splitlines()
                   if "\tPROBLEM_TENSION\t" in l}
        self.assertFalse(library & {r.split("\t")[0] for r in rows})

    def test_library_hysteresis_mechanism_does_not_replace_the_app_vehicle(self):
        rows, definitions, _ = creativity_data.build()
        roles = {r.split("\t")[0]: r.split("\t")[1] for r in rows}
        self.assertEqual(roles["hysteresis"], "DOMAIN_VEHICLE")
        self.assertEqual(roles["hysteresis (mechanism)"], "MECHANISM_BRIDGE")
        self.assertIn("hysteresis (mechanism)", definitions)

    def test_a_repeated_app_concept_is_rejected(self):
        read = creativity_data.read_rows
        with mock.patch.object(creativity_data, "read_rows",
                               lambda name: read(name) + ([read(name)[-1]] if name == "app-concepts.tsv" else [])):
            with self.assertRaisesRegex(ValueError, "duplicate id"):
                creativity_data.build()

    def test_dataset_size_stays_within_budget(self):
        total = sum(p.stat().st_size for p in (ROOT / "creativity" / "data").rglob("*") if p.is_file())
        self.assertLess(total, 15_000_000)


if __name__ == "__main__":
    unittest.main()
