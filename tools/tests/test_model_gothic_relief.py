"""Read-only assembly audit of the shipped stone profiles and their joins."""
from collections import Counter
from itertools import pairwise
import json
from pathlib import Path
import struct
import sys
import unittest

import shapely as sh

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import generate_gothic_relief as relief


def section(cells, key, x=0, y=0, turned=False):
    for face in cells[key]:
        yield [(16*x + (16-u if turned else u), 16*y+v, 16-z if turned else z)
               for u,v,z in face]


def assemblies(arch, niche):
    a, b = "corner_large_upper", "corner_large_lower"
    yield "arch/single", arch["corner_small"]
    yield "arch/double", [*section(arch,"corner_medium",turned=True), *section(arch,"corner_medium",1)]
    yield "arch/triple-short", [*section(arch,"corner_short",turned=True),
                                 *section(arch,"top_large",1), *section(arch,"corner_short",2)]
    yield "arch/triple", [*section(arch,a,0,1,True), *section(arch,"top_large",1,1),
                          *section(arch,a,2,1), *section(arch,b,0,0,True), *section(arch,b,2)]
    yield "arch/icon", arch["icon"]
    for key in ("top", "sides", "icon"):
        yield "alcove/"+key, niche[key]
    for prefix, names in (("double",["left","right"]), ("triple",["left","center","right"])):
        for part in ("side", "top"):
            key = prefix + "_" + part
            yield "alcove/"+key, [f for i,name in enumerate(names)
                                  for f in section(niche,key+"_"+name,i)]


class GothicReliefTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.motifs = json.loads(relief.SOURCE.read_bytes())
        cls.arch, cls.niche = (json.loads((relief.OUTPUT / (k+".json")).read_bytes())["cells"]
                               for k in ("arch","alcove"))

    def test_committed_cells_are_current(self):
        for family, data in relief.plans(self.motifs):
            self.assertEqual(data["cells"].keys(), (self.arch if family == "arch" else self.niche).keys())
            self.assertTrue(relief.encode(data) == (relief.OUTPUT / (family + ".json")).read_bytes()
                            .replace(b"\r\n",b"\n"), family)

    def test_no_duplicated_facet_open_edge_or_unpaired_seam(self):
        # Numerical tolerance is solely for the read-only audit of mirrored
        # double precision coordinates. It never modifies the emitted bank.
        for name, faces in assemblies(self.arch,self.niche):
            with self.subTest(assembly=name):
                edges = Counter()
                facets = set()
                for face in faces:
                    points = [tuple(round(c,6) for c in p) for p in face]
                    signature = tuple(sorted(points))
                    self.assertNotIn(signature, facets)
                    facets.add(signature)
                    self.assertEqual(len(set(points)),len(points))
                    edges.update(pairwise(points + points[:1]))
                for (a,b), count in edges.items():
                    self.assertEqual(count,1,(a,b))
                    self.assertEqual(edges[b,a],1,(a,b))

    def test_one_surface_per_projected_area_including_roses_and_diamonds(self):
        def engine_float(value):
            return struct.unpack("f", struct.pack("f",value))[0]
        for name, faces in assemblies(self.arch,self.niche):
            if name.endswith(("icon", "side", "sides")):
                continue
            with self.subTest(assembly=name):
                # Both loaders consume single-precision mesh positions.
                faces = [[tuple(map(engine_float, point)) for point in face] for face in faces]
                front = [sh.Polygon([(x,y) for x,y,_ in f]) for f in faces if min(p[2] for p in f) >= 16]
                field = sh.union_all(front)
                self.assertAlmostEqual(field.area, sum(f.area for f in front), places=6)
                self.assertEqual(len(sh.get_parts(field)), 1)
                self.assertFalse(field.interiors)
                self.assertGreater(max(p[2] for f in faces for p in f), 16.25)
                if name.startswith("arch/"):
                    back = [sh.Polygon([(x,y) for x,y,_ in f]) for f in faces if max(p[2] for p in f) <= 0]
                    self.assertAlmostEqual(field.area,sum(f.area for f in back),places=6)
                    self.assertLess((field ^ sh.union_all(back)).area,1e-6)
                else:
                    self.assertEqual(min(p[2] for f in faces for p in f),0)

    def test_oikos_profiles_and_inlay_ownership(self):
        for name, count, inlays in (("small",282,48), ("medium",171,32), ("large_upper",168,32)):
            self.assertEqual(len(self.motifs[name]["faces"]),count)
            self.assertEqual(len(set(self.motifs[name]["inlay"])),inlays)
        for name, part in relief.alcoves(self.motifs).items():
            inlays = [face for flag,face in part if flag]
            expected = 48 if name in ("icon","top") else 32 if name.endswith(("top_left","top_right")) else 0
            self.assertEqual(len(inlays),expected,name)
            self.assertTrue(all(z > 16 for f in inlays for x,y,z in f))


if __name__ == "__main__":
    unittest.main()
