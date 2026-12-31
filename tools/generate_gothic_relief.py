"""Fit the Oikos Gothic spandrels to whole stone arch and alcove cells.

Run from ERYDON with Python and Shapely 2.1.2. --check does not write.
--oikos <checkout> independently checks the compact carving source against
the released OIK2 arch bank. --extract --oikos <checkout> refreshes that
source if the master changes. No original arch, joinery or raw JSON is edited.

Coordinates are in model texels, with +Z towards the front. The original raw
models share the same jambs between crown and body. A bead straddles that
joint, so cutting just the corner leaves a face behind it. Build one complete
cell at each crown, keep body sections independent and fit both ends of the
soffit directly to the perimeter. See docs/GOTHIC_RELIEF.md.
"""
from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import struct
from itertools import pairwise
from pathlib import Path

import shapely as sh

ROOT = Path(__file__).resolve().parents[1]
SOURCE = Path(__file__).with_name("gothic_spandrels.json")
ASSETS = ROOT / "src/main/resources/assets/erydon"
OUTPUT = ASSETS / "meshes/gothic"
NAMES = ("small", "medium", "large_upper")


def extract(oikos):
    """Keep the outer half of each moulding exactly as split at the board.

    An old inlay overlay covers a timber ridge with the same XY polygon.
    Retain the ridge ONCE, assigning it the inlay material for timber.
    """
    path = oikos / "src/main/resources/assets/oikos/joinery/meshes.bin.gz"
    motifs = {}
    with gzip.open(path) as bank:
        def count():
            return int.from_bytes(bank.read(2), "big")
        assert bank.read(4) == b"OIK2"
        for _ in range(count()):
            name = bank.read(count()).decode()
            size = count()
            body = bank.read(49 * size)
            if name not in {f"arch_gothic/corner_{s}_turned" for s in NAMES}:
                continue
            wood, veneer = [], set()
            def key(face):
                return tuple(sorted(p[:2] for p in face))
            for kind, *xyz in struct.iter_unpack(">B12f", body):
                depths = xyz[2::3]
                if min(depths) >= 0 or max(depths) > 0:
                    continue
                face = [(x*16, y*16, -z*16) for x, y, z in
                        zip(xyz[0::3], xyz[1::3], depths)]
                if kind:
                    veneer.add(key(face))
                else:
                    wood.append(face)
            inlay = [i for i, f in enumerate(wood) if key(f) in veneer]
            assert len(inlay) == len(veneer) == (48 if "small" in name else 32)
            # Reflect the depth from OIK2 and restore the front winding.
            motifs[name.removeprefix("arch_gothic/corner_").removesuffix("_turned")] = {
                "inlay": inlay,
                "faces": [list(reversed(list(dict.fromkeys(face)))) for face in wood]
            }
    assert set(motifs) == set(NAMES), motifs.keys()
    return motifs


def pair(face, width):
    return [(width-x, y, z) for x, y, z in reversed(face)]


def motif(motifs, name, width, scale=1):
    result = []
    src = motifs[name]
    for i, face in enumerate(src["faces"]):
        is_rose = all(1.64 <= x <= 6.61 and 9.44 <= y <= 14.41 for x,y,_ in face)
        front = [(x+(scale-1)*4.125 if is_rose else x*scale, y, z) for x, y, z in face]
        result.append((i in src["inlay"], front))
        if name != "small":
            result.append((i in src["inlay"], pair(front, width)))
    return result


def triangulate(poly):
    for tri in sh.get_parts(sh.constrained_delaunay_triangles(poly)):
        if tri.area > 1e-10:
            yield list(sh.orient_polygons(tri).exterior.coords)[:-1]


def facade(profile, height, width, relief):
    # The spring of small and tall openings sits above the foot of its cell.
    # Carry the inner jamb vertically to the datum before closing the frame.
    inner = list(dict.fromkeys([(profile[0][0],0), *profile, (profile[-1][0],0)]))
    perimeter = sh.Polygon([(0,0), *inner, (width,0), (width,height), (0,height)])
    assert perimeter.is_valid
    faces = [sh.Polygon([p[:2] for p in face]) for _, face in relief]
    assert all(f.exterior.is_ccw and f.is_valid for f in faces)
    foot = sh.union_all(faces)
    assert abs(sum(f.area for f in faces) - foot.area) < 1e-7
    assert (foot - perimeter).area < 1e-8, (width, (foot - perimeter).area, (foot - perimeter).bounds)
    frame = perimeter - foot
    # Split the field before triangulating. Mirrored/short corners share the
    # keystone, so their seam must not depend on the adjoining triangulation.
    base = []
    for x0 in range(0, int(width), 16):
        for y0 in range(0, int(height), 16):
            tile = frame.intersection(sh.box(x0,y0,x0+16,y0+16))
            base.extend((False, [(x,y,16) for x,y in tri]) for tri in triangulate(tile))
    assert abs(sum(sh.Polygon(q).area for _, q in base) - frame.area) < 1e-7
    return base + [(kind, [(x,y,z+16) for x,y,z in f]) for kind, f in relief]


def exterior(w, h):
    # Outside walls and the uninterrupted cap. No interior end faces at cell boundaries.
    return [(False, q) for q in [
        [(0,0,0), (0,0,16), (0,h,16), (0,h,0)],
        [(w,0,16), (w,0,0), (w,h,0), (w,h,16)],
        [(0,h,16), (w,h,16), (w,h,0), (0,h,0)]
    ]]


def mirror_profile(left, w):
    return left + [(w-x, y) for x,y in left[-2::-1]]


def clip(points, axis, edge, low):
    """Half-space clipping. Preserve the exact intersections on both adjoining pieces."""
    out = []
    for a,b in pairwise(points + points[:1]):
        if (a[axis] < edge < b[axis]) or (b[axis] < edge < a[axis]):
            x,y = a[axis], b[axis]
            v = [(u*(y-edge) + v*(edge-x))/(y-x) for u,v in zip(a,b)]
            v[axis] = edge
            out.append(tuple(v))
        if b[axis] <= edge if low else b[axis] >= edge:
            out.append(b)
    return list(dict.fromkeys(out))


def cell(mesh, col, row=0):
    out = []
    for kind, f in mesh:
        for i, origin in enumerate([16*col, 16*row]):
            if min(p[i] for p in f) < origin:
                f = clip(f, i, origin, False)
            if len(f) < 3:
                break
            if max(p[i] for p in f) > origin+16:
                f = clip(f, i, origin+16, True)
            if len(f) < 3:
                break
        if len(f) < 3:
            continue
        f = [(x - 16*col, y - 16*row, z) for x,y,z in f]
        for part in ([f] if len(f) <= 4 else [[f[0],a,b] for a,b in pairwise(f[1:])]):
            out.append((kind,part))
    return out


# Mitred centre lines of the original eight Blockbench soffit strips. The
# wider two-row profile crosses its horizontal joint at the same point on
# both sides. The shallow three-wide crown uses the matching large jambs.
SMALL = [(.634, 6.72), (1.14,8.79), (1.825,9.91), (2.704,10.86),
         (3.687,11.738), (4.738,12.55), (5.85,13.33), (6.972,14.035), (8,14.65)]
MEDIUM = [(1.498,0), (2.16,2.71), (3.51,4.895), (5.3,6.892),
          (7.306,8.69), (9.418,10.31), (11.62,11.82), (13.89,13.27), (16,14.52)]
LARGE = [(2.362,8.12), (3.33,12.17), (5.46,15.64), (8.132,18.58),
         (11.043,21.19), (14.165,23.58), (17.48,25.8), (20.856,28.0), (24,29.82)]
TRIPLE = [(2.1,0), (3.03,2.7), (5.03,4.85), (8.06,7.10),
          (10.84,8.66), (14,10.3), (17.33,11.81), (20.3,13.08), (24,14.56)]


def arch(left, relief, height):
    width = 2*left[-1][0]
    profile = mirror_profile(left, width)
    front = facade(profile, height, width, relief)
    mesh = exterior(width,height) + front
    mesh += [(False, [(x,y,16-z) for x,y,z in reversed(f)]) for _,f in front]
    contour = [(0,0), (left[0][0],0), *profile, (width-left[0][0],0), (width,0)]
    for a,b in pairwise(contour):
        if a != b:
            mesh.append((False, [(*a,0), (*b,0), (*b,16), (*a,16)]))
    return mesh


def arches(motifs):
    single = arch(SMALL, motif(motifs,"small",16), 16)
    double = arch(MEDIUM, motif(motifs,"medium",32), 16)
    tall = arch(LARGE, [(k, [(x,y+16,z) for x,y,z in f])
                        for k,f in motif(motifs,"large_upper",48)], 32)
    # Short triples use the same central keystone as two-row triples.
    low = [(2.362 + (x-1.498)*(16-2.362)/(16-1.498), y*8.82/14.52) for x,y in MEDIUM]
    low[-1] = (16, LARGE[6][1]-16 - (LARGE[6][0]-16)*(LARGE[6][1]-LARGE[5][1])/(LARGE[6][0]-LARGE[5][0]))
    low += [(x,y-16) for x,y in LARGE[6:]]
    shallow = arch(low, motif(motifs,"medium",48), 16)
    cells = {"corner_small": single, "corner_medium": cell(double, 1),
             "corner_large_upper": cell(tall, 2, 1), "corner_large_lower": cell(tall, 2),
             "corner_short": cell(shallow, 2), "top_large": cell(tall, 1, 1)}
    # One clean rectangular jamb in each repeat cell. Close the top and
    # bottom for standalone ends. Contact faces face in opposite directions.
    for size, profile in zip(("small","medium","large"), (SMALL,MEDIUM,LARGE)):
        span = profile[0][0]
        sides = exterior(span,16)
        sides += [(False, q) for q in (
            [(0,0,0), (span,0,0), (span,0,16), (0,0,16)],
            [(0,0,16), (span,0,16), (span,16,16), (0,16,16)],
            [(0,0,0), (0,16,0), (span,16,0), (span,0,0)])]
        cells["side_"+size] = [(False,pair(f,16)) for _,f in sides]
    # Preserve the original item composition, half depth and half scale.
    cells["icon"] = []
    for origin in [0,1]:
        for role,y0 in (("corner_medium",8), ("side_medium",0)):
            for _,face in cells[role]:
                if all(y == (0 if y0 else 16) for _,y,_ in face):
                    continue  # Concealed contact between jamb and crown.
                cells["icon"].append((False, [(x/2+origin*8,y0+y/2,7.6+z/2) for x,y,z in
                                              (face if origin else pair(face,16))]))
    return cells


# Stations of the curved lining from front to centre, measured on the original
# Blockbench horizontal cuts. The back wall owns the full thickness outside the
# bowl. The ceiling and the lining meet along the same ring at the spring.
PLAN = {
    1: [(0.634,16), (.634,12.5), (1.62,9.75), (3.77,7.60), (6.6,6.6), (8,6.6)],
    2: [(1.498,16), (1.498,11.50), (3.35,6.99), (7.5,2.82), (11.95,2), (16,2)],
    3: [(2.1,16), (2.1,13.5), (3.24,10.17), (4.86,7.85), (7.06,5.74),
        (9.77,3.94), (12.95,2.45), (16,2), (20,2), (24,2)]
}


def alcove(left, relief):
    n = int(left[-1][0] / 8)
    w, cx = 16*n, 8*n
    mesh = exterior(w,16)
    if not relief:
        mesh.pop()  # The continued hollow owns only a horseshoe-shaped cap.
    mesh.append((False, [(0,0,0),(0,16,0),(w,16,0),(w,0,0)]))
    profile = mirror_profile(left,w)
    if relief:
        mesh.extend(facade(profile,16,w,relief))
    else:
        f = [(0,0,16), (left[0][0],0,16), (left[0][0],16,16), (0,16,16)]
        mesh.extend([(False,f), (False,pair(f,w))])

    plan = PLAN[n]
    def ring(u, y):
        fraction = (cx-u)/(cx-plan[0][0])
        return [(cx-(cx-x)*fraction, y,
                 z if i == 0 else 12+(z-12)*fraction)
                for i,(x,z) in enumerate(plan)]

    # Lining spans the wall from the spring to the point of the arch.
    # Fan only the last strip into the apex. The remaining strips of this
    # homothetic sweep are planar, including the bends of the quarter dome.
    rows = [ring(x,y) for x,y in (left if relief else left[:1])]
    if left[0][1] > 0:
        rows.insert(0, ring(left[0][0],0))
    def patch(q):
        f = list(dict.fromkeys(q))
        if len(f) >= 3:
            mesh.extend([(False,f), (False,pair(f,w))])
    for a,b in pairwise(rows):
        for (p,q),(r,s) in zip(pairwise(a),pairwise(b)):
            patch([p,q,s,r])
    # The back and the base are closed even on a single suspended alcove.
    floor = sh.Polygon([(0,0), (w,0), (w,16),
                        *reversed(mirror_profile(plan,w)), (0,16)])
    for tri in triangulate(floor):
        mesh.append((False,[(x,0,z) for x,z in tri]))
        if not relief:
            mesh.append((False,[(x,16,z) for x,z in reversed(tri)]))
    return mesh


def alcoves(motifs):
    cells = {}
    for n, profile in enumerate([SMALL,MEDIUM,TRIPLE],1):
        # A three-cell niche is still only one cell high. Fit the medium
        # ornament to its wider triangular field without stretching the rose.
        relief = motif(motifs,"small" if n == 1 else "medium", n*16, 1.45 if n==3 else 1)
        crown = alcove(profile,relief)
        body = alcove([(profile[0][0],16),(8*n,16)],[])
        for col, side in enumerate([[""],["left","right"],["left","center","right"]][n-1]):
            prefix = ["","double_","triple_"][n-1]
            cells[prefix+"top"+("_"+side if side else "")] = cell(crown,col)
            cells[prefix+("side_"+side if side else "sides")] = cell(body,col)
        if n == 1:
            cells["icon"] = crown
    return cells


def digest(path):
    return hashlib.sha256(path.read_text(encoding="utf-8").encode("utf-8")).hexdigest()


def plans(motifs):
    for family, cells in (("arch",arches(motifs)), ("alcove",alcoves(motifs))):
        directory = ASSETS / "authoring_models/block" / family
        if family == "arch":
            directory /= "gothic"
        sources = {p.relative_to(ASSETS).as_posix():digest(p)
                   for p in sorted(directory.glob(family+"_gothic_*.json"))
                   if not p.stem.endswith("single_base")}
        yield family, dict(sources=sources, cells={k:[f for _,f in v] for k,v in cells.items()})


def encode(data):
    return (json.dumps(data, separators=(",",":"),allow_nan=False)+"\n").encode()


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check",action="store_true")
    parser.add_argument("--oikos",type=Path)
    parser.add_argument("--extract",action="store_true")
    args = parser.parse_args()
    if args.extract and (args.check or not args.oikos):
        parser.error("--extract needs --oikos and may not be used with --check")
    if args.extract:
        SOURCE.write_bytes(encode(extract(args.oikos)))
    motifs = json.loads(SOURCE.read_bytes())
    if args.oikos and encode(extract(args.oikos)) != encode(motifs):
        raise ValueError("The Oikos carving has changed. Check every fitted opening.")
    for family, data in plans(motifs):
        path = OUTPUT / (family+".json")
        result = encode(data)
        if args.check:
            if not path.exists() or path.read_bytes().replace(b"\r\n",b"\n") != result:
                raise ValueError(f"Stale Gothic cells: {path}")
        else:
            path.parent.mkdir(exist_ok=True,parents=True)
            path.write_bytes(result)
        print(f"Gothic {family}: {len(data['cells'])} fitted cells, {len(result)} bytes")


if __name__ == "__main__":
    main()
