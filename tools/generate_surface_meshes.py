"""Compile shared, opaque, planar regions for the ERYDON model loaders.

The original models remain the editable sources and the resource-pack fallback.
Store only changed regions, keyed by element and face, once per geometry master.
Requires the same Shapely version as generate_large_column_meshes.
"""
from __future__ import annotations

import argparse
import copy
import hashlib
import json
import math
import struct
from collections import Counter, defaultdict
from pathlib import Path

from shapely import Polygon, STRtree, set_precision, unary_union

import model_z_fighting_safety as audit
from generate_large_column_meshes import SEAMS, polygons, prism_faces, quadrangulate

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets/erydon"
OUT = ASSETS / "meshes/surfaces"
DIRECTIONS = ("down", "up", "north", "south", "west", "east")
# Windows, large columns, slopes, glazing and coping have dedicated renderers.
# The following use repeat-mapped stone and untransformed component bakes.
FAMILIES = ("column/circular", "column/square", "cornice", "surround",
            "arch/modern", "ceiling/coffered", "chimney/circular")
RAW_FAMILIES = ("arch", "alcove", "column/gothic")
GRID = 1e-8


def digest(path):
    return hashlib.sha256(path.read_bytes().replace(b"\r\n", b"\n").replace(b"\r", b"\n")).hexdigest()


def address(face):
    return face.element_index * 6 + DIRECTIONS.index(face.face_name)


def components(shapes):
    """Join touching and overlapping regions, keeping disconnected islands separate."""
    tree = STRtree(shapes)
    remaining = set(range(len(shapes)))
    for start in range(len(shapes)):
        if start not in remaining:
            continue
        remaining.remove(start)
        found = [start]
        for index in found:
            for other in tree.query(shapes[index], predicate="intersects"):
                if other in remaining:
                    remaining.remove(other)
                    found.append(int(other))
        if len(found) > 1:
            yield sorted(found)


def material(face, raw):
    props = face.face
    if props.get("texture") not in ("#stone", "#all", "#wall", "#colour"):
        return None
    if not face.element.get("shade", True) or "tintindex" in props or "uv" in props:
        return None
    if not raw and (props.get("rotation", 0) or face.element.get("rotation", {}).get("angle", 0)):
        return None
    # Explicit vertices and a reviewed separation are geometry, never material.
    return json.dumps({k: v for k, v in props.items()
                       if k not in ("erydon_vertices", "erydon_normal_offset")}, sort_keys=True)


def triangles(points):
    return (audit._cross(audit._sub(b, points[0]), audit._sub(c, points[0]))
            for b, c in zip(points[1:], points[2:]))


def tessellate(records, shapes, axes, raw):
    """Preserve the common projection and winding after conversion to float."""
    base = records[0]
    normal = base.normal
    axis, u, v = axes
    if any(abs(audit._dot(normal, p) - base.plane_d) > GRID for f in records for p in f.vertices):
        return None
    source = unary_union(shapes)
    region = set_precision(source, GRID).simplify(GRID)
    overlay = sum(s.area for s in shapes) - source.area > GRID
    result = []
    for poly in polygons(region):
        for piece in quadrangulate(poly):
            if Polygon(piece).exterior.is_ccw != (normal[axis] > 0):
                piece.reverse()
            points = []
            for x, y in piece:
                point = [0., 0., 0.]
                point[u], point[v] = x, y
                point[axis] = (base.plane_d - normal[u]*x - normal[v]*y)/normal[axis]
                points.append(float_point(point))
            if any(audit._dot(n, normal) < GRID for n in triangles(points)):
                return None
            if raw and audit._raw_closest_direction(points) != audit._raw_closest_direction(base.vertices):
                return None
            result.append(points)
    # Spend extra faces on actual overlaps only. Keep a per-master budget too.
    if not result or (not overlay and len(result) >= len(records)):
        return None
    if len(result) > len(records) * 2:
        return None
    projected = [Polygon([(p[u], p[v]) for p in piece]) for piece in result]
    if not all(p.is_valid for p in projected):
        return None
    target = unary_union(projected)
    if (target.symmetric_difference(source).area > 1e-4
            or abs(sum(p.area for p in projected) - target.area) > 1e-7):
        return None
    # Every edge internal to the partition must have a reciprocal edge.
    edges = Counter((a, b) for p in result for a, b in zip(p, p[1:] + p[:1]))
    exposed = sum(math.hypot(a[u]-b[u], a[v]-b[v]) for a, b in edges if (b, a) not in edges)
    if abs(exposed-target.length) > 1e-6:
        return None
    return result


def generated_element(face, points):
    data = dict(face)
    data.pop("erydon_normal_offset", None)
    data["erydon_vertices"] = [list(p) for p in (points + points[-1:])[:4]]
    return {"from": [0, 0, 0], "to": [16, 16, 16], "faces": {"north": data}}


def apply_raw(doc, groups):
    result = copy.deepcopy(doc)
    for ids, pieces in groups:
        for index in ids:
            face = result["elements"][index//6]["faces"].pop(DIRECTIONS[index%6])
        for piece in pieces:
            result["elements"].append(generated_element(face, piece))
    return result


# These shafts and collars use overlapping stone strips. Use the same profile
# sweep as large columns, at native size. The stagger ranges are in model units.
SWEPT = {
    "column_circular_pillar": ((0, .009, 0), (15.993, 16, 16)),
    "column_square_pillar_shared": ((0, .004, 0), (15.995, 16, 16)),
    "chimney_circular_large_upper": ((0, .002, 0), (.998, 1, 1), (14.998, 15.002, 15), (15.998, 16, 16)),
    "column_circular_base": SEAMS["base"],
}


def float_point(point):
    return struct.unpack("fff", struct.pack("fff", *point))


def swept_groups(name, doc):
    """Exterior only, preserving holes, with culling restricted to true cell boundaries."""
    ids, pieces = defaultdict(list), defaultdict(list)
    boxes = []
    for index, element in enumerate(doc["elements"]):
        rotation = audit._parse_vanilla_rotation(element.get("rotation"))
        if rotation and rotation[0] != "y":
            raise ValueError(f"Unexpected axis in {name}")
        for face, material in element["faces"].items():
            if (material["texture"] != "#stone" or "uv" in material or "tintindex" in material
                    or not element.get("shade", True)):
                raise ValueError(f"Unexpected binding in {name}")
            ids[material.get("cullface")].append(index * 6 + DIRECTIONS.index(face))
        lo, hi = [list(element[key]) for key in ("from", "to")]
        for p in (lo, hi):
            for a, b, plane in SWEPT[name]:
                if a-GRID <= p[1] <= b+GRID:
                    p[1] = plane
                    break
        boxes.append(dict(lo=lo, hi=hi, rotation=rotation))

    for face in prism_faces(boxes):
        points = [float_point(p) for p in face["points"]]
        if any(value < 0 or value > 16 for p in points for value in p):
            raise ValueError(f"Out of bounds in {name}")
        normal = face["normal"]
        # Roundoff on an almost straight edge can collapse a quad's first
        # triangle. Use the other diagonal when it has a valid winding.
        if len(points) == 4 and min(audit._dot(n, normal) for n in triangles(points)) <= GRID:
            points = points[1:] + points[:1]
        if min(audit._dot(n, normal) for n in triangles(points)) <= GRID:
            raise ValueError(f"Invalid winding in {name}: {points}")
        cull = None
        for axis, pair in enumerate((("west", "east"), ("down", "up"), ("north", "south"))):
            for side, direction in enumerate(pair):
                if direction in ids and normal[axis] * (side*2-1) > .99999 and all(p[axis] == side*16 for p in points):
                    cull = direction
        pieces[cull].append(points)
    if not pieces.keys() <= ids.keys() or sum(map(len, pieces.values())) > sum(map(len, ids.values())):
        raise ValueError(f"Invalid cull group or over budget in {name}")
    return [(group, pieces[cull]) for cull, group in ids.items()]


def buried_faces(faces):
    """A face strictly inside a closed opaque convex box cannot reach the eye.

    Never infer solids from open meshes. Cull-dependent covers are safe only
    when that same test also removes the buried face.
    """
    by_element = defaultdict(list)
    for face in faces:
        by_element[face.element_index].append(face)
    boxes = []
    for index, walls in by_element.items():
        if len(walls) != 6 or any(f.face.get("texture") not in ("#stone", "#all", "#colour")
                                  or "tintindex" in f.face for f in walls):
            continue
        textures = {f.face["texture"] for f in walls}
        culls = {f.face.get("cullface") for f in walls} - {None}
        if len(textures) != 1 or len(culls) > 1:
            continue
        boxes.append((index, walls, textures.pop(), next(iter(culls), None)))
    for f in faces:
        if not f.element.get("shade", True) or "tintindex" in f.face:
            continue
        for index, walls, texture, cull in boxes:
            if (index == f.element_index or f.face.get("texture") != texture
                    or (cull and cull != f.face.get("cullface"))):
                continue
            if all(audit._dot(w.normal, p) < w.plane_d - .0001 for w in walls for p in f.vertices):
                yield address(f)
                break


# Every Georgian alcove state selects this back in addition to its side/top.
# The runtime checks the dependency and any structural pack overrides.
BACK = "authoring_models/block/alcove/alcove_georgian_single_back.json"


def covered_by_back(doc):
    """Let the common back own coincident faces entirely within its footprint."""
    back = json.loads((ASSETS/BACK).read_text(encoding="utf-8-sig"))
    box, = back["elements"]
    if (box["from"] != [0, 0, 0] or box["to"] != [16, 16, 2]
            or "rotation" in box or box["faces"]["north"] != {"texture": "#stone"}):
        raise ValueError("Review the changed Georgian alcove back before compiling")
    clean = copy.deepcopy(doc)
    for e in clean["elements"]:
        for f in e["faces"].values():
            f.pop("erydon_normal_offset", None)
    rotations = audit._raw_group_state(clean, len(clean["elements"]))[0]
    faces, errors = audit._build_faces(clean["elements"], raw_group_rotations=rotations)
    if errors:
        return set()
    return {address(f) for f in faces
            if f.normal[2] < -1 + GRID and f.face.get("texture") == "#stone" and set(f.face) <= {"texture", "erydon_vertices"}
            and all(-GRID <= x <= 16+GRID and -GRID <= y <= 16+GRID and abs(z) < GRID
                    for x, y, z in f.vertices)}


def candidate_groups(doc, raw, covered=()):
    clean = copy.deepcopy(doc)
    if raw:
        culling = audit._raw_cull_boundary_state(doc)
        for e in clean["elements"]:
            for face in e["faces"].values():
                face.pop("erydon_normal_offset", None)
    rotations = audit._raw_group_state(clean, len(clean["elements"]))[0] if raw else None
    faces, errors = audit._build_faces(clean["elements"], raw_group_rotations=rotations)
    if any(e["reason"] != "zero-thickness element is unsupported" for e in errors):
        return
    hidden = set(covered) if raw else set(buried_faces(faces))
    if hidden:
        yield sorted(hidden), []
    planes = defaultdict(list)
    for face in faces:
        if address(face) in hidden:
            continue
        binding = material(face, raw)
        if not binding:
            continue
        if raw:
            key = f"/elements/{face.element_index}/faces/{face.face_name}"
            effective = culling.get(key, False)
        else:
            effective = bool(face.face.get("cullface"))
        normal = tuple(round(x, 8) for x in face.normal)
        projection = audit._raw_closest_direction(face.vertices) if raw else face.face_name
        planes[normal, round(face.plane_d, 8), binding, projection, effective].append(face)

    for (normal, _, _, projection, effective), plane in planes.items():
        if len(plane) < 2:
            continue
        axis = max(range(3), key=lambda i: abs(normal[i]))
        u, v = (axis+1) % 3, (axis+2) % 3
        shapes = [Polygon([(p[u], p[v]) for p in f.vertices]) for f in plane]
        if not all(s.is_valid and s.area > GRID for s in shapes):
            continue
        for indices in components(shapes):
            records = [plane[i] for i in indices]
            if not raw and any(p[u] < 0 or p[u] > 16 or p[v] < 0 or p[v] > 16
                               for f in records for p in f.vertices):
                continue
            output = tessellate(records, [shapes[i] for i in indices], (axis, u, v), raw)
            if not output:
                continue
            if raw and "cullface" in records[0].face:
                probe = {"elements": [generated_element(records[0].face, p) for p in output]}
                if any(x != effective for x in audit._raw_cull_boundary_state(probe).values()):
                    continue
            yield [address(f) for f in records], output


def budget(candidates):
    groups = sorted(candidates, key=lambda g: (len(g[1])-len(g[0]), g[0]))
    chosen = []
    saved = 0
    for ids, pieces in groups:
        if saved + len(ids) >= len(pieces):
            saved += len(ids) - len(pieces)
            chosen.append((ids, pieces))
    return chosen


def findings(document):
    result = audit.scan_model_document(document, relative_path="surface.json", source_sha256="",
                                       raw_authoring=True, enable_raw_transforms=True)
    return [f for f in result["findings"] if f["orientation"] == "same" and f["plane_quality"] == "exact"]


def protect_alcove_joins(root, templates):
    """Reject regions involved in any new overlap between independent components.

    Test the actual float vertices, including the shared back, adjacent cells
    and repeated middle sections. Removing one region restores its authored
    faces, which can in turn constrain another region.
    """
    import georgian_alcove_coplanar as alcove

    files = sorted((root/"alcove").glob("alcove_georgian_*.json"))
    docs = {p.name: json.loads(p.read_text(encoding="utf-8-sig")) for p in files}
    keys = {p.name: p.relative_to(ASSETS).as_posix() for p in files}
    while True:
        models, owners = {}, {}
        for name, doc in docs.items():
            groups = templates.get(keys[name], {}).get("groups", [])
            models[name] = apply_raw(doc, groups)["elements"]
            owners[name] = [None] * len(doc["elements"]) + [
                (keys[name], i) for i, (_, pieces) in enumerate(groups) for _ in pieces]
        reject = defaultdict(set)
        for width in range(1, 4):
            for height in range(1, 5):
                parts = ["single"] if height == 1 else ["base"] + ["middle"] * (height - 2) + ["top"]
                elements, regions = [], []
                for row, part in enumerate(parts):
                    for column in range(width):
                        for name in alcove.state_children(width, column, part):
                            elements.extend(alcove._translate(e, column * 16, row * 16) for e in models[name])
                            regions.extend(owners[name])
                for conflict in findings({"elements": elements}):
                    ids = [regions[conflict[end]["element"]] for end in ("a", "b")]
                    if not any(ids):
                        raise ValueError(f"Unresolved authored overlap in {width}x{height} alcove")
                    for source in filter(None, ids):
                        reject[source[0]].add(source[1])
        if not reject:
            return
        for key, blocked in reject.items():
            groups = templates[key]["groups"]
            templates[key]["groups"] = budget(g for i, g in enumerate(groups) if i not in blocked)
            if not templates[key]["groups"]:
                del templates[key]


def end_caps(doc, groups):
    """Undo bounded .001-unit outward staggers on overlapping stone end caps.

    A rotation about the cap's normal leaves its depth unchanged. Only move
    those endpoints, carrying the incident side vertices and their existing UVs
    with them. Do not quantise arbitrary model coordinates or bridge air.
    """
    from dataclasses import replace
    faces, errors = audit._build_faces(doc["elements"])
    if any(e["reason"] != "zero-thickness element is unsupported" for e in errors):
        return []
    occupied = {i//6 for ids, _ in groups for i in ids}
    sections = defaultdict(list)
    planes = defaultdict(list)
    for f in faces:
        axis = max(range(3), key=lambda i: abs(f.normal[i]))
        if abs(f.normal[axis]) < 1 - GRID:
            continue
        u, v = (axis+1) % 3, (axis+2) % 3
        shape = Polygon([(p[u], p[v]) for p in f.vertices])
        sign = 1 if f.normal[axis] > 0 else -1
        planes[axis, sign, round(f.plane_d, 7)].append((f, shape))
        elem = f.element
        rot = elem.get("rotation", {})
        if (f.element_index in occupied or f.face.get("texture") != "#stone"
                or not elem.get("shade", True) or "uv" in f.face or "tintindex" in f.face
                or (rot.get("angle", 0) and rot.get("axis") != "xyz"[axis])
                or any(p[u] < 0 or p[u] > 16 or p[v] < 0 or p[v] > 16 for p in f.vertices)
                or elem["to"][axis] - elem["from"][axis] < .05):
            continue
        # Staggered ends have identical fractional parts modulo the old step.
        phase = round(f.plane_d - round(f.plane_d * 1000) / 1000, 7)
        sections[axis, sign, phase, f.face.get("cullface")].append((f, shape))

    candidates = []
    for (axis, sign, _, _), items in sections.items():
        if len(items) < 2:
            continue
        items.sort(key=lambda pair: pair[0].plane_d)
        first = 0
        while first < len(items):
            stop = first + 1
            while stop < len(items) and items[stop][0].plane_d - items[first][0].plane_d <= .008 + GRID:
                stop += 1
            cluster = items[first:stop]
            first = stop
            if len(cluster) < 2:
                continue
            footprints = [poly for f, poly in cluster]
            for selected in components(footprints):
                shapes = [footprints[i] for i in selected]
                records = [cluster[i][0] for i in selected]
                depth = records[0].plane_d
                if records[-1].plane_d - depth < .00099:
                    continue
                region = unary_union(shapes)
                if sum(p.area for p in shapes) - region.area < GRID:
                    continue
                ids = {address(f) for f in records}
                if any(address(f) not in ids and region.intersection(poly).area > GRID
                       for f, poly in planes[axis, sign, round(depth, 7)]):
                    continue
                def flattened(p):
                    return tuple(depth * sign if i == axis else coord for i, coord in enumerate(p))
                aligned = [replace(f, plane_d=depth, vertices=tuple(map(flattened, f.vertices))) for f in records]
                output = tessellate(aligned, shapes, (axis, (axis+1)%3, (axis+2)%3), False)
                if not output or len(output) > len(ids):
                    continue
                moves = [[f.element_index, axis, round(f.plane_d * sign, 8), round(depth * sign, 8)]
                         for f in records if f.plane_d - depth > GRID]
                candidates.append((sorted(ids), output, moves))

    result = []
    for group in sorted(candidates, key=lambda g: (len(g[1])-len(g[0]), g[0])):
        if not any(i//6 in occupied for i in group[0]):
            occupied.update(i//6 for i in group[0])
            result.append(group)
    return result


def build(raw):
    root = ASSETS / ("authoring_models" if raw else "models") / "block"
    templates = {}
    counts = defaultdict(Counter)
    sources = {}
    for family in (RAW_FAMILIES if raw else FAMILIES):
        for path in sorted((root/family).rglob("*.json")):
            if "icon" in path.stem:
                continue
            doc = json.loads(path.read_text(encoding="utf-8-sig"))
            if len(doc.get("elements", [])) < 2:
                continue
            stats = counts[family]
            stats["masters"] += 1
            moves = []
            covered = set()
            if raw and path.stem.startswith("alcove_georgian_") and path.name != Path(BACK).name:
                covered = covered_by_back(doc)
            if not raw and path.stem in SWEPT:
                groups = swept_groups(path.stem, doc)
            else:
                groups = budget(candidate_groups(doc, raw, covered))
                if not raw:
                    for ids, pieces, changes in end_caps(doc, groups):
                        groups.append((ids, pieces))
                        moves.extend(changes)
            if raw and groups and findings(apply_raw(doc, groups)):
                # A source group can also conflict with an incompatible neighbour.
                # Preserve all of its original offsets in this case.
                groups = [g for g in groups if not any("erydon_normal_offset" in doc["elements"][i//6]["faces"][DIRECTIONS[i%6]] for i in g[0])]
                if groups and findings(apply_raw(doc, groups)):
                    groups = []
            if not groups:
                continue
            key = path.relative_to(ASSETS).as_posix()
            templates[key] = dict(sha256=digest(path), groups=groups)
            if covered and any(not pieces for ids, pieces in groups):
                templates[key]["back"] = digest(ASSETS/BACK)
            if moves:
                templates[key]["moves"] = moves
                stats["welds"] += len(moves)
            sources[key] = family, doc
    if raw:
        protect_alcove_joins(root, templates)
    for key, data in templates.items():
        family, doc = sources[key]
        stats = counts[family]
        groups = data["groups"]
        stats["compiled"] += 1
        stats["in"] += sum(len(g[0]) for g in groups)
        stats["out"] += sum(len(g[1]) for g in groups)
        stats["offsets"] += sum("erydon_normal_offset" in doc["elements"][i//6]["faces"][DIRECTIONS[i%6]]
                                for ids, pieces in groups for i in ids)
    for family, stats in counts.items():
        print(family, dict(stats))
    return templates


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    for kind in ("raw", "standard"):
        data = build(kind == "raw")
        path = OUT / f"{kind}.json"
        # One line per master keeps individual changes reviewable.
        text = "{\n" + ",\n".join(json.dumps(k) + ":" + json.dumps(v, separators=(",", ":"))
                                  for k, v in sorted(data.items())) + "\n}\n"
        if args.check:
            if path.read_text(encoding="utf-8") != text:
                raise SystemExit(f"Stale surface meshes in {path.name}")
        else:
            OUT.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
