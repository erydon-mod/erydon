"""Check the published rail soles against the actual pane and frame profiles along a continuous flight."""

import json
import math
import unittest
from pathlib import Path


ASSETS = Path(__file__).resolve().parents[2] / "src/main/resources/assets/erydon"


def sections(model):
    """The authored straight pieces are cuboids rotated around X, so a Y/Z section is exact."""
    result = []
    for element in model:
        rotation = element["rotation"]
        assert rotation["axis"] == "x" and not rotation.get("rescale")
        _, oy, oz = rotation["origin"]
        angle = math.radians(rotation["angle"])
        c, s = math.cos(angle), math.sin(angle)
        x0, y0, z0 = element["from"]
        x1, y1, z1 = element["to"]
        polygon = []
        for y, z in ((y0, z0), (y1, z0), (y1, z1), (y0, z1)):
            polygon.append((oy + c * (y - oy) - s * (z - oz), oz + s * (y - oy) + c * (z - oz)))
        result.append((x0, x1, polygon))
    return result


def intersections(pieces, x, z):
    for x0, x1, polygon in pieces:
        if x0 <= x <= x1:
            for (y0, z0), (y1, z1) in zip(polygon, polygon[1:] + polygon[:1]):
                if min(z0, z1) <= z <= max(z0, z1) and abs(z1 - z0) > 1e-9:
                    yield y0 + (y1 - y0) * (z - z0) / (z1 - z0)


def elements(path):
    return json.loads((ASSETS / path).read_text(encoding="utf-8"))["elements"]


class GeorgianRailGlazingContactTest(unittest.TestCase):
    def test_visible_glass_and_lead_support_the_joined_rail_soles(self):
        glazing = "models/block/glazing/"
        wall = "authoring_models/block/wall/georgian/wall_georgian_"
        glass = [sections(elements(glazing + model + ".json")) for model in (
            "slope/glazing_framed_slope", "shallow_slope/glazing_slope_shallow_lower_straight",
            "shallow_slope/glazing_slope_shallow_upper_straight")]
        soles = [sections(elements(wall + profile + ".json")[:1]) for profile in ("45", "27_upper", "27_lower")]

        for profile, inverted in ((0, False), (0, True), (1, False), (2, False)):
            with self.subTest(profile=profile, inverted=inverted):
                clearance = []
                for x in range(5, 12):
                    for sample in range(320):
                        z = .01 + sample / 20
                        tops, bottoms = [], []
                        # Inclined, square-cut rail ends are finished by the adjacent rail section.
                        for offset in (-1, 0, 1):
                            local_z = z - 16 * offset
                            index = 0 if profile == 0 else 1 + (profile - 1 + offset) % 2
                            rise = 16 * (offset if profile == 0 else (profile - 1 + offset) // 2)
                            for y in intersections(glass[index], x, 16 - local_z if inverted else local_z):
                                tops.append(rise + (16 - y if inverted else y))
                            for y in intersections(soles[index], 16 - x, 16 - local_z):
                                bottoms.append(rise + 16 + y)
                        self.assertTrue(tops and bottoms, (x, z))
                        clearance.append(min(bottoms) - max(tops))
                # In model pixels. The shallow panes use a 22.5° glass insert inside the 1:2 frame.
                self.assertLess(max(clearance), .05)
                self.assertGreater(min(clearance), -1.4)


if __name__ == "__main__":
    unittest.main()
