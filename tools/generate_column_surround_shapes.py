"""Generate server-side interaction volumes from the placed column and surround templates."""

import argparse
from collections import defaultdict, deque
from itertools import product
import json
import math
from pathlib import Path

from normalize_java_model_bounds import rotate_point
from generate_georgian_alcove import faces


ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/assets/erydon"
OUTPUT = ROOT / "interaction_shapes/columns_surrounds.json"
# Half a model unit (1/32 block). Preserve exact outer bounds and snap authoring noise at joins.
STEP = 0.5
DIAGONAL_SCALE = math.sqrt(0.5)


def template_files():
    for family in ("gothic", "modern"):
        root = "authoring_models" if family == "gothic" else "models"
        prefix = "arch_" + family + "_"
        for path in sorted((ROOT / root / "block/arch" / family).glob(prefix + "*.json")):
            if not path.stem.endswith("_icon"):
                yield "arch_" + family + "/" + path.stem.removeprefix(prefix), path, False
    for family in ("square", "circular", "gothic"):
        root = "authoring_models" if family == "gothic" else "models"
        prefix = f"column_{family}_"
        for path in sorted((ROOT / root / "block/column" / family).glob(prefix + "*.json")):
            name = path.stem.removeprefix(prefix).removesuffix("_shared")
            yield family + "/" + name, path, False
            if name != "pillar" or family in ("square", "gothic"):
                yield family + "/" + name + "_45", path, True
    for family in ("georgian", "guilloche", "gothic_ornate"):
        prefix = f"surround_{family}_"
        for path in sorted((ROOT / "models/block/surround" / family).glob(prefix + "*.json")):
            if not path.stem.endswith("_icon"):
                yield family + "/" + path.stem.removeprefix(prefix), path, False


def transformed(element, diagonal):
    lower, upper = [list(map(float, element[k])) for k in ("from", "to")]
    rotation = element.get("rotation", {})
    if rotation.get("rescale"):
        raise ValueError("Unsupported rescaled element")
    origin = rotation.get("origin", (8, 8, 8))
    angles = [(rotation["axis"], rotation["angle"])] if "axis" in rotation else [
        (axis, rotation.get(axis, 0)) for axis in "xyz"]

    def point(p):
        for axis, angle in angles:
            if angle:
                p = rotate_point(p, origin, axis, angle)
        if not diagonal:
            return p
        # At 45 degrees sine and cosine have equal magnitudes. A shared value
        # keeps the projection stable when platform trig functions round differently.
        offset_x = (p[0] - 8) * DIAGONAL_SCALE
        offset_z = (p[2] - 8) * DIAGONAL_SCALE
        return [offset_x - offset_z + 8, p[1], offset_x + offset_z + 8]

    # Give the authored zero-thickness back faces an inward half-pixel for selection.
    for i, negative in enumerate(("west", "down", "north")):
        if lower[i] == upper[i]:
            if negative in element["faces"]:
                upper[i] += STEP
            else:
                lower[i] -= STEP
    minimum = point(lower)
    columns = []
    for i in range(3):
        unit = list(lower)
        unit[i] += 1
        columns.append([a - b for a, b in zip(point(unit), minimum)])
    size = [hi - lo for lo, hi in zip(lower, upper)]
    corners = [point(p) for p in product(*zip(lower, upper))]
    bounds = [min(p[i] for p in corners) for i in range(3)] + [max(p[i] for p in corners) for i in range(3)]
    return minimum, columns, size, bounds


def centre_indices(low, high):
    return range(math.ceil(low / STEP - 0.5 - 1e-8), math.floor(high / STEP - 0.5 + 1e-8) + 1)


def samples(low, high):
    cells = centre_indices(low, high)
    for cell in cells:
        yield cell, (cell + 0.5) * STEP
    if not cells and low < high:
        # Narrow authored plates between two grid centres still need an interaction surface.
        middle = (low + high) / 2
        yield math.floor(middle / STEP), middle


def fill(rows, minimum, columns, size, bounds):
    # Intersect each horizontal scan line with the three inverse-transformed slabs.
    for y, sample_y in samples(bounds[1], bounds[4]):
        dy = sample_y - minimum[1]
        for z, sample_z in samples(bounds[2], bounds[5]):
            dz = sample_z - minimum[2]
            low, high = bounds[0], bounds[3]
            for direction, width in zip(columns, size):
                along_x, along_y, along_z = direction
                offset = along_y * dy + along_z * dz
                if abs(along_x) < 1e-9:
                    if offset < -1e-8 or offset > width + 1e-8:
                        break
                else:
                    start = -offset / along_x + minimum[0]
                    end = (width - offset) / along_x + minimum[0]
                    low, high = max(low, min(start, end)), min(high, max(start, end))
            else:
                cells = centre_indices(low, high)
                if cells:
                    rows[y, z].append((cells.start, cells.stop))
                elif low < high:
                    cell = math.floor((low + high) / (2 * STEP))
                    rows[y, z].append((cell, cell + 1))


def merge_rows(rows):
    slabs = defaultdict(list)
    for (y, z), spans in sorted(rows.items()):
        runs = []
        for left, right in sorted(spans):
            if runs and left <= runs[-1][1]:
                runs[-1][1] = max(right, runs[-1][1])
            else:
                runs.append([left, right])
        for left, right in runs:
            rectangles = slabs[y, left, right]
            if rectangles and rectangles[-1][1] == z:
                rectangles[-1][1] = z + 1
            else:
                rectangles.append([z, z + 1])
    merged = defaultdict(list)
    for (y, left, right), rectangles in sorted(slabs.items()):
        for front, back in rectangles:
            layers = merged[left, right, front, back]
            if layers and layers[-1][1] == y:
                layers[-1][1] = y + 1
            else:
                layers.append([y, y + 1])
    return sorted([left, bottom, front, right, top, back]
                  for (left, right, front, back), layers in merged.items() for bottom, top in layers)


def coordinate(value):
    for seam in (0, 8, 16):
        if abs(value - seam) < 0.01:
            return seam
    return round(value, 9)


def component(path, diagonal):
    rows = defaultdict(list)
    extrema = []
    for element in json.loads(path.read_text(encoding="utf-8"))["elements"]:
        if not element.get("faces"):
            continue
        minimum, columns, size, bounds = transformed(element, diagonal)
        fill(rows, minimum, columns, size, bounds)
        extrema.append(bounds)
    return align_extrema(merge_rows(rows), extrema)


def align_extrema(boxes, extrema):
    # Keep the true outer silhouette at its extreme coordinates, including the Gothic shaft.
    for i in range(3):
        left = min(b[i] for b in boxes)
        right = max(b[i + 3] for b in boxes)
        low = coordinate(min(b[i] for b in extrema))
        high = coordinate(max(b[i + 3] for b in extrema))
        for box in boxes:
            start, end = box[i:i+4:3]
            box[i] = low if start == left else start * STEP
            box[i+3] = high if end == right else end * STEP
    return [box for box in boxes if all(box[i] < box[i + 3] for i in range(3))]


def clip_face(points, axis, boundary, sign):
    result = []
    previous = points[-1]
    for current in points:
        previous_in = sign * (previous[axis] - boundary) >= 0
        current_in = sign * (current[axis] - boundary) >= 0
        if previous_in != current_in:
            t = (boundary - previous[axis]) / (current[axis] - previous[axis])
            result.append(tuple(a + t * (b - a) for a, b in zip(previous, current)))
        if current_in:
            result.append(current)
        previous = current
    return result


def cells_for_interval(low, high, normal):
    first = math.floor(low / STEP + 1e-8)
    if abs(high - low) < 1e-8 and abs(low / STEP - first) < 1e-8 and normal > 0:
        return range(first - 1, first)
    return range(first, max(first + 1, math.ceil(high / STEP - 1e-8)))


def alcove_component(path):
    # The Georgian narrow shells have explicit, sheared vertices. Rasterize the actual
    # rendered polygons, including one-sided Gothic panels and unclosed partial sections.
    document = json.loads(path.read_text(encoding="utf-8"))
    surface = set()
    extrema = []
    for face in faces(document):
        points = face.vertices
        if "alcove_georgian" in path.stem and "_top" in path.stem:
            # The other crown components already have quarter-unit sliced collision.
            if not face.element.get("name", "").startswith(("georgian_triple_side", "georgian_triple_surface")):
                continue
        extrema.append([*face.bounds_min, *face.bounds_max])
        for y in cells_for_interval(face.bounds_min[1], face.bounds_max[1], face.normal[1]):
            strip = clip_face(points, 1, y * STEP, 1)
            if strip:
                strip = clip_face(strip, 1, (y + 1) * STEP, -1)
            if not strip:
                continue
            for z in cells_for_interval(min(p[2] for p in strip), max(p[2] for p in strip), face.normal[2]):
                span = clip_face(strip, 2, z * STEP, 1)
                if span:
                    span = clip_face(span, 2, (z + 1) * STEP, -1)
                if span:
                    surface.update((x, y, z) for x in cells_for_interval(min(p[0] for p in span), max(p[0] for p in span), face.normal[0]))
    # Fill only completely enclosed voids within this authored component.
    low = [min(v[i] for v in surface) - 1 for i in range(3)]
    high = [max(v[i] for v in surface) + 1 for i in range(3)]
    start = tuple(low)
    queue = deque([start])
    outside = {start}
    while queue:
        x, y, z = queue.popleft()
        for p in ((x-1,y,z), (x+1,y,z), (x,y-1,z), (x,y+1,z), (x,y,z-1), (x,y,z+1)):
            if low[0] <= p[0] <= high[0] and low[1] <= p[1] <= high[1] and low[2] <= p[2] <= high[2]:
                if p not in outside and p not in surface:
                    outside.add(p)
                    queue.append(p)
    rows = defaultdict(list)
    for x, y, z in product(*(range(low[i] + 1, high[i]) for i in range(3))):
        if (x, y, z) not in outside:
            rows[y, z].append((x, x + 1))
    return align_extrema(merge_rows(rows), extrema)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    components = {key: component(path, diagonal) for key, path, diagonal in template_files()}
    for family in ("modern", "gothic", "georgian"):
        prefix = f"alcove_{family}_"
        for path in sorted((ROOT / "authoring_models/block/alcove").glob(prefix + "*.json")):
            suffix = path.stem.removeprefix(prefix)
            if suffix not in ("icon", "single_base", "single_back") and "_detail_" not in suffix:
                components["alcove_" + family + "/" + suffix] = alcove_component(path)
    lines = [f'  "{key}":' + json.dumps(boxes, separators=(",", ":")) for key, boxes in components.items()]
    contents = "{\n" + ",\n".join(lines) + "\n}\n"
    if args.check:
        if OUTPUT.read_text(encoding="utf-8") != contents:
            raise SystemExit("Regenerate column/surround interaction shapes.")
    else:
        OUTPUT.write_text(contents, encoding="utf-8", newline="\n")
    print(f"{len(components)} components, {sum(map(len, components.values()))} merged boxes")


if __name__ == "__main__":
    main()
