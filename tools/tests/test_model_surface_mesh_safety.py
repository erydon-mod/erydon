"""Exercise generated meshes at the joins where individually valid components can still fight."""
import json
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import generate_georgian_arch as georgian
import generate_romanesque_arch as roman
import generate_surface_meshes as mesh
import georgian_alcove_coplanar as alcove


class SurfaceMeshesTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.templates = json.loads((mesh.OUT / "raw.json").read_text(encoding="utf-8"))
        cls.root = mesh.ASSETS / "authoring_models/block"

    def load(self, path):
        model = json.loads(path.read_text(encoding="utf-8-sig"))
        key = path.relative_to(mesh.ASSETS).as_posix()
        if key in self.templates:
            self.assertEqual(self.templates[key]["sha256"], mesh.digest(path))
            model = mesh.apply_raw(model, self.templates[key]["groups"])
            # Assembly code constructs a bounding volume per nonempty element.
            model["elements"] = [e for e in model["elements"] if e["faces"]]
        return model

    def test_arch_assemblies(self):
        for family in ("georgian", "romanesque"):
            models = {path.stem.removeprefix("arch_" + family + "_"): self.load(path)
                      for path in (self.root/"arch"/family).glob("*.json")}
            for width in range(1, 7):
                heights = sorted({1, 2, 3, 4, (2*width+2)//3+2})
                for height in heights:
                    with self.subTest(family=family, width=width, height=height):
                        if family == "georgian":
                            self.assertFalse(mesh.findings(georgian.assembly(models, width, height)))
                        else:
                            build = roman.assembly if width <= 3 else roman.wide_assembly
                            for column_style in (True, False):
                                self.assertFalse(mesh.findings(build(models, width, height, column_style)))

    def test_alcove_assemblies(self):
        models = {p.name: self.load(p) for p in (self.root/"alcove").glob("alcove_georgian_*.json")}
        for width in range(1, 4):
            for height in range(1, 5):
                parts = ["single"] if height == 1 else ["base"] + ["middle"] * (height - 2) + ["top"]
                elements = [alcove._translate(element, column * 16, row * 16)
                            for row, part in enumerate(parts) for column in range(width)
                            for name in alcove.state_children(width, column, part)
                            for element in models[name]["elements"]]
                with self.subTest(width=width, height=height):
                    self.assertFalse(mesh.findings({"elements": elements}))

    def test_staggered_caps_retain_edge_bindings(self):
        plans = json.loads((mesh.OUT/"standard.json").read_text(encoding="utf-8"))
        moves = 0
        for key, plan in plans.items():
            path = mesh.ASSETS/key
            self.assertEqual(mesh.digest(path), plan["sha256"])
            doc = json.loads(path.read_text(encoding="utf-8-sig"))
            for index, axis, start, end in plan.get("moves", []):
                moves += 1
                self.assertLessEqual(abs(start-end), .008 + mesh.GRID)
                matches = [pieces for ids, pieces in plan["groups"] if any(i//6 == index for i in ids)]
                self.assertEqual(1, len(matches))
                for piece in matches[0]:
                    for point in piece:
                        self.assertAlmostEqual(end, point[axis], places=5)
                element = doc["elements"][index]
                self.assertTrue(any(abs(element[k][axis]-start) < mesh.GRID for k in ("from", "to")))
        self.assertGreater(moves, 0)

    def test_materials_culling_and_uv_discontinuities_are_barriers(self):
        def face(x, **properties):
            return {"from": [x, 0, 0], "to": [x+8, 16, 16],
                    "faces": {"north": {"texture": "#stone", **properties}}}
        for change in ({"texture": "#glass"}, {"cullface": "north"},
                       {"uv": [0, 0, 16, 16]}, {"tintindex": 0}, {"rotation": 90}):
            self.assertFalse(list(mesh.candidate_groups({"elements": [face(0), face(8, **change)]}, False)))
        groups = list(mesh.candidate_groups({"elements": [face(0), face(8)]}, False))
        self.assertEqual([([2, 8], 1)], [(ids, len(output)) for ids, output in groups])


if __name__ == "__main__":
    unittest.main()
