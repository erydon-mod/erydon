"""Geometry regressions on the resources the client actually reads."""
import json
import math
from collections import defaultdict
from pathlib import Path
import unittest

from shapely import Polygon, union_all

ASSETS = Path(__file__).resolve().parents[2] / "src/main/resources/assets"
MESHES = ASSETS / "erydon/meshes/carved_stone"
CONTACTS = ASSETS / "erydon/interaction_shapes/carved_stone.json"
ALCOVES = ("alcove_byzantine", "alcove_romanesque")
SPANS = ("single", "left", "right", "triple_left", "triple_center", "triple_right")


def read(path):
    return json.loads(path.read_bytes())


def panels(path):
    for element in read(path)["elements"]:
        for face in element["faces"].values():
            yield face["erydon_vertices"]


def normal(a, b, c, _):
    x, y, z = (b[i] - a[i] for i in range(3))
    u, v, w = (c[i] - a[i] for i in range(3))
    return y * w - z * v, z * u - x * w, x * v - y * u


class CarvedStoneTests(unittest.TestCase):
    def test_panels_have_world_uvs_and_no_overlapping_relief_faces(self):
        paths = sorted(MESHES.glob("*/*.json"))
        self.assertEqual(76, len(paths))
        for path in paths:
            with self.subTest(key=path.relative_to(MESHES)):
                data = read(path)
                self.assertTrue(data["erydon_split_world_uv"])
                self.assertTrue(data["elements"])
                groups = defaultdict(list)
                for element in data["elements"]:
                    (face,) = element["faces"].values()
                    self.assertEqual({"texture", "erydon_vertices"}, set(face))
                    points = face["erydon_vertices"]
                    self.assertTrue(all(math.isfinite(n) for point in points for n in point))
                    n = normal(*points)
                    axis = max(range(3), key=lambda i: abs(n[i]))
                    scale = abs(n[axis])
                    self.assertGreater(scale, 1e-8)
                    distance = sum(v * d for v, d in zip(points[0], n))
                    key = tuple(round(d / scale, 6) for d in (*n, distance))
                    shape = Polygon([(v[(axis + 1) % 3], v[(axis + 2) % 3]) for v in points])
                    self.assertTrue(shape.is_valid)
                    groups[key].append(shape)
                for plane, shapes in groups.items():
                    if len(shapes) > 1:
                        excess = sum(p.area for p in shapes) - union_all(shapes).area
                        self.assertLess(excess, 1e-5, plane)

    def test_all_widths_and_heights_are_fitted_at_the_spring(self):
        contacts = read(CONTACTS)
        self.assertEqual(69, len(contacts))
        for family in ALCOVES:
            cut = 2.35 if family == "alcove_byzantine" else 0
            for span in SPANS:
                for row, low, high in (
                    ("single", 0, 16), ("base", 0, 16 - cut),
                    ("middle", -cut, 16 - cut), ("top", -cut, 16)
                ):
                    key = f"{family}/{row}_{span}"
                    boxes = contacts[key]
                    self.assertEqual(low, min(b[1] for b in boxes), key)
                    self.assertEqual(high, max(b[4] for b in boxes), key)
                    points = [v for p in panels(MESHES / f"{key}.json") for v in p]
                    for axis, bounds in enumerate([(0, 16), (low, high)]):
                        coords = [p[axis] for p in points]
                        self.assertEqual(bounds, (min(coords), max(coords)), key)
            # A click through the recessed centre must reach well past the jambs.
            centre = contacts[f"{family}/middle_triple_center"]
            depths = [b[5] for b in centre if b[0] <= 8 < b[3] and b[1] <= 8 < b[4]]
            self.assertTrue(0 < max(depths) <= 2)

    def test_arched_band_repeats_three_times_and_corners_meet_at_the_mitre(self):
        def cloud(name):
            return {tuple(v) for p in panels(MESHES / "cornice_romanesque" / (name + ".json")) for v in p}

        band = [(x, y, z) for x, y, z in cloud("straight") if 9 < y < 13.5 and 1 < z <= 2.15]
        self.assertGreater(len(band), 100)
        pitch = 16 / 3
        # Compare the interiors of the three recesses. The outer faces close the ends.
        def order(i):
            return {(round(x - i * pitch, 4), y, z) for x, y, z in band
                    if 0.01 < x - i * pitch < pitch - 0.01}
        self.assertEqual(order(0), order(1))
        self.assertEqual(order(1), order(2))
        for corner in ("inner", "outer"):
            points = cloud(corner)
            self.assertTrue(any(x == z == 4.25 and y == 16 for x, y, z in points))
            self.assertEqual(points, {(z, y, x) for x, y, z in points})

    def test_repeat_rules_are_complete_for_every_stone_finish(self):
        rules = sorted((ASSETS / "minecraft/synapheia/erydon").glob("*/z_carved_stone.properties"))
        self.assertEqual(162, len(rules))
        matched = set()
        for rule in rules:
            finish = rule.parent.name
            props = dict(line.split("=", 1) for line in rule.read_text().splitlines() if "=" in line)
            self.assertEqual(("repeat", "6", "6", "0-35"),
                             tuple(props[k] for k in ("method", "width", "height", "tiles")))
            sprites = ASSETS / "minecraft/textures/optifine/ctm" / finish
            self.assertTrue(all((sprites / f"{i}.png").is_file() for i in range(36)), finish)
            matched.update(props["matchBlocks"].split())
        ids = {"erydon:" + p.stem
               for name in (*ALCOVES, "cornice_romanesque", "surround_romanesque")
               for p in (ASSETS / "erydon/blockstates").glob(f"*_{name}.json")}
        self.assertEqual(432, len(ids))
        self.assertEqual(ids, matched)
