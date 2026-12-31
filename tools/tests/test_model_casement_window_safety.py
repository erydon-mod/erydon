"""Check the actual shipped stone/glass surfaces and complete runs without the authoring dependencies."""
import json
import math
from pathlib import Path
import sys
import unittest

sys.path.insert(0, str(Path(__file__).resolve().parent))
from test_model_window_mesh_safety import audit, f32, sealed

ROOT = Path(__file__).resolve().parents[2] / "src/main/resources/assets"
MOD = ROOT / "erydon"
MESHES = json.loads((MOD / "meshes/casement_windows.json").read_bytes())


def assemble(style, opened, sill=True, width=3, height=3):
    for col in range(width):
        for row in range(height):
            wing = "_rh" if col == 0 else "_lh" if col == width-1 else ""
            if row == height-1:
                fitted = height == 1 and sill
                names = ["head_single" if style == "byzantine" and fitted else "head"]
                if fitted:
                    names.append("nose")
                if opened and wing and height > 1:
                    names.append("rail"+wing)
            else:
                names = ["sill"] if sill and row == 0 else []
                leaf = "middle" if row else "bottom" if sill else "flush"
                if not opened:
                    names.append(leaf)
                elif wing:
                    names.append(leaf+wing)
            for part in names:
                for slot, faces in MESHES[style][part].items():
                    for face in faces:
                        if not part.endswith(("_lh", "_rh")):
                            rear_jamb = style == "byzantine" and part in ("bottom", "flush", "middle") and all(
                                z >= 2.75 for x, y, z in face)
                            if col and all(p[0] == 0 for p in face) and not rear_jamb:
                                continue
                            if col < width-1 and all(p[0] == 16 for p in face):
                                continue
                        yield slot, [f32((x+16*col, y+16*row, z)) for x, y, z in face]


def normal(face):
    a, b, c = face[:3]
    u, v = ([x-y for x, y in zip(p, a)] for p in (b, c))
    return [u[i-2]*v[i-1]-u[i-1]*v[i-2] for i in range(3)]


class CasementWindowTests(unittest.TestCase):
    def test_native_ctm_and_clear_pane(self):
        self.assertEqual(set(MESHES), {"modern", "byzantine", "romanesque"})
        states = list((MOD / "blockstates").glob("*_window_gothic.json"))
        self.assertEqual(81, len(states))
        for old in states:
            prefix = old.stem.removesuffix("_window_gothic")
            for style in MESHES:
                name = prefix+"_window_"+style
                state = json.loads(old.with_name(name+".json").read_bytes())
                anchor = state["multipart"][0]["apply"]["model"]
                self.assertEqual("erydon:block/internal/wrapped/"+name, anchor)
                model = json.loads((MOD/"models"/(anchor.removeprefix("erydon:")+".json")).read_bytes())
                self.assertEqual("erydon:block/glazing_crystal", model["textures"]["pane"])
                self.assertEqual(anchor, json.loads((MOD/"models/item"/(name+".json")).read_bytes())["parent"])
                ctm = ROOT / "minecraft/synapheia/erydon" / prefix / ("a_"+name+".properties")
                props = dict(s.split("=", 1) for s in ctm.read_text(encoding="utf8").splitlines() if "=" in s)
                self.assertEqual("erydon:"+name, props["matchBlocks"])
                self.assertEqual(model["textures"]["particle"], props["matchTiles"])
                self.assertEqual(("repeat", "6", "6"), (props["method"], props["width"], props["height"]))
                self.assertEqual([f"textures/optifine/ctm/{prefix}/{n}" for n in range(36)], props["tiles"].split())
                for tile in props["tiles"].split():
                    self.assertTrue((ROOT/"minecraft"/(tile+".png")).is_file())

    def test_all_surfaces(self):
        for style, pieces in MESHES.items():
            for name, mesh in pieces.items():
                self.assertLessEqual(set(mesh), {"stone", "pane", "lead", "bronze"})
                if name.startswith("head") or name == "icon":
                    self.assertTrue(mesh["pane"])
                faces = []
                for slot, group in mesh.items():
                    for face in group:
                        points = [f32(v) for v in face]
                        self.assertEqual(len(points), len(set(points)))
                        self.assertIn(len(points), (3, 4))
                        self.assertGreater(math.hypot(*normal(points)), 1.e-9, (style, name, face))
                        self.assertTrue(all(0 <= x <= 16 and 0 <= y <= 16 and -3 <= z <= 16
                                            for x, y, z in points))
                        depths = [p[2] for p in points]
                        self.assertFalse(min(depths) < 0 < max(depths), "Unsplit UV cell")
                        if slot == "pane":
                            n = normal(points)
                            self.assertEqual(1, sum(v != 0 for v in n))
                            self.assertEqual(0, n[1])
                        faces.append(points)
                self.assertEqual([], audit(faces)["findings"], (style, name))

    def test_complete_clusters(self):
        for style in MESHES:
            for opened in (False, True):
                for sill in (False, True):
                    parts = list(assemble(style, opened, sill))
                    faces = [f for _, f in parts]
                    self.assertEqual([], audit(faces)["findings"], (style, opened, sill))

    def test_single_column_fan(self):
        parts = MESHES["byzantine"]
        self.assertEqual(set(parts), set(MESHES["modern"]) | {"head_single"})
        head = parts["head"]
        self.assertLessEqual(sum(map(len, head.values())), 483)  # Old one-column head.
        self.assertIn("bronze", parts["bottom"])
        # Keep seven equally spaced rays on a semicircle at both pane surfaces.
        for depth in (1.375, 1.625):
            points = {(x, y) for face in head["pane"] for x, y, z in face if z == depth}
            rays = sorted(math.atan2(y-8, x-8) for x, y in points
                          if y > 8 and abs(math.hypot(x-8, y-8)-6.23) < 1e-5)
            self.assertEqual(7, len(rays))
            for i, angle in enumerate(rays):
                self.assertAlmostEqual((i+.5)*math.pi/7, angle, places=6)
            # The clear light below the fan lines up with the moving glass.
            sash_x = {x for face in parts["middle"]["pane"] for x, y, z in face if z == depth}
            self.assertEqual(sash_x, {x for x, y in points if y < 8})
            self.assertEqual({2.85, 7.68, 8.32, 13.15}, sash_x)
        # The icon is one complete 1 x 3 window. Its pane count includes the fan.
        icon = parts["icon"]
        xs = [x for face in icon["stone"] for x, y, z in face]
        self.assertAlmostEqual(max(xs)-min(xs), 16/3, places=5)
        self.assertEqual(len(icon["pane"]), sum(len(parts[n]["pane"]) for n in ("head", "middle", "bottom")))

    def test_continuous_grid(self):
        for height in range(1, 6):
            for sill in (False, True):
                parts = list(assemble("byzantine", False, sill, width=1, height=height))
                self.assertEqual([], audit([f for _, f in parts])["findings"])
                # Join pane fragments across block boundaries. Only actual
                # 0.64-unit bars may separate the two columns of tall lights.
                for z in (1.375, 1.625):
                    panes = {}
                    for slot, face in parts:
                        if slot != "pane" or not all(p[2] == z and p[1] < height*16-8 for p in face):
                            continue
                        x, y, _ = zip(*face)
                        span = round(min(x), 4), round(max(x), 4)
                        panes.setdefault(span, []).append((min(y), max(y)))
                    self.assertEqual(set(panes), {(2.85, 7.68), (8.32, 13.15)})
                    self.assertEqual(*map(sorted, panes.values()))
                    lights = []
                    for lo, hi in sorted(panes[2.85, 7.68]):
                        if lights and lights[-1][1] == lo:
                            lights[-1] = (lights[-1][0], hi)
                        else:
                            lights.append((lo, hi))
                    self.assertEqual(2*height-1, len(lights))
                    self.assertTrue(all(hi-lo > 4.83 for lo, hi in lights))
                    for (_, hi), (lo, _) in zip(lights, lights[1:]):
                        self.assertAlmostEqual(.64, lo-hi, places=5)
                    foot = (1.64 if sill else .64) if height == 1 else (2.79 if sill else 1.29)
                    self.assertAlmostEqual(foot, lights[0][0], places=5)
                    self.assertAlmostEqual((height-1)*16+6.83, lights[-1][1], places=5)

    def test_standalone_sill_contact(self):
        # The nose has no back. Clip the fitted head to its footprint and
        # measure coverage on both the outward and inward contact planes.
        parts = MESHES["byzantine"]
        top = max(y for face in parts["nose"]["stone"] for _, y, z in face if z == 0)
        self.assertEqual(top, 1.5)
        for depth in (0, 4):
            area = 0
            for face in parts["head_single"]["stone"]:
                if not all(z == depth for x, y, z in face):
                    continue
                points = []
                for (u, v, _), (x, y, _) in zip(face[-1:]+face[:-1], face):
                    if (v-top)*(y-top) < 0:
                        points.append((u+(x-u)*(top-v)/(y-v), top))
                    if y <= top:
                        points.append((x, y))
                area += sum(u*y-x*v for (u, v), (x, y) in zip(points, points[1:]+points[:1]))/2
            self.assertAlmostEqual(area, (-16 if depth == 0 else 16)*top)

    def test_bars_turn_with_glass(self):
        parts = MESHES["byzantine"]
        for part in ("bottom", "flush", "middle"):
            for slot in ("pane", "stone"):
                grid = [f for f in parts[part][slot] if all(2.85 <= x <= 13.15 and 1.18 <= z <= 1.82
                                                           for x, _, z in f)]
                self.assertTrue(grid)
                for face in grid:
                    right = [[round(4.4-z, 6), y, round(x-1.65, 6)] for x, y, z in face]
                    left = [[round(16-x, 6), y, z] for x, y, z in reversed(right)]
                    self.assertIn(right, parts[part+"_rh"][slot])
                    self.assertIn(left, parts[part+"_lh"][slot])

    def test_jamb_contact_and_exposed_return(self):
        for style, parts in MESHES.items():
            depth = {"modern": 3, "romanesque": 3.75, "byzantine": 2.75}[style]
            for part in ("head", "bottom", "flush", "middle"):
                contact = 4 if part == "head" else depth
                foot = 1.5 if part == "bottom" else 0
                for x in (0, 16):
                    expected = [(0, contact)]
                    if style == "byzantine" and x == 0 and part != "head":
                        expected.append((contact, 4))
                    sides = [f for f in parts[part]["stone"] if all(p[0] == x for p in f)]
                    self.assertEqual(expected, sorted((min(p[2] for p in f), max(p[2] for p in f)) for f in sides))
                    for face in sides:
                        self.assertEqual({foot, 16}, {p[1] for p in face})
                        self.assertGreater(normal(face)[0]*(x-8), 0)
        for sill in (False, True):
            faces = [f for slot, f in assemble("byzantine", False, sill) if slot == "stone"]
            for seam in (16, 32):
                strips = [f for f in faces if all(p[0] == seam for p in f)]
                self.assertEqual(2, len(strips))
                self.assertEqual({2.75, 4}, {z for f in strips for _, _, z in f})
                self.assertEqual({1.5 if sill else 0, 16, 32}, {y for f in strips for _, y, _ in f})

    def test_opaque_heads_sealed(self):
        # Crystal is transparent. Shoulders, bars and reveals must close even
        # with both pane faces removed. Split longer edges at shared contacts.
        def stitched(face):
            for a, b in zip(face, face[1:]+face[:1]):
                yield a
                if (b, a) in edges:
                    continue
                axis = max(range(3), key=lambda i: abs(b[i]-a[i]))
                contacts = []
                for p in vertices:
                    t = (p[axis]-a[axis])/(b[axis]-a[axis])
                    if 0 < t < 1 and math.dist(p, [x+t*(y-x) for x, y in zip(a, b)]) < 3e-6:
                        contacts.append((t, p))
                yield from (p for _, p in sorted(contacts))

        heads = ((style, head) for style, parts in MESHES.items()
                 for name, head in parts.items() if name.startswith("head"))
        for style, head in heads:
            faces = [[f32(p) for p in f] for slot, group in head.items() if slot != "pane" for f in group]
            vertices = {p for f in faces for p in f}
            edges = {(a, b) for f in faces for a, b in zip(f, f[1:]+f[:1])}
            self.assertTrue(sealed([list(stitched(face)) for face in faces]), style)

    def test_romanesque_leading_has_two_sides(self):
        for name, mesh in MESHES["romanesque"].items():
            if "lead" not in mesh:
                continue
            axis = 0 if name.endswith(("_lh", "_rh")) else 2
            area = [0., 0.]
            for face in mesh["lead"]:
                for i in range(2, len(face)):
                    value = normal([face[0], face[i-1], face[i]])[axis]
                    area[value > 0] += abs(value)/2
            self.assertGreater(area[0], 0, name)
            self.assertAlmostEqual(area[0], area[1], places=4, msg=name)

    def test_fans_repeat_on_even_and_odd_runs(self):
        for width in (1, 2, 3):
            for opened in (False, True):
                parts = list(assemble("byzantine", opened, width=width))
                faces = [f for _, f in parts]
                self.assertEqual([], audit(faces)["findings"], (width, opened))
                self.assertLessEqual(len(faces), 650*width)
                self.assertLessEqual(sum(len(f)-2 for f in faces), 1200*width)
                for x in range(0, width*16+1, 16):
                    for z in (0, 4):
                        self.assertTrue(any((x, 48, z) in f and abs(normal(f)[2]) > 0
                                            for slot, f in parts if slot == "stone"))
                for x in range(8, width*16, 16):
                    self.assertTrue(any(f32((x, 46.23, 1.375)) in f for slot, f in parts if slot == "pane"))


if __name__ == "__main__":
    unittest.main()
