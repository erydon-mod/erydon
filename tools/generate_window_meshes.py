"""Derive the stone shells of placed ERYDON windows from their reviewed model masters.

Requires the existing authoring-only Shapely dependency. The runtime binds the
resolved stone sprite, retaining the original glazing and all other components.
"""
import argparse
from collections import Counter, defaultdict
import hashlib
import json
import math
from pathlib import Path
import struct

from shapely import set_precision, snap
from shapely.geometry import LineString, Point, Polygon, box
from shapely.geometry.polygon import orient
from shapely.ops import unary_union

import model_z_fighting_safety as audit
from generate_large_column_meshes import polygons, quadrangulate, sub
from mesh_panel_order import panel_order

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets/erydon"
MODELS = ASSETS / "models/block/window"
OUTPUT = ASSETS / "meshes/windows.json"
GRID = 1e-9

# Indices identify individual, native opaque elements. The digest locks the
# selection to the reviewed geometry, even when a pack changes the master.
GOTHIC = "gothic/window_gothic_head"
GEORGIAN = "french_georgian/window_french_georgian_"
ARCH = "arch/window_arch_"
REVIEWED = {
    GOTHIC: "5089e41afe440ca94c4b764a3a66cf55d6b86c742385b3305569b173e5840e41",
    GEORGIAN + "closed_upper_single": "d907ba7d851b11f2cdfe573cb6eb521bb5d230afe5e49917713e0ccfa954f248",
    GEORGIAN + "open_upper_single_mid": "e1bdc420a64bc5e0d277b08d68931492bcafdf0904259a85504279b61f534337",
    GEORGIAN + "open_upper_single_lh": "e234d756fefac9034cf0b33eddd5b6ff72a2e3eab341c846888515a3df34987c",
    GEORGIAN + "open_upper_single_rh": "ecfb9d33b673e2bc7008fe1f0e5e10a35ba3015b4241dd1421954f36e8fd110f",
    GEORGIAN + "open_upper_single_edge_lh": "2a0e7963d99e450c95d117ddfc90bf3de77fd34cb52380ba4b6d8b2708f272ad",
    GEORGIAN + "open_upper_single_edge_rh": "d5c5bc10b7c3c795fca6f6f7557d36092f48b41221fddfd3d9f90861d840b3b8",
    ARCH + "single_upper": "ceaa219ab5287836657b4d9674448d90e0432b708088514a87ff45c50ff473e1",
    ARCH + "multi_upper": "1be73ec01cec46cd8acf5f8d8590d49354b06fc181921d15e7c7a0fbb59b2af6",
}
# These masters participate in corner cuts without changing the straight model.
CORNER_PARTS = {
    GEORGIAN + "sill": "4bcf8acbbcce6e7f8d5b4fa04ef022fdd6a274e2112b0972f61d72ac1055f798",
    GEORGIAN + "closed_lower_single": "baa145bdfb9e6793b316421d3d78fdb1b83380e7a52f7dc4e48940d8f28d97b0",
    GEORGIAN + "open_corner_post": "25f33459ba13852cd400db3d2afe111fc9899897dc5f573a8237b78de78e35f9",
}


def require(condition, message):
    if not condition:
        raise ValueError(message)


def points(element, face):
    rotation = audit._parse_vanilla_rotation(element.get("rotation"))
    corners = audit._local_face_vertices(element["from"], element["to"], face)
    return [audit._transform_vertex(p, rotation) for p in corners]


def mitred(profile):
    """Extend the long straight runs across tiny joint teeth."""
    def ring(path):
        runs = [(p, q) for p, q in zip(path.coords, list(path.coords)[1:]) if math.dist(p, q) > .15]
        result = []
        for (a, b), (c, d) in zip(runs[-1:] + runs[:-1], runs):
            if b == c:
                result.append(b)
                continue
            u, v, gap = sub(b, a), sub(d, c), sub(c, b)
            def det(x, y):
                return x[0]*y[1] - x[1]*y[0]
            if abs(det(u, v)) < GRID:
                require(abs(det(u, gap)) < GRID, "Separate parallel runs")
                continue  # straight continuation
            t = det(gap, v) / det(u, v)
            joint = (b[0]+t*u[0], b[1]+t*u[1])
            require(max(math.dist(joint, p) for p in (b, c)) < .09, "Unbounded mitre")
            result.append(joint)
        return result

    result = Polygon(ring(profile.exterior), [ring(r) for r in profile.interiors])
    require(result.is_valid and len(result.interiors) == len(profile.interiors), "Mitre changed topology")
    require(result.symmetric_difference(profile).area < .004, "Mitre changed too much area")
    return result


def segments(profile):
    shape = orient(profile, sign=1.)
    for ring in (shape.exterior, *shape.interiors):
        yield from zip(ring.coords, list(ring.coords)[1:])


def tiles(shape):
    """Counterclockwise pieces. Split weakly convex quads to avoid degenerate diagonals."""
    for part in polygons(shape):
        for tile in quadrangulate(part):
            if not Polygon(tile).exterior.is_ccw:
                tile.reverse()
            if len(tile) == 4:
                for i in range(4):
                    if Polygon([tile[i-1], tile[i], tile[(i+1) % 4]]).area < 1e-8:
                        a, b, c, d = tile[i:] + tile[:i]
                        yield [a, b, c]
                        yield [a, c, d]
                        break
                else:
                    yield tile
            else:
                yield tile


def nested(frame, full):
    # Node both contours at contacts, even where a stem ends halfway along a rail.
    # Keep the original unbroken rail edge on the front and rear faces.
    outer = set_precision(snap(frame, full, 1e-7), GRID)
    combined = set_precision(snap(full, frame, 1e-7), GRID)
    require(combined.covers(outer), "Nested contours required")
    return outer, combined, combined - outer


def shell(frame, full, depths, wing=None):
    """Extrude the two visible regions. Cut the shared contacts out of the sidewalls."""
    front, back, near_inset, far_inset = depths
    outline = set_precision(frame, GRID)
    outer, combined, inset = nested(frame, full)
    for shape, near, far in [(outline, front, back), (inset, near_inset, far_inset)]:
        for tile in tiles(shape):
            yield [(*v, near) for v in reversed(tile)]
        rear = shape if wing is None or far != back else shape - wing
        for tile in tiles(rear):
            yield [(*v, far) for v in tile]

    if wing is not None:
        wing = set_precision(snap(wing, outline, 1e-7), GRID)
        require(outline.covers(wing), "Unsupported sash overhang")
        for tile in tiles(wing):
            yield [(*v, 16.) for v in tile]
        for p, q in segments(wing):
            if not outline.boundary.covers(LineString([p, q])):
                yield [(*p, back), (*q, back), (*q, 16.), (*p, 16.)]

    # Only the exposed edges of the tracery need side panels.
    for part in polygons(inset):
        for p, q in segments(part):
            if combined.boundary.covers(LineString([p, q])):
                yield [(*p, near_inset), (*q, near_inset), (*q, far_inset), (*p, far_inset)]

    contacts = [(a, b) for a, b in segments(outer) if inset.boundary.covers(LineString([a, b]))]
    for p, q in segments(outline):
        # Parameterize this wall by distance along its edge and depth.
        line = LineString([p, q])
        knots = {0.: p, 1.: q}
        wall = box(0, front, 1, back)
        for a, b in contacts:
            if max(line.distance(Point(v)) for v in (a, b)) > 1e-7:
                continue
            lo, hi = (line.project(Point(v), normalized=True) for v in (a, b))
            knots[lo], knots[hi] = a, b
            wall = wall.difference(box(lo, near_inset, hi, far_inset))
        if wing is not None:
            for a, b in segments(wing):
                if not line.covers(LineString([a, b])):
                    continue
                lo, hi = (line.project(Point(v), normalized=True) for v in (a, b))
                knots[lo], knots[hi] = a, b
                wall = wall.union(box(lo, back, hi, 16))
        for tile in tiles(wall):
            yield [(*knots[t], z) for t, z in tile]


def float32(point):
    return struct.unpack("fff", struct.pack("fff", *point))


def validate(faces, frame, full, depths, wing=None):
    """Check the final single-precision polygons rather than the ideal profiles."""
    front, back, near_inset, far_inset = depths
    edges = Counter()
    volume = 0.
    caps = defaultdict(list)
    for face in faces:
        require(len(face) in (3, 4), "Unexpected face")
        edges.update(zip(face, face[1:] + face[:1]))
        a = face[0]
        for b, c in zip(face[1:], face[2:]):
            normal = audit._cross(audit._sub(b, a), audit._sub(c, a))
            require(audit._length(normal) > 1e-8, "Degenerate triangle")
            volume += audit._dot(a, audit._cross(b, c)) / 6
        if all(p[2] == a[2] for p in face):
            caps[round(a[2], 6)].append(Polygon([p[:2] for p in face]))
    require(all(count == 1 and edges[q, p] == 1 for (p, q), count in edges.items()),
            "Open edge, inconsistent winding or T-junction")
    require(set(caps) == set(depths) | ({16} if wing is not None else set()), "Unexpected depth")
    for z, parts in caps.items():
        target = frame if z in (front, back) else full - frame
        if wing is not None and z in (back, 16):
            target = wing if z == 16 else frame - wing
        union = unary_union(parts)
        require(abs(sum(p.area for p in parts) - union.area) < 1e-7, "Overlapping caps")
        require(target.symmetric_difference(union).area < .00005, "Coverage mismatch")
    expected = (back-front)*frame.area + (far_inset-near_inset)*(full.area-frame.area)
    if wing is not None:
        expected += wing.area * (16 - back)
    require(abs(volume - expected) < .0002, "Volume or winding mismatch")
    # Feed the vertices back to the stock overlap scanner. Give each face
    # a separate element because the scanner intentionally ignores self-pairs.
    elements = []
    for face in faces:
        vertices = [list(p) for p in (face + [face[-1]])[:4]]
        payload = {"texture": "#stone", "erydon_vertices": vertices}
        elements.append({"from": [0, 0, 0], "to": [16, 16, 16], "faces": {"north": payload}})
    doc = {"elements": elements}
    digest = hashlib.sha256(json.dumps(doc, sort_keys=True).encode()).hexdigest()
    report = audit.scan_model_document(doc, relative_path="window.json", source_sha256=digest,
                                       raw_authoring=True, enable_raw_transforms=True)
    require(report["status"] == "scanned" and not report["findings"], "Re-audit failed")
    return dict(paired_edges=len(edges)//2, volume=volume, triangles=sum(len(f)-2 for f in faces),
                overlap_findings=len(report["findings"]))


def profiles(name, model):
    """Select the independent head assembly. Lower rails, glazing and leads remain authored."""
    elements = model["elements"]
    stone = {i for i, e in enumerate(elements) if all(f["texture"] == "#stone" for f in e["faces"].values())}
    wing = None
    if name == GOTHIC:
        selected = stone
        inner = {i for i in selected if elements[i]["name"].startswith(("Central stem", "Lancet"))}
        depths = (0., 4., .57, 3.43)
    elif name.startswith(GEORGIAN):
        # The two long side jambs and fixed fanlight share a four-unit frame.
        # Leave the independent turned lower bars and the hinged uprights alone.
        selected = {i for i in stone if elements[i]["to"][1] >= 5.852}
        inner = {i for i in selected if elements[i]["to"][2] < 3}
        depths = (0., 4., .77, 2.23)
        for i in selected:
            e = elements[i]
            if e["to"][2] == 16:
                wing = box(*e["from"][:2], *e["to"][:2])
    else:
        if name.endswith("single_upper"):
            outer = {19, 23, 24, 25, 26, 29, 30}
            inner = {20, 21, 22, 27, 28, 31, 46}
        else:
            outer = {26, 33, 34, 35}
            inner = {27, 28, 29, 30, 31, 32}
        selected = outer | inner
        # Keep the central arch band aligned across the left, right and middle sections.
        depths = (.372, 15.372, 1., 15.)
    require(selected <= stone, "Cannot replace a non-stone element")

    def shape(ids):
        parts = []
        for i in sorted(ids):
            e = elements[i]
            require(not e.get("rotation", {}).get("angle") or e["rotation"]["axis"] == "z", "Not a Z prism")
            footprint = Polygon([v[:2] for v in points(e, "north")])
            if wing is not None:
                # Meet the moving stiles at the bottom of their rail.
                footprint = footprint.difference(box(0, 4.852, 16, 4.856)) if e["from"][1] == 4.852 else footprint
            parts.append(footprint)
        return unary_union(parts).simplify(GRID)

    frame = shape(selected - inner)
    full = frame.union(shape(inner)).simplify(GRID)
    if name == GOTHIC:
        frame, full = mitred(frame), mitred(full)
    elif name.startswith(GEORGIAN):
        # Keep the .01-unit end returns at the lintel. Mitre only the aperture.
        full = frame.union(mitred(shape(inner))).simplify(GRID)
    else:
        # The masonry infill ends on the outer curve, never at the corners of
        # the buried construction blocks. Close their tiny enclosed cracks.
        frame = mitred(frame)
        infill = shape(inner)
        if name.endswith("single_upper"):
            # The two outer flutes reach Y=6. End the infill on that joint.
            infill = infill.intersection(box(0, 6, 16, 16))
        full = Polygon(frame.union(infill).exterior).simplify(.006)
        full = full.union(frame).simplify(GRID)
    return sorted(selected), frame, full, depths, wing


def generate(name):
    source = (MODELS / (name + ".json")).read_bytes().replace(b"\r\n", b"\n").replace(b"\r", b"\n")
    require(hashlib.sha256(source).hexdigest() == REVIEWED[name], f"Review changed window master {name}")
    model = json.loads(source)
    indices, frame, full, depths, wing = profiles(name, model)
    faces = [[float32(p) for p in face] for face in shell(frame, full, depths, wing)]
    validate(faces, frame, full, depths, wing)
    original = sum(len(model["elements"][i]["faces"]) for i in indices)
    print(f"{name}: {original} stone faces -> {len(faces)} panels")
    return dict(sha256=REVIEWED[name], elements=indices, faces=faces)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    data = {name: generate(name) for name in REVIEWED}
    reference = ASSETS / "meshes/windows.json"
    if reference.is_file():
        previous = json.loads(reference.read_text(encoding="utf-8"))
        for name, plan in data.items():
            old = previous.get(name, {})
            if old.get("sha256") == plan["sha256"] and old.get("elements") == plan["elements"]:
                plan["faces"] = panel_order(plan["faces"], old["faces"])
    for name, digest in CORNER_PARTS.items():
        source = (MODELS / (name + ".json")).read_bytes().replace(b"\r\n", b"\n").replace(b"\r", b"\n")
        require(hashlib.sha256(source).hexdigest() == digest, f"Review changed corner master {name}")
        data[name] = dict(sha256=digest, elements=[], faces=[])
    text = json.dumps(data, separators=(",", ":")) + "\n"
    if args.check:
        require(OUTPUT.read_text(encoding="utf-8") == text, "Stale window meshes")
    elif not OUTPUT.is_file() or OUTPUT.read_text(encoding="utf-8") != text:
        OUTPUT.parent.mkdir(parents=True, exist_ok=True)
        OUTPUT.write_text(text, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
