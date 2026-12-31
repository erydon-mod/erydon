"""Compile registered stone casements, 16-unit shared geometry and isolated repeat rules."""
import argparse
from collections import defaultdict
from math import pi, sin, cos, sqrt
import json
from pathlib import Path

from shapely import LineString, Polygon, box, get_parts, node, polygonize, set_precision, snap, union_all
from shapely.geometry.polygon import orient

from generate_window_meshes import polygons, tiles

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets"
ROOT = ASSETS / "erydon"
CTM = ASSETS / "minecraft/synapheia/erydon"
FAMILIES = ("modern", "romanesque", "byzantine")
SLOTS = {"pane": "glazing_crystal", "lead": "lead_black", "bronze": "cover_bronze_gloss",
         "mirror": "window_arch_mirror"}


def flat(shape, z, front, mat="stone", nodes=None):
    shape = shape.simplify(0)
    if nodes is not None:
        # Split the back of a sloping bar at each lead contact before rounding
        # to mesh precision. The two materials must share exact vertices.
        shape = snap(shape, nodes, 1e-6)
    for tile in tiles(shape):
        yield mat, [(x, y, z) for x, y in (reversed(tile) if front else tile)]


def segments(shape):
    for poly in polygons(shape):
        poly = orient(poly)
        for ring in (poly.exterior, *poly.interiors):
            yield from zip(ring.coords, list(ring.coords)[1:])


def sweep(volumes, lower=False, flush=False):
    """Skin each depth interval once, including opaque faces visible through glass."""
    levels = sorted({d for _, _, a, b in volumes for d in (a, b)})
    spans = defaultdict(list)
    previous = {}
    for i, z in enumerate(levels):
        end = levels[i+1] if i+1 < len(levels) else z
        active = defaultdict(list)
        for mat, shape, a, b in volumes:
            if a <= z < b:
                active[mat].append(shape)
        current = {mat: set_precision(union_all(shapes), 1e-8).simplify(0) for mat, shapes in active.items()}
        whole = union_all(list(current.values()))
        opaque = union_all([shape for mat, shape in current.items() if mat != "pane"])
        before = union_all(list(previous.values()))
        for material, shape in previous.items():
            nodes = previous.get("lead") if material == "stone" and "pane" in current else None
            yield from flat(shape-(whole if material == "pane" else opaque), z, False, material, nodes)
        for material, shape in current.items():
            yield from flat(shape-before, z, True, material)
        # The reveal continues uninterrupted behind the edge of the pane.
        for a, b in segments(opaque.simplify(0)):
            if lower and a[1] == b[1] and (a[1] == 16 or (a[1] == 0 and not flush)):
                continue
            m = "lead" if "lead" in current and current["lead"].covers(LineString([a, b])) else "stone"
            runs = spans[m, a, b]
            if runs and runs[-1][1] == z:
                runs[-1][1] = end
            else:
                runs.append([z, end])
        previous = current
    for (m, a, b), runs in spans.items():
        for near, far in runs:
            yield m, [(*a, near), (*b, near), (*b, far), (*a, far)]


def modern():
    # The inner crest follows the seven slopes of the small Modern arch.
    trace = [(1.28, 8.7217), (2.31605, 11.22295), (4.23105, 13.144), (6.74, 14.179),
             (9.26, 14.179), (11.76895, 13.144), (13.68395, 11.22295), (14.72, 8.7217)]
    crest = [(8 + (x-8)*6.5/6.72, 14.25+(y-14.179)*6.5/6.72) for x, y in trace]
    opening = Polygon([(1.5, 1.5)] + crest + [(14.5, 1.5)])
    yield from sweep([("stone", box(0, 0, 16, 16)-opening, 0, 4),
                      ("pane", opening, 1.375, 1.625)])


def arc(x, y, r, steps=16, full=False):
    return [(round(x+r*cos(pi*i/steps), 8), round(y+r*sin(pi*i/steps), 8))
            for i in range(steps*(1+full)+int(not full))]


def lead_grid(x, y, width, top, heights):
    yield box(x-.10, y, x+.10, top)
    for h in heights:
        yield box(x-width, h, x+width, h+.2)


def romanesque():
    def doorway(x, y, r, n):
        return Polygon([(x+r, 1.45)] + arc(x, y, r, n) + [(x-r, 1.45)])
    def circle(r):
        return Polygon(arc(8, 6.9+sqrt(5.44**2-3.3**2), r, 10, True))

    opening = doorway(8, 8.3, 6.6, 16)
    border = doorway(8, 8.3, 7.28, 16)-opening
    eyes = [doorway(x, 6.9, 2.83, 8) for x in (4.7, 11.3)]
    tracery = union_all([doorway(x, 6.9, 3.3, 8)-eye for x, eye in zip((4.7, 11.3), eyes)]
                         + [circle(2.14)-circle(1.45)])
    lead = [bar for x in (4.7, 11.3) for bar in lead_grid(x, 1.45, 2.83, 9.73, (4.08, 6.86))]
    for sign in (-1, 1):
        for a, radius in [(.33, 4.94), (.97, 3.77)]:
            lead.append(Polygon([(8+sign*d*cos(t), 8.3+d*sin(t)) for d, t in
                                 [(radius, a-.026), (6.6, a-.016), (6.6, a+.016), (radius, a+.026)]]))
    # The keystone spans the raised arch and the stone above it.
    key = Polygon([(7.42, 14.9), (8.58, 14.9), (8.98, 16), (7.02, 16)])
    yield from sweep([("stone", box(0, 0, 16, 16)-opening, 0, 4),
                      ("stone", border, -.42, 0), ("stone", key, -.85, 0),
                      ("stone", tracery, .12, 1.5), ("lead", (union_all(lead) & opening)-tracery, 1.28, 1.5),
                      ("pane", opening, 1.5, 1.75)])


def band(profile, other, z, back, loop=False, mat="stone"):
    # Both contours are counterclockwise. Start on the visible lip.
    assert len(profile) == len(other)
    for i in range(len(profile) if loop else len(profile)-1):
        j = (i+1) % len(profile)
        yield mat, [(*profile[i], z), (*profile[j], z), (*other[j], back), (*other[i], back)]


def byzantine(standalone=False):
    # A true semicircle in the top half of one cell. The fixed light beneath
    # it lines up with the moving sash. Both shoulders stay solid to the back.
    centre, spring = 8, 8
    def ring(r, n=12):
        return arc(centre, spring, r, n)
    outer, aperture = ring(8), ring(6.86)
    boundary = box(0, 0, 16, 16)
    # A sill fitted directly to a one-high head needs a full seat. Otherwise
    # the meeting rail is just one bar high, continuous with the sash grid.
    foot = 1.64 if standalone else .64
    light = box(2.85, foot, 13.15, 6.83)
    # The nose ends at y=1.5 on the front plane. Start the bevel exactly
    # there so the whole sill has a stone surface behind it.
    bevel = box(2.52, 1.5 if standalone else foot, 13.48, 7.16)
    yield from flat(boundary-Polygon(outer)-bevel, 0, True)
    yield from flat(boundary-Polygon(aperture)-light, 4, False)
    for a, b in segments(boundary):
        yield "stone", [(*a, 0), (*b, 0), (*b, 4), (*a, 4)]
    rim = list(light.exterior.coords)[:-1]
    yield from band(rim, list(bevel.exterior.coords)[:-1], .35, 0, True)
    # The centre mullion is square in section and passes through the glazing.
    # Continue the reveal only where it does not touch the mullion's ends.
    yield from band(rim, rim, 1.18, .35, True)
    yield from band(rim, rim, 4, 1.82, True)
    bar = box(7.68, foot, 8.32, 6.83)
    yield from flat(bar, 1.18, True)
    yield from flat(bar, 1.82, False)
    for pane in (box(2.85, foot, 7.68, 6.83), box(8.32, foot, 13.15, 6.83)):
        outline = list(pane.exterior.coords)[:-1]
        yield from band(outline, outline, 1.82, 1.18, True)
        yield from flat(pane, 1.375, True, "pane")
        yield from flat(pane, 1.625, False, "pane")
    # Clockwise along the front, returning through the inner reveal.
    section = [(8, 0), (8, -.24), (7.78, -.12), (7.58, -.45),
               (7.37, -.45), (6.86, .22)]
    for (r, z), (s, back) in zip(section, section[1:]):
        yield from band(ring(s), ring(r), back, z)
    yield from band(aperture, aperture, 4, 1.625)

    def ray(i, extra):
        a = (i+.5)*pi/7
        pts = []
        for r, width, start, steps in [(5.26, .97, -pi/2, 4), (1.8, .22, pi/2, 2)]:
            for j in range(steps+1):
                t = start+pi*j/steps
                u, v = r+(width+extra)*cos(t), (width+extra)*sin(t)
                pts.append((centre+u*cos(a)-v*sin(a), spring+u*sin(a)+v*cos(a)))
        return pts

    windows = [ray(i, 0) for i in range(7)] + [ring(1.225, 6)]
    borders = [ray(i, .105) for i in range(7)] + [ring(1.38, 6)]
    openings = union_all(list(map(Polygon, windows)))
    for holes, z, front in [(union_all(list(map(Polygon, borders))), .22, True),
                            (openings, 1.625, False)]:
        yield from flat(Polygon(aperture)-holes, z, front)
    for i, (light, border) in enumerate(zip(windows, borders)):
        lip = -.1 if i == 7 else .06
        yield from band(light, border, lip, .22, i < 7)
        yield from band(light, light, 1.625, lip, i < 7)
    yield from flat(openings, 1.375, True, "pane")
    yield from flat(openings, 1.625, False, "pane")
    # Spring line. The moulding sits on the full-width transom. Its return
    # follows the centre opening, the raised lip and the glazing on the back.
    for sign in (1, -1):
        contour = [(centre+sign*r, z) for r, z in section]
        contour.extend([(centre+sign*1.38, .22), (centre+sign*1.225, -.1), (centre+sign*1.225, 1.625),
                        (centre, 1.625), (centre, 0)])
        # Material below the spring extends to depth zero; material above
        # it lies behind the beaded edge. Their difference is the reveal.
        outlines = node(LineString(contour + [contour[0]]))
        for poly in get_parts(polygonize(get_parts(outlines))):
            above = poly.representative_point().y > 0
            for tile in tiles(poly):
                yield "stone", [(x, spring, z) for x, z in (reversed(tile) if above else tile)]
    # The rear ledge stops inside the reveal. Extending it through the stone
    # shoulders would leave an unpaired edge at both ends of the spring.
    left, right = aperture[-1], aperture[0]
    yield "stone", [(*left, 4), (*right, 4), (*right, 1.625), (*left, 1.625)]


def pull_ring(r):
    return [(14.74+r*cos(i*pi/4), 15.44+r*sin(i*pi/4)) for i in range(8)]


def pull(foot):
    # Turned bronze grip seated directly in the stone stile, clear of the pane.
    neck, knob = pull_ring(.118), pull_ring(.25)
    yield from band(neck, foot, -.22, 0, True, "bronze")
    yield from band(knob, neck, -.54, -.22, True, "bronze")
    yield from flat(Polygon(knob), -.54, True, "bronze")


def leaf(style, base):
    # Cells own the portion between one bottom rail and the transom.
    # No cap is left on the two sides of a vertical join.
    start = {"bottom": 1.5, "flush": 0, "middle": 0}[base]
    bottom = base != "middle"
    if style == "modern":
        lo = 2.35 if start else 1.5 if bottom else 0
        frame = box(0, start, 16, 16)
        panel = box(1.5, lo, 14.5, 16)
        yield from sweep([("stone", frame - box(.875, lo, 15.125, 16), 0, 3),
                          ("stone", frame - panel, .65, 3), ("pane", panel, 1.375, 1.625)], True, base == "flush")
    elif style == "romanesque":
        # Three tiers of leaded lights across a two-block sash. Only the
        # perimeter and the paired mullions are stone.
        lo = 2.45 if start else 1.5 if bottom else 0
        rows = [(lo, 11.72, [lo+(11.72-lo)*j/3 for j in (1, 2)]),
                (12.6, 16, [15.7])] if bottom else [(0, 5.9, [2.8]), (6.78, 16, [9.62, 12.46])]
        panels, bars = [], []
        for x in (4.455, 11.545):
            for y, top, heights in rows:
                panels.append(box(x-3.075, y, x+3.075, top))
                bars.extend(lead_grid(x, y, 3.075, top, heights))
        glass = union_all(panels)
        opening = box(1.38, lo, 14.62, 16)
        yield from sweep([("stone", box(0, start, 16, 16)-opening, 0, 3.75),
                          ("stone", opening-glass, .12, 3.5), ("pane", glass, 1.5, 1.75),
                          ("lead", union_all(bars), 1.26, 1.5)], True, base == "flush")
    else:
        # The two lights continue through each moving course. A middle row
        # repeats every eight units. The first bar centres the shortened bays
        # between the bottom ledge and the next course's first transom.
        lo = start+1.29 if bottom else 0
        outside = box(1.65, start, 16, 16)
        inside = box(2.85, lo, 13.15, 16)
        bead = box(2.52, lo-.33 if bottom else 0, 13.48, 16)
        frame = outside-bead
        heights = [(lo+16.48)/2] if bottom else [.8, 8.8]
        bars = union_all([box(7.68, lo, 8.32, 16)] +
                         [box(2.85, y-.32, 13.15, y+.32) for y in heights])
        faces = sweep([("stone", frame, 0, 2.75), ("stone", bead-inside, .45, 2.34),
                       ("stone", bars, 1.18, 1.82), ("pane", inside-bars, 1.375, 1.625)],
                      True, base == "flush")
        if bottom:
            foot = pull_ring(.335)
            yield from flat(frame-Polygon(foot), 0, True)
            yield from pull(foot)
            for m, face in faces:
                if not all(z == 0 for x, y, z in face):
                    yield m, face
        else:
            yield from faces


def strip(profile, lo=0, hi=16, skip=()):
    # profile is a contour in (height, depth); its positive normal is east.
    shape = orient(Polygon(profile))
    for a, b in segments(shape):
        if any(a[axis] == b[axis] == value for axis, value in skip):
            continue
        yield "stone", [(lo, *a), (lo, *b), (hi, *b), (hi, *a)]
    for tile in tiles(shape):
        yield "stone", [(lo, *p) for p in reversed(tile)]
        yield "stone", [(hi, *p) for p in tile]


def sill(style, whole=False):
    # A one-block head owns its transom. A lower cell gets the full sill.
    profile = {"modern": [(0, 0), (0, -2.27), (.83, -2.27), (1.5, 0)],
               "romanesque": [(0, 0), (0, -1.4), (.4, -1.4), (.7, -2.4), (1.5, -2.4), (1.5, 0)],
               "byzantine": [(0, 0), (0, -2.29), (.74, -2.29), (1.5, 0)]}[style]
    if whole:
        profile = [(0, 4), *profile[1:-1], (1.5, 4)]
        if style != "romanesque":
            profile.insert(-1, (1.5, 0))
        yield from strip(profile)
    else:
        yield from strip(profile, skip=[(1, 0)])


def clip(face, axis, boundary, sign):
    # Clip whole polygons. A shared edge has one exact coordinate in both cells.
    result = []
    a = face[-1]
    for b in face:
        da, db = a[axis]-boundary, b[axis]-boundary
        if da*db < 0:
            p = [u+(v-u)*da/(da-db) for u, v in zip(a, b)]
            p[axis] = boundary
            result.append(tuple(p))
        if sign*db >= 0:
            result.append(b)
        a = b
    return result


def divide(faces, axis, boundary):
    for material, face in faces:
        lo, hi = min(p[axis] for p in face), max(p[axis] for p in face)
        if not lo < boundary < hi:
            yield material, face
            continue
        for sign in (-1, 1):
            piece = clip(face, axis, boundary, sign)
            if len(piece) > 4:
                yield material, piece[0:4]
                piece = [piece[0], *piece[3:]]
            yield material, piece


def turn(face, thickness, origin):
    # Hinge centred on the outer jamb. Pulls move with the leaf.
    return [(thickness-z+origin, y, x-origin) for x, y, z in face]


def mirror(faces):
    return [(m, [(16-x, y, z) for x, y, z in reversed(face)]) for m, face in faces]


def jamb_join(faces):
    # Horizontal and vertical depth intervals have different contacts after
    # a quarter turn. Skin just the exposed parts of the common jamb plane.
    walls = {True: [], False: []}
    for mat, face in faces:
        if not all(x == 1.65 for x, y, z in face):
            yield mat, face
        else:
            shape = Polygon([(y, z) for x, y, z in face])
            walls[shape.exterior.is_ccw].append(shape)
    for side in walls:
        exposed = union_all(walls[side])-union_all(walls[not side])
        for tile in tiles(exposed.simplify(0)):
            yield "stone", [(1.65, y, z) for y, z in (tile if side else reversed(tile))]


def sill_join(faces):
    # Just the underside of the turned leaf beyond the sill is visible.
    for mat, face in faces:
        if not all(y == 1.5 for x, y, z in face):
            yield mat, face
        elif max(p[2] for p in face) > 4:
            yield mat, clip(face, 2, 4, 1)


def split_jamb_side(faces, thickness):
    # The next sash covers only the front of the fixed, deeper hinge jamb.
    for mat, face in faces:
        if all(x == 0 for x, _, _ in face):
            yield from divide([(mat, face)], 2, thickness)
        else:
            yield mat, face


def mesh(style):
    head = list({"modern": modern, "byzantine": byzantine, "romanesque": romanesque}[style]())
    byz = style == "byzantine"
    parts = {"head": head}
    if byz:
        parts["head_single"] = list(byzantine(standalone=True))
    parts["nose"] = list(sill(style))
    parts["sill"] = list(sill(style, True))
    thickness = {"modern": 3, "romanesque": 3.75, "byzantine": 2.75}[style]
    origin = 1.65 if byz else 0
    for row in ("bottom", "flush", "middle"):
        closed = list(leaf(style, row))
        opened = [(m, turn(f, thickness, origin)) for m, f in closed]
        if byz:
            # The fixed jamb remains even when its leaf swings inward.
            high = 1.5 if row == "bottom" else 0
            jamb = list(strip([(high, 0), (high, 4), (16, 4), (16, 0)], 0, 1.65,
                              [(0, high), (0, 16)]))
            closed = list(jamb_join(closed + jamb))
            opened = list(jamb_join(opened + jamb))
        if row == "bottom":
            closed = list(sill_join(closed))
            opened = list(sill_join(opened))
        parts[row] = closed
        parts[row+"_rh"] = opened
        parts[row+"_lh"] = mirror(opened)
    parts["post"] = list(strip([(0, 0), (0, 4), (16, 4), (16, 0)], 0, 4, [(0, 0), (0, 16)]))
    parts["post_bottom"] = list(strip([(1.5, 0), (1.5, 4), (16, 4), (16, 0)], 0, 4,
                                      [(0, 1.5), (0, 16)]))
    parts["rail_rh"] = list(strip([(0, 4), (0, 16-origin), (.85, 16-origin), (.85, 4)], origin,
                                  origin+thickness, [(1, 4)]))
    if byz:
        # The top rail of an open leaf rises above the slender meeting bar.
        # Close only the rectangle visible through the fixed light.
        parts["rail_rh"].append(("stone", [(2.85, .64, 4), (2.85, .85, 4),
                                            (4.4, .85, 4), (4.4, .64, 4)]))
    parts["rail_lh"] = mirror(parts["rail_rh"])

    # Inventory always shows one full column with the same fixed head.
    icon = []
    for row, name in [(0, "sill"), (0, "bottom"), (1, "middle"), (2, "head")]:
        for mat, face in parts[name]:
            icon.append((mat, [(8+(x-8)/3, (y+16*row)/3, 8+(z-2)/3) for x, y, z in face]))
    parts["icon"] = icon
    if byz:
        for row in ("bottom", "flush", "middle"):
            parts[row] = list(split_jamb_side(parts[row], thickness))
    return {name: panels(divide(faces, 2, 0)) for name, faces in parts.items()}


def panels(faces):
    result = defaultdict(list)
    for mat, face in faces:
        pts = [[round(v, 6) if round(v, 6) % 1 else int(round(v, 6)) for v in p] for p in face]
        pts = list(dict.fromkeys(map(tuple, pts)))
        if len(pts) < 3:
            continue  # Clipped-away endpoint after conversion to mesh precision.
        assert len(pts) <= 4
        result[mat].append(pts)
    return {mat: sorted(faces) for mat, faces in sorted(result.items())}


def resources():
    yield ROOT / "meshes/casement_windows.json", {style: mesh(style) for style in FAMILIES}
    display = json.loads((ROOT / "models/block/window/gothic/window_gothic_icon.json").read_bytes())["display"]
    for slot in ("gui", "fixed"):
        display[slot] = {"rotation": [12, 156, 0], "translation": [0, 0, 0], "scale": [.92]*3}
    # A shared blank anchor supplies model metadata and particle sprites.
    # The geometry above is resolved at reload before Synapheia wraps the model.
    for state in sorted((ROOT / "blockstates").glob("*_window_gothic.json")):
        prefix = state.stem.removesuffix("_window_gothic")
        rule = CTM / prefix / ("a_" + state.stem + ".properties")
        source = rule.read_text(encoding="utf-8")
        props = dict(line.split("=", 1) for line in source.splitlines() if "=" in line)
        assert props["matchBlocks"] == "erydon:"+state.stem
        assert props["width"] == props["height"] == "6" and props["method"] == "repeat"
        assert props["tiles"].split() == [f"textures/optifine/ctm/{prefix}/{n}" for n in range(36)]
        for style in FAMILIES:
            block = prefix + "_window_" + style
            anchor = "block/internal/wrapped/" + block
            yield rule.with_name("a_" + block + ".properties"), source.replace(state.stem, block)
            yield state.with_name(block + ".json"), {"multipart": [{"apply": {"model": "erydon:" + anchor}}]}
            yield ROOT / "models" / (anchor + ".json"), {
                "textures": {"particle": props["matchTiles"],
                             **{k: "erydon:block/"+v for k, v in SLOTS.items()}}, "elements": []}
            yield ROOT / "models/item" / (block + ".json"), {"parent": "erydon:"+anchor, "display": display}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    outputs = dict(resources())
    assert len(outputs) == 1 + 3*81*4
    for path, obj in outputs.items():
        if path.is_relative_to(ROOT/"models") and path.is_file() and json.loads(path.read_bytes()).get("elements"):
            raise ValueError(f"Refusing to overwrite authored model {path}")
    for path, obj in outputs.items():
        if path.name == "casement_windows.json":
            text = json.dumps(obj, separators=(",", ":")) + "\n"
        elif isinstance(obj, str):
            text = obj
        else:
            text = json.dumps(obj, indent=2) + "\n"
        if args.check:
            if not path.exists() or path.read_text(encoding="utf-8") != text:
                raise SystemExit(f"Missing or stale stone window file: {path}")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8", newline="\n")
    print("3 stone casement families x 81 finishes, 243 anchor, item and repeat bindings.")


if __name__ == "__main__":
    main()
