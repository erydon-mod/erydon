"""Inventory-only window geometry must never sample a neighbouring atlas sprite."""

import json
import sys
import unittest
from pathlib import Path


ROOT = Path(__file__).resolve().parents[2]
sys.path.insert(0, str(ROOT / "tools"))
from model_geometry_common import default_face_uv


class GeorgianWindowIconSafetyTest(unittest.TestCase):
    def test_every_material_icon_resolves_to_sprite_safe_authored_faces(self):
        assets = ROOT / "src/main/resources/assets/erydon/models"
        children = sorted((assets / "block/window/french_georgian").glob("*_window_french_georgian_icon*.json"))
        self.assertEqual(81, len(children))
        for child in children:
            model = json.loads(child.read_text(encoding="utf-8"))
            seen = set()
            while "elements" not in model:
                parent = model["parent"]
                self.assertNotIn(parent, seen, str(child))
                seen.add(parent)
                namespace, relative = parent.split(":", 1)
                self.assertEqual("erydon", namespace)
                model = json.loads((assets / (relative + ".json")).read_text(encoding="utf-8"))
            self.assertTrue(model["elements"], str(child))
            for index, element in enumerate(model["elements"]):
                for direction, face in element["faces"].items():
                    uv = face.get("uv", default_face_uv(element, direction))
                    self.assertTrue(all(0 <= value <= 16 for value in uv),
                                    f"{child.name} element {index} {direction}: {uv}")


if __name__ == "__main__":
    unittest.main()
