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
from mesh_panel_order import panel_order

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
    # Explicit vertices and legacy offsets are geometry, never material.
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


# These shipped end-cap joins include incident-edge bindings. Never infer
# new depth changes from the spacing between two surfaces. The fingerprint
# covers source SHA, face addresses, every oriented panel and every binding.
FROZEN_CAPS = {
    "models/block/surround/gothic_ornate/surround_gothic_ornate_plinth.json":
        "97befcd70e28318e67e284d9663d356352244f2c6e4a9f4e979a89f53cfd6cf8",
    "models/block/surround/gothic_ornate/surround_gothic_ornate_plinth_lh.json":
        "60f9c8a238284db953068cdeade2f27633d3a72eca97fc9584faf6ec74f769b1",
    "models/block/surround/gothic_ornate/surround_gothic_ornate_plinth_rh.json":
        "0b03c852eaa28a8b12c879f93fceaafea00e5998b99dfebcb38680aa1dcc632d",
    "models/block/surround/gothic_ornate/surround_gothic_ornate_shaft.json":
        "80af466b031751a7bbf4ac9351e54c51cd3d07a3dc18ec93ecafea0cb1f2f2d4",
    "models/block/surround/gothic_ornate/surround_gothic_ornate_shaft_lh.json":
        "bc7c6cb0d0eb3e9d30f3806750a05ad647c3abbf112471cac117ed8ef1a6ecbf",
    "models/block/surround/gothic_ornate/surround_gothic_ornate_short_jamb.json":
        "11fee1e0680571521f30b7a2d6af06f7f75941e2800b90604f4650846931ea08",
    "models/block/surround/gothic_ornate/surround_gothic_ornate_short_jamb_lh.json":
        "335d92d1cc2d81872cb575ed28cabd5293e61c251e9b8e1489caccfe843378b7",
    "models/block/surround/gothic_ornate/surround_gothic_ornate_short_jamb_rh.json":
        "37bfb16d1b2ef9fb708fc6cf1bb438d440285108411d0c977f891b969261703d",
    "models/block/surround/guilloche/surround_guilloche_hearth.json":
        "9b2a1913674755668fd4decf4cb21a76608b3371f47eb7a2a9126b58573196be",
}


def reviewed_caps(previous):
    result = {}
    for key, expected in FROZEN_CAPS.items():
        plan = previous.get(key)
        if not plan or group_digest(plan) != expected:
            raise ValueError(f"{key}: missing or edited legacy cap plan. Review the cap and incident edges.")
        source = ASSETS / key
        if not source.is_file() or digest(source) != plan["sha256"]:
            raise ValueError(f"{key}: missing or edited cap master. Rebuild the shared outline and "
                             f"incident edges for face addresses {plan['groups'][0][0]} before regeneration.")
        result[key] = plan
    print(f"Retaining {len(result)} hash-verified legacy cap joins. Automatic depth changes are disabled.")
    return result


# These families still need the released fallback and compiled plan together.
# Running this compiler directly must not silently bless an edited legacy
# master by replacing its recorded digest.
FROZEN_RAW = ("arch_georgian_", "arch_romanesque_", "alcove_georgian_")
RAW_PLAN_SHA256 = "f0c608cdaf869d5811b0dce50ca099c9393aaaca366cb5e54b0282276f4f011a"


def check_raw_bindings(plans, previous):
    def frozen(data):
        return {k: value for k, value in data.items() if Path(k).stem.startswith(FROZEN_RAW)}

    old, new = frozen(previous), frozen(plans)
    for key in sorted(old.keys() | new.keys()):
        if group_digest(old.get(key)) != group_digest(new.get(key)):
            raise ValueError(f"{key}: changed frozen raw binding. Review the master, icon and assembled "
                             "joins together before changing this surface plan.")
    encoded = json.dumps(old, sort_keys=True, separators=(",", ":")).encode()
    if hashlib.sha256(encoded).hexdigest() != RAW_PLAN_SHA256:
        raise ValueError("Frozen arch or alcove plan drift in surfaces/raw.json. Review the master digests.")


def verify_legacy_faces(root):
    """Check all raw models before selection, even icons and uncompiled parts.

    Only unchanged fallback masters may contain historical normal offsets.
    Neither a matching family prefix nor an unrecognised new filename grants
    an exception. The manifest is review evidence, never generator output.
    """
    manifest = Path(__file__).with_name("validation") / "legacy_raw_masters.json"
    from authoring_surfaces import FROZEN_JOINS

    reviewed = json.loads(manifest.read_bytes())
    for path in sorted(root.rglob("*.json")):
        name = path.relative_to(root).as_posix()
        body = path.read_bytes()
        if path.stem in FROZEN_JOINS:
            expected, conflict = FROZEN_JOINS[path.stem]
            if digest(path) != expected:
                raise ValueError(f"{name}: unresolved Gothic overlap at {conflict}. Review the assembly.")
        if name in reviewed:
            if digest(path) != reviewed[name]:
                raise ValueError(f"{name}: changed legacy fallback. Review its face ownership, "
                                 "icon and compiled plan before regeneration.")
            continue
        for i, element in enumerate(json.loads(body).get("elements", [])):
            for side, face in element.get("faces", {}).items():
                if "erydon_normal_offset" in face:
                    raise ValueError(f"{path}: elements[{i}].{side} contains a new normal offset. "
                                     "Resolve the exposed surfaces before compiling.")


def build(raw):
    root = ASSETS / ("authoring_models" if raw else "models") / "block"
    templates = {}
    counts = defaultdict(Counter)
    sources = {}
    reference = ASSETS / "meshes/surfaces" / ("raw.json" if raw else "standard.json")
    previous = json.loads(reference.read_text(encoding="utf-8")) if reference.is_file() else {}
    if raw:
        verify_legacy_faces(root)
    frozen = {} if raw else reviewed_caps(previous)
    for family in (RAW_FAMILIES if raw else FAMILIES):
        for path in sorted((root/family).rglob("*.json")):
            if "icon" in path.stem:
                continue
            doc = json.loads(path.read_text(encoding="utf-8-sig"))
            if len(doc.get("elements", [])) < 2:
                continue
            stats = counts[family]
            stats["masters"] += 1
            key = path.relative_to(ASSETS).as_posix()
            if key in frozen:
                templates[key] = frozen[key]
                sources[key] = family, doc
                continue
            covered = set()
            if raw and path.stem.startswith("alcove_georgian_") and path.name != Path(BACK).name:
                covered = covered_by_back(doc)
            if not raw and path.stem in SWEPT:
                groups = swept_groups(path.stem, doc)
            else:
                groups = budget(candidate_groups(doc, raw, covered))
            if raw and groups and findings(apply_raw(doc, groups)):
                # A source group can also conflict with an incompatible neighbour.
                # Preserve all of its original offsets in this case.
                groups = [g for g in groups if not any("erydon_normal_offset" in doc["elements"][i//6]["faces"][DIRECTIONS[i%6]] for i in g[0])]
                if groups and findings(apply_raw(doc, groups)):
                    groups = []
            if not groups:
                continue
            templates[key] = dict(sha256=digest(path), groups=groups)
            if covered and any(not pieces for ids, pieces in groups):
                templates[key]["back"] = digest(ASSETS/BACK)
            sources[key] = family, doc
    if raw:
        protect_alcove_joins(root, templates)
        check_raw_bindings(templates, previous)
    else:
        preserve_order(templates, previous)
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


# The same pinned Shapely wheel version produces a different cap partition on
# Windows. The base profile differs too. Do not round away those differences,
# substitute this result for a shipped mesh, or accept any unknown variation.
# Each entry pins the source, approved groups and known alternate groups.
FROZEN_SWEEPS = {
    "models/block/column/circular/column_circular_base.json": (
        "658f22e289b258ffc1d99ffb7ced81cbcfd71dc82801b964c311fe531704723b",
        "5809c81773c9add296913656fca4985586bdfdef5450d617252fd26127b7b86a",
        "62d001c5007da98a8690a2479c3a58539d7002ddc2abcc1dac6ac2ed11f04ad4"),
    "models/block/column/circular/column_circular_pillar.json": (
        "fe2e1a14dcfe344f85a051ceeba1dc3bdbdbd0e3a74df909f3a5ba289885f0fc",
        "9ea513e71dae2c8bab98f39eaca742fb9a563cfe5975725221684a56fa3000f1",
        "0b6fc2fe3d3b9c91ca703e205434fb95ee1382d9f512171b3b7ecf9a8669d5f7"),
}


def group_digest(groups):
    return hashlib.sha256(json.dumps(groups, separators=(",", ":")).encode()).hexdigest()


def preserve_order(data, previous):
    for key, (source, approved, alternate) in FROZEN_SWEEPS.items():
        plan, old = data.get(key, {}), previous.get(key, {})
        if plan.get("sha256") != source:
            raise ValueError(f"{key}: missing or edited swept master. Review the source and cap joins together.")
        candidate = group_digest(plan["groups"])
        if candidate == approved:
            continue
        if (candidate != alternate or old.get("sha256") != source
                or group_digest(old.get("groups")) != approved):
            raise ValueError(f"{key}: unreviewed sweep {candidate} or missing/changed approved mesh. "
                             "Regeneration blocked. Review the outer profile and cap partition.")
        print(f"{key}: retaining frozen, hash-verified groups. The platform sweep differs.")
        plan["groups"] = old["groups"]

    for key, plan in data.items():
        if key in FROZEN_SWEEPS or key in FROZEN_CAPS:
            continue
        old = previous.get(key, {})
        if plan["sha256"] != old.get("sha256"):
            continue
        by_source = {tuple(ids): faces for ids, faces in old["groups"]}
        plan["groups"] = [(ids, panel_order(faces, by_source.get(tuple(ids), [])))
                          for ids, faces in plan["groups"]]


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    pending = {}
    for kind in ("raw", "standard"):
        data = build(kind == "raw")
        path = OUT / f"{kind}.json"
        # One line per master keeps individual changes reviewable.
        text = "{\n" + ",\n".join(json.dumps(k) + ":" + json.dumps(v, separators=(",", ":"))
                                  for k, v in sorted(data.items())) + "\n}\n"
        if args.check:
            if path.read_text(encoding="utf-8") != text:
                raise SystemExit(f"Stale surface meshes in {path.name}")
        elif not path.is_file() or path.read_text(encoding="utf-8") != text:
            pending[path] = text
    # Preflight both plans before writing either. A blocked sweep must not
    # leave an unrelated raw plan partially regenerated.
    for path, text in pending.items():
        OUT.mkdir(parents=True, exist_ok=True)
        path.write_text(text, encoding="utf-8", newline="\n")


if __name__ == "__main__":
    main()
