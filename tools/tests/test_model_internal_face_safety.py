"""Check the actual shared parents, independently of the audit that trimmed them."""
import json
import unittest
from decimal import Decimal
from pathlib import Path


BLOCK = Path(__file__).resolve().parents[2] / "src/main/resources/assets/erydon/models/block"
SIDES = (("west", "east"), ("down", "up"), ("north", "south"))


def elements(path):
    return json.loads(path.read_bytes(), parse_float=Decimal)["elements"]


def covered(part, boxes, axis, positive):
    """Every strip of the absent rectangle must lead into stone in this same model."""
    plane = part["to" if positive else "from"][axis]
    u, v = (axis + 1) % 3, (axis + 2) % 3
    a, b = part["from"], part["to"]
    cuts = {a[u], b[u]}
    spans = []
    for other in boxes:
        lo, hi = other["from"], other["to"]
        enters = lo[axis] <= plane < hi[axis] if positive else lo[axis] < plane <= hi[axis]
        if not enters:
            continue
        left, right = max(a[u], lo[u]), min(b[u], hi[u])
        if left < right and lo[v] < b[v] and hi[v] > a[v]:
            cuts.update((left, right))
            spans.append((left, right, lo[v], hi[v]))

    # A hearth end can be covered by two different boxes. Test the union,
    # including narrow gaps that a centre or four-corner check would miss.
    edges = sorted(cuts)
    for start, end in zip(edges, edges[1:]):
        cursor = a[v]
        for low, high in sorted((y, z) for l, r, y, z in spans if l <= start and end <= r):
            if low > cursor:
                return False
            cursor = max(cursor, high)
        if cursor < b[v]:
            return False
    return True


class InternalFaceSafetyTest(unittest.TestCase):
    def test_georgian_surrounds_never_depend_on_the_next_block_to_hide_a_missing_face(self):
        for name in ("corbel", "plinth", "short_jamb", "hearth", "hearth_stub_lh", "hearth_stub_rh"):
            boxes = elements(BLOCK / "surround/georgian" / f"surround_georgian_{name}.json")
            for i, part in enumerate(boxes):
                self.assertEqual(0, part.get("rotation", {}).get("angle", 0), (name, i))
                self.assertTrue(all(lo < hi for lo, hi in zip(part["from"], part["to"])), (name, i))
                faces = part["faces"]
                self.assertEqual({"#stone"}, {face["texture"] for face in faces.values()}, (name, i))
                if len(faces) < 6:
                    # Same-facing surrounds may have different depths. Their
                    # in-plane culling shortcut cannot guarantee a sealed edge.
                    for face in faces.values():
                        self.assertIn(face.get("cullface"), (None, "north"), (name, i))
                for axis, pair in enumerate(SIDES):
                    for positive, side in enumerate(pair):
                        if side not in faces:
                            self.assertTrue(covered(part, boxes, axis, positive), (name, i, side))

    def test_horizontal_slices_only_cull_the_four_flush_sides(self):
        for size in range(2, 16, 2):
            part, = elements(BLOCK / "layer/slice_horizontal" / f"slice_horizontal_bottom_size{size}.json")
            self.assertEqual(([0, 0, 0], [16, size, size]), (part["from"], part["to"]))
            for pair in SIDES:
                for side in pair:
                    expected = None if side in ("up", "south") else side
                    self.assertEqual(expected, part["faces"][side].get("cullface"), (size, side))
