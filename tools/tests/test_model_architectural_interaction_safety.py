import itertools
import json
import math
from pathlib import Path
import subprocess
import sys
import unittest


ROOT = Path(__file__).resolve().parents[2]
TOOLS = ROOT / "tools"
sys.path.insert(0, str(TOOLS))
import generate_column_surround_shapes as generator
from generate_georgian_alcove import faces


class ArchitecturalInteractionSafety(unittest.TestCase):
    def test_stock_interaction_templates_are_current(self):
        subprocess.run([sys.executable, str(TOOLS / "generate_column_surround_shapes.py"), "--check"], check=True)

    def test_authored_face_centres_reach_single_columns_and_handed_surrounds(self):
        shapes = json.loads(generator.OUTPUT.read_text(encoding="utf-8"))
        tolerance = 0.25 + 1e-6  # half a fitting cell, in model units
        for name, path, diagonal in generator.template_files():
            boxes = shapes[name]
            for face in faces(json.loads(path.read_text(encoding="utf-8"))):
                point = [sum(v[i] for v in face.vertices) / 4 for i in range(3)]
                if diagonal:
                    x, y, z = point
                    point = [8 + (x-z) / math.sqrt(2), y, 8 + (x+z-16) / math.sqrt(2)]
                self.assertTrue(any(all(b[i] - tolerance <= point[i] <= b[i+3] + tolerance for i in range(3))
                                    for b in boxes), (name, face.element_index, face.face_name))

    def test_world_lookup_reaches_projecting_architecture(self):
        shapes = json.loads(generator.OUTPUT.read_text(encoding="utf-8"))
        folder = generator.OUTPUT.parent
        georgian = json.loads((folder / "alcove_georgian.json").read_text())["parts"]
        for part, spans in georgian.items():
            for span, boxes in spans.items():
                shapes[f"alcove_georgian/{part}_{span}_detail"] = boxes
        for family in ("romanesque", "georgian"):
            components = json.loads((folder / f"arch_{family}.json").read_text())["components"]
            for name, boxes in components.items():
                shapes[f"arch_{family}/{name}"] = boxes
        for name, boxes in shapes.items():
            for box in boxes:
                self.assertTrue(all(box[i] < box[i+3] for i in range(3)), (name, box))
                cells = [range(math.floor((box[i]+1e-7)/16), math.ceil((box[i+3]-1e-7)/16)) for i in range(3)]
                for x, y, z in itertools.product(*cells):
                    self.assertLessEqual(max(abs(x), abs(y), abs(z)), 1, (name, box))
                    if x and y and z:
                        if name.startswith("alcove_georgian/"):
                            self.assertTrue(y == 1 and box[4] <= 18.12, (name, box))
                        else:
                            self.assertTrue(name.startswith("arch_romanesque/") and y == -1 and box[1] >= -8,
                                            (name, box))
