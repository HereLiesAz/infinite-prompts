import tempfile
import unittest
from pathlib import Path
from scripts.evaluate_art import ARMS, CRITERIA, embedding_metrics, image_inventory, hashes, review, summarize


class ArtStudy(unittest.TestCase):
    def test_known_vector_distances(self):
        result = embedding_metrics([[1, 0], [0, 1], [-1, 0]], [1, 0])
        self.assertAlmostEqual(result["imageCosineDistance"], 4 / 3)
        self.assertAlmostEqual(result["textImageCosine"], 0)
        with self.assertRaises(ValueError):
            embedding_metrics([[0, 0], [1, 0]], [1, 0])

    def test_blind_review_and_failed_slot_denominators(self):
        with tempfile.TemporaryDirectory() as tmp:
            root = Path(tmp)
            packet = {"schema": 1, "study": "trial", "seeds": [11, 22], "suffix": "Fixed.",
                      "provider": "local", "version": "v1", "settings": {"steps": 20},
                      "prompts": [{"id": "abc", "core": "A <premise>.", "prompt": "A <premise>. Fixed."}]}
            (root / "abc").mkdir()
            for seed in packet["seeds"]:
                (root / "abc" / f"{seed}.png").write_bytes(str(seed).encode())
            inventory = image_inventory(packet, root)
            output = root / "review.html"
            review(packet, inventory, output)
            page = output.read_text()
            self.assertIn("A &lt;premise&gt;.", page)
            self.assertNotIn("graph-preferences", page)
            key = {"schema": 1, "study": "trial", "plannedPerArm": 1,
                   "assignments": [{"id": "abc", "arm": "grammar", "slot": 1}],
                   "failures": [{"id": f"failure-{i}", "arm": arm, "slot": 1} for i, arm in enumerate(ARMS[1:])]}
            ratings = {"schema": 1, "study": "trial", "reviewerKind": "human", "seeds": [11, 22],
                       "hashes": hashes(inventory), "rows": [{"id": "abc", "ratings": dict.fromkeys(CRITERIA, 4), "wouldDownload": [22]}]}
            result = summarize(packet, inventory, key, ratings)
            self.assertEqual(result["arms"]["grammar"]["keepIntentRate"], .5)
            self.assertEqual(result["arms"]["grammar"]["humanMeans"]["coherence"], 4)
            self.assertEqual(result["arms"]["lfm"]["failed"], 1)
            self.assertIsNone(result["arms"]["lfm"]["keepIntentRate"])
            (root / "abc" / "11.png").write_bytes(b"changed")
            with self.assertRaisesRegex(ValueError, "hashes"):
                summarize(packet, image_inventory(packet, root), key, ratings)
            (root / "abc" / "22.jpg").write_bytes(b"second")
            with self.assertRaisesRegex(ValueError, "exactly one"):
                image_inventory(packet, root)
