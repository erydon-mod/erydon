"""Audit the shipped window panels and the neighbouring authored faces without Shapely."""
from collections import Counter
import hashlib
import json
from pathlib import Path
import struct
import sys
import unittest

ROOT = Path(__file__).resolve().parents[2]
ASSETS = ROOT / "src/main/resources/assets/erydon"
WINDOWS = ASSETS / "models/block/window"
sys.path.insert(0, str(ROOT / "tools"))
import model_z_fighting_safety as scanner


def f32(v):
    return struct.unpack("fff", struct.pack("fff", *v))


def sides(element):
    rotation = scanner._parse_vanilla_rotation(element.get("rotation"))
    for side in element["faces"]:
        vertices = scanner._local_face_vertices(element["from"], element["to"], side)
        yield [f32(scanner._transform_vertex(v, rotation)) for v in vertices]


def audit(faces):
    boxes = []
    for face in faces:
        points = [list(p) for p in (face + face[-1:])[:4]]
        boxes.append(dict(erydon_vertices=points, texture="#stone"))
    model = {"elements": [{"from": [0, 0, 0], "to": [16, 16, 16], "faces": {"north": f}} for f in boxes]}
    digest = hashlib.sha256(json.dumps(model, sort_keys=True).encode()).hexdigest()
    return scanner.scan_model_document(model, source_sha256=digest, relative_path="window.json",
                                       raw_authoring=True, enable_raw_transforms=True)


def sealed(faces):
    edges = Counter((a, b) for f in faces for a, b in zip(f, f[1:] + f[:1]))
    return bool(edges) and all(n == 1 and edges[b, a] == 1 for (a, b), n in edges.items())


class WindowMeshTests(unittest.TestCase):
    def test_gothic_binding_checks_masters_before_deriving_any_files(self):
        import generate_gothic_windows as gothic
        from unittest.mock import patch
        read = Path.read_text
        for suffix in ("head", "lower", "icon"):
            master = gothic.MODELS / f"window_gothic_{suffix}.json"
            def changed(path, *args, **kwargs):
                text = read(path, *args, **kwargs)
                if path != master:
                    return text
                if suffix == "head":
                    return text + " "
                model = json.loads(text)
                face = next(iter(model["elements"][0]["faces"].values()))
                face["cullface"] = "north"
                return json.dumps(model)
            with (self.subTest(suffix=suffix), patch.object(Path, "read_text", changed),
                  patch.object(sys, "argv", ["generate_gothic_windows.py"]),
                  patch.object(gothic, "files") as files):
                with self.assertRaisesRegex(ValueError, "bypass|culling"):
                    gothic.main()
                files.assert_not_called()

    @classmethod
    def setUpClass(cls):
        cls.meshes = json.loads((ASSETS / "meshes/windows.json").read_text(encoding="utf-8"))

    def test_reviewed_masters_and_exact_coverage(self):
        heads = {"gothic/window_gothic_head", "arch/window_arch_single_upper", "arch/window_arch_multi_upper"}
        heads.update("french_georgian/window_french_georgian_" + suffix for suffix in (
            "closed_upper_single", "open_upper_single_mid", "open_upper_single_lh", "open_upper_single_rh",
            "open_upper_single_edge_lh", "open_upper_single_edge_rh"))
        self.assertEqual({k for k, v in self.meshes.items() if v["faces"]}, heads)
        guards = {"french_georgian/window_french_georgian_" + suffix
                  for suffix in ("sill", "closed_lower_single", "open_corner_post")}
        self.assertEqual(self.meshes.keys() - heads, guards)
        for name, data in self.meshes.items():
            with self.subTest(name=name):
                source = (WINDOWS / (name + ".json")).read_bytes().replace(b"\r\n", b"\n").replace(b"\r", b"\n")
                self.assertEqual(hashlib.sha256(source).hexdigest(), data["sha256"])
                elements = json.loads(source)["elements"]
                selected = data["elements"]
                self.assertEqual(selected, sorted(set(selected)))
                for index in selected:
                    for face in elements[index]["faces"].values():
                        self.assertEqual(face["texture"], "#stone")
                        self.assertNotIn("tintindex", face)
                if not data["faces"]:
                    self.assertFalse(selected)
                    continue
                faces = [[f32(p) for p in face] for face in data["faces"]]
                self.assertTrue(sealed(faces))
                for f in faces:
                    self.assertIn(len(f), (3, 4))
                    for i, p in enumerate(f):
                        self.assertTrue(all(0 <= x <= 16 for x in p))
                        # Both diagonals must survive an AO rotation in single precision.
                        n = scanner._cross(scanner._sub(p, f[i-1]), scanner._sub(f[i-2], f[i-1]))
                        self.assertGreater(scanner._length(n), 2.56e-8)
                retained = [f for i, e in enumerate(elements) if i not in selected for f in sides(e)]
                result = audit(faces + retained)
                self.assertEqual(result["status"], "scanned")
                self.assertFalse(result["unsupported"])
                self.assertFalse([q for q in result["findings"] if q["orientation"] == "same"])

    def test_gothic_compact_shell_and_negative_controls(self):
        faces = [[f32(p) for p in f] for f in self.meshes["gothic/window_gothic_head"]["faces"]]
        self.assertEqual({round(p[2], 3) for f in faces for p in f}, {0, .57, 3.43, 4})
        self.assertEqual(len(faces), 90)
        self.assertEqual(sum(len(f) - 2 for f in faces), 152)
        # A connected closed shell with three through-openings has Euler characteristic -4.
        vertices = {p for f in faces for p in f}
        self.assertEqual(len(vertices) - sum(map(len, faces)) // 2 + len(faces), -4)
        for replacement in ([], [faces[0]] * 2, [faces[0][::-1]]):
            self.assertFalse(sealed(faces[1:] + replacement))
        self.assertTrue(audit([faces[0]] * 2)["findings"])


if __name__ == "__main__":
    unittest.main()
