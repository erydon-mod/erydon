from __future__ import annotations

import json
import unittest
from pathlib import Path


REPO_ROOT = Path(__file__).resolve().parents[2]
JAVA_ROOT = REPO_ROOT / "src/main/java/com/oliver/erydon"
ALCOVE_SOURCE = JAVA_ROOT / "block/AlcoveBlock.java"
GEORGIAN_BASE_MODEL = (
    REPO_ROOT
    / "src/main/resources/assets/erydon/authoring_models/block/alcove/alcove_georgian_single_base.json"
)
OFFSET_OIL_BURNER_MODEL = (
    REPO_ROOT / "src/main/resources/assets/erydon/models/block/light/fire/oil_burner_offset.json"
)


class DecorOffsetShapeContractTests(unittest.TestCase):
    def test_all_stones_share_the_checked_fire_models(self) -> None:
        root = OFFSET_OIL_BURNER_MODEL.parent
        for template in ("brazier", "oil_burner", "oil_burner_offset"):
            children = list(root.glob(f"*_{template}.json"))
            self.assertTrue(children, template)
            for child in children:
                model = json.loads(child.read_bytes())
                self.assertNotIn("elements", model, child)
                self.assertEqual(f"erydon:block/light/fire/{template}", model["parent"], child)

    def test_flames_and_oil_decals_are_identifiable_in_each_template(self) -> None:
        for model in ("brazier", "oil_burner", "oil_burner_offset"):
            elements = json.loads((OFFSET_OIL_BURNER_MODEL.parent / f"{model}.json").read_bytes())["elements"]
            flames = [e for e in elements if e["name"] == "fire"]
            self.assertEqual(4, len(flames), model)
            self.assertTrue(all(any(a == b for a, b in zip(e["from"], e["to"])) for e in flames))
            decals = [e for e in elements if len(e["faces"]) == 1]
            self.assertEqual(1, len(decals), model)
            self.assertEqual({"up"}, set(decals[0]["faces"]))
            for part in (e for e in elements if e not in flames + decals):
                self.assertTrue(all(a != b for a, b in zip(part["from"], part["to"])), part)

    def test_georgian_alcove_floor_and_offset_burner_share_zero_height(self) -> None:
        base = json.loads(GEORGIAN_BASE_MODEL.read_text(encoding="utf-8"))
        self.assertEqual([0, 0, 0], base["elements"][0]["from"])
        self.assertEqual([16, 0, 16], base["elements"][0]["to"])
        self.assertEqual({"up", "down"}, set(base["elements"][0]["faces"]))

        offset_burner = json.loads(OFFSET_OIL_BURNER_MODEL.read_text(encoding="utf-8"))
        self.assertEqual(
            0.0,
            min(float(element["from"][1]) for element in offset_burner["elements"]),
        )

        alcove = ALCOVE_SOURCE.read_text(encoding="utf-8")
        self.assertNotIn(
            "cuboidUnits(minX, 0.0, 0.0, maxX, 0.6415, 16.0)",
            alcove,
        )


if __name__ == "__main__":
    unittest.main()
