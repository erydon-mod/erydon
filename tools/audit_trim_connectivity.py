#!/usr/bin/env python3
"""Read-only Trim inventory and authored stair/cube contact oracle (no game launch).

This deliberately does not call, imitate or certify Synapheia's tile selector.
It measures exposed coplanar edges in the actual JSON model volume. Slopes and
multiface layers are inventoried but need their runtime geometry checks.
"""
from __future__ import annotations

import argparse
import csv
import itertools
import json
import math
import re
import zipfile
from collections import Counter
from functools import lru_cache
from pathlib import Path

from PIL import Image, ImageDraw, ImageFont
from shapely.geometry import LineString, box
from shapely.ops import unary_union

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "src/main/resources/assets"
FACES = {"west": (0, -1), "east": (0, 1), "down": (1, -1),
         "up": (1, 1), "north": (2, -1), "south": (2, 1)}


class Models:
    def __init__(self, minecraft_jar: Path):
        self.minecraft = zipfile.ZipFile(minecraft_jar)

    @lru_cache(None)
    def elements(self, identifier: str) -> tuple:
        namespace, name = identifier.split(":")
        relative = f"{namespace}/models/{name}.json"
        local = ASSETS / relative
        if local.is_file():
            model = json.loads(local.read_text(encoding="utf-8-sig"))
        elif namespace == "minecraft":
            model = json.loads(self.minecraft.read("assets/" + relative))
        else:
            raise FileNotFoundError(relative)
        if "elements" in model:
            if any("rotation" in element for element in model["elements"]):
                raise ValueError(f"Non-axis element requires polygon oracle: {identifier}")
            return tuple((tuple(e["from"]), tuple(e["to"])) for e in model["elements"])
        return self.elements(model["parent"]) if "parent" in model else ()

    def boxes(self, variant: dict) -> tuple:
        result = []
        for lo, hi in self.elements(variant["model"]):
            corners = [rotate(p, variant.get("x", 0), variant.get("y", 0))
                       for p in itertools.product(*zip(lo, hi))]
            result.append(tuple(min(p[a] for p in corners) for a in range(3))
                          + tuple(max(p[a] for p in corners) for a in range(3)))
        return tuple(result)


def rotate(point, x_degrees, y_degrees):
    x, y, z = (v / 16 - .5 for v in point)
    rx, ry = math.radians(x_degrees), math.radians(y_degrees)
    y, z = y * math.cos(rx) - z * math.sin(rx), y * math.sin(rx) + z * math.cos(rx)
    x, z = x * math.cos(ry) - z * math.sin(ry), x * math.sin(ry) + z * math.cos(ry)
    return tuple(round(v + .5, 8) for v in (x, y, z))


def occupies(boxes, point):
    return any(all(b[a] < point[a] < b[a + 3] for a in range(3)) for b in boxes)


@lru_cache(None)
def face_at(boxes, face: str, plane: float):
    """Exact rectangular union on an exposed, oriented model-volume plane."""
    axis, sign = FACES[face]
    tangent = [a for a in range(3) if a != axis]
    grids = [sorted({b[a] for b in boxes} | {b[a + 3] for b in boxes}) for a in tangent]
    rectangles = []
    for i, j in itertools.product(range(len(grids[0]) - 1), range(len(grids[1]) - 1)):
        a, b = grids[0][i:i + 2], grids[1][j:j + 2]
        point = [0., 0., 0.]
        point[tangent[0]], point[tangent[1]] = sum(a) / 2, sum(b) / 2
        point[axis] = plane - sign * 1e-6
        inside = occupies(boxes, point)
        point[axis] = plane + sign * 1e-6
        if inside and not occupies(boxes, point):
            rectangles.append(box(a[0], b[0], a[1], b[1]))
    return unary_union(rectangles)


def inventory():
    source = (ROOT / "src/main/java/com/oliver/erydon/ModBlocks.java").read_text()
    material_block = re.search(r"OVERLAY_SHAPE_MATERIALS = \{(.*?)\};", source, re.S).group(1)
    materials = re.findall(r'"([a-z_]+)"', material_block)
    registration = source.split("private static void registerOverlayShapeFamily", 1)[1].split(
        "private static void registerOverlayShape(", 1)[0]
    forms = ["block"] + re.findall(r'registerOverlayShape\(prefix \+ "_([a-z_]+)"', registration)
    records = []
    for material, metal, form in itertools.product(materials, ("bronze", "silver"), forms):
        identifier = f"{material}_trim_{metal}_{form}"
        state_path = ASSETS / f"erydon/blockstates/{identifier}.json"
        if not state_path.is_file():
            raise AssertionError(f"Missing registered Trim blockstate: {identifier}")
        state = json.loads(state_path.read_text(encoding="utf-8-sig"))
        model_ids = sorted(set(re.findall(r'"model"\s*:\s*"([^"]+)"', json.dumps(state))))
        records.append({"id": "erydon:" + identifier, "material": material, "metal": metal,
                        "form": form, "models": model_ids,
                        "geometry_kind": "runtime" if "multipart" in state else "json"})
    return records, forms, materials


def matrix(models: Models):
    records = []
    variants = []
    for form in ("stairs", "stairs_shallow_bottom", "stairs_shallow_top"):
        data = json.loads((ASSETS / f"erydon/blockstates/glacium_trim_bronze_{form}.json").read_text())
        seen = {}
        for key, variant in data["variants"].items():
            state = ",".join(s for s in key.split(",") if not s.startswith("waterlogged="))
            boxes = models.boxes(variant)
            if state in seen:
                if seen[state] != boxes:
                    raise AssertionError(f"Waterlogging changes authored geometry: {form}/{state}")
                continue
            seen[state] = boxes
            variants.append((form, state, boxes))
    for form, state, boxes in variants:
        for face, (axis, sign) in FACES.items():
            tangent = [a for a in range(3) if a != axis]
            plane = 1. if sign > 0 else 0.
            footprint = face_at(boxes, face, plane)
            for edge_axis, edge_sign, distance in itertools.product(tangent, (-1, 1), (1, 2)):
                offset = [0, 0, 0]
                offset[edge_axis] = edge_sign * distance
                along = tangent.index(edge_axis)
                fixed = 1. if edge_sign > 0 else 0.
                points = [(fixed, 0), (fixed, 1)] if along == 0 else [(0, fixed), (1, fixed)]
                local = [(p[0] - offset[tangent[0]], p[1] - offset[tangent[1]]) for p in points]
                length = footprint.intersection(LineString(local)).length
                contact = "full" if length > 1 - 1e-7 else "none" if length < 1e-7 else "partial"
                if distance == 2 and contact != "none":
                    raise AssertionError("Detached control unexpectedly shares an edge")
                records.append({"form": form, "state": state, "cube_face": face,
                                "neighbour_dx": offset[0], "neighbour_dy": offset[1], "neighbour_dz": offset[2],
                                "distance": distance, "shared_edge_fraction": round(length, 8),
                                "physical_contact": contact})
    return records, variants


def check_family_geometry(models, inventory_rows, variants):
    """Prove that the representative geometry covers every registered Trim stair."""
    expected = {(form, state): boxes for form, state, boxes in variants}
    checked_ids = checked_states = 0
    for row in inventory_rows:
        if row["form"] not in {"stairs", "stairs_shallow_bottom", "stairs_shallow_top"}:
            continue
        state_file = ASSETS / "erydon/blockstates" / (row["id"].split(":")[1] + ".json")
        data = json.loads(state_file.read_text())
        seen = set()
        for key, variant in data["variants"].items():
            state = ",".join(s for s in key.split(",") if not s.startswith("waterlogged="))
            actual = models.boxes(variant)
            if actual != expected.get((row["form"], state)):
                raise AssertionError(f"Representative geometry differs for {row['id']}/{state}")
            seen.add(state)
        required = {state for form, state in expected if form == row["form"]}
        if seen != required:
            raise AssertionError(f"Stair state coverage differs for {row['id']}")
        checked_ids += 1
        checked_states += len(seen)
    return checked_ids, checked_states


def rule_coverage(inventory_rows, packs):
    """Resolve permanent aliases and inspect effective Trim property overrides read-only."""
    aliases = {}
    with (ROOT / "src/main/resources/data/erydon/id_migration.tsv").open(encoding="utf-8-sig") as stream:
        for row in csv.DictReader(stream, delimiter="\t"):
            aliases["erydon:" + row["old_path"]] = "erydon:" + row["canonical_path"]
    native = {p.relative_to(ASSETS.parent).as_posix(): p.read_bytes()
              for p in ASSETS.rglob("*.properties") if "trim" in p.name}
    required = {row["id"] for row in inventory_rows}

    def inspect(name, rules):
        coverage, overlay_coverage = set(), set()
        counts = Counter()
        settings = set()
        for path, raw in rules.items():
            if raw.startswith(b"\xef\xbb\xbf"):
                raise AssertionError(f"BOM in Trim rule: {name}/{path}")
            logical = re.sub(r"\\\r?\n\s*", " ", raw.decode("utf-8"))
            props = dict(line.split("=", 1) for line in logical.splitlines()
                         if "=" in line and not line.lstrip().startswith(("#", "!")))
            method = props.get("method")
            targets = {aliases.get(identifier, identifier) for identifier in props.get("matchBlocks", "").split()}
            coverage.update(targets)
            counts[method] += 1
            if method == "overlay_ctm":
                overlay_coverage.update(targets)
                settings.add(tuple(props.get(key) for key in ("SynapheiaOverlayShape", "SynapheiaOverlayConnect",
                                                             "faces", "innerSeams", "priority", "layer")))
                if len(props.get("tiles", "").split()) != 47:
                    raise AssertionError(f"Trim overlay tile count differs: {name}/{path}")
        missing = sorted(required - coverage)
        missing_overlay = sorted(required - overlay_coverage)
        if missing or missing_overlay:
            raise AssertionError(f"Missing Trim coverage in {name}: repeat/all={missing}, overlay={missing_overlay}")
        return {"scope": name, "trim_rules": sum(counts.values()), "methods": dict(counts),
                "covered_trim_ids": len(required & coverage), "covered_overlay_trim_ids": len(required & overlay_coverage),
                "missing": missing, "missing_overlays": missing_overlay, "overlay_settings": sorted(settings)}

    result = [inspect("native", native)]
    for pack in packs:
        effective = dict(native)
        if pack.is_dir():
            effective.update({p.relative_to(pack).as_posix(): p.read_bytes() for p in pack.rglob("*.properties")
                              if "trim" in p.name})
        else:
            with zipfile.ZipFile(pack) as archive:
                effective.update({name: archive.read(name) for name in archive.namelist()
                                  if name.endswith(".properties") and "trim" in Path(name).name})
        result.append(inspect(pack.name, effective))
    return result


def source_routing_matrix(forms):
    """Inventory production branches, explicitly not a geometric or runtime pass matrix."""
    model_root = ROOT / "src/main/java/com/oliver/erydon/client/model"

    def pointer(filename, token):
        path = model_root / filename
        lines = path.read_text().splitlines()
        return {"file": path.relative_to(ROOT).as_posix(),
                "line": next(i for i, line in enumerate(lines, 1) if token in line)}

    references = {
        "physical_helper": pointer("SynapheiaMultifaceConnections.java", "static boolean supports(BlockState"),
        "physical_mask": pointer("SynapheiaRepeatBakedModel.java", "static int surfaceConnectionMask("),
        "cube_mask": pointer("SynapheiaRepeatBakedModel.java", "static int connectionMask("),
        "slope_classifier": pointer("ErydonSlopeModelClassifier.java", "private static Family familyForPath("),
        "diagonal_eligibility": pointer("SynapheiaDiagonalTrim.java", "static boolean eligible("),
        "diagonal_source": pointer("SynapheiaRepeatBakedModel.java", "private SynapheiaSlopeConnections.Surface physicalTrimSurface("),
        "diagonal_neighbours": pointer("SynapheiaRepeatBakedModel.java", "private List<SynapheiaDiagonalTrim.PlacedSurface> trimNeighbours("),
    }
    helper = {"stairs", "stairs_shallow_bottom", "stairs_shallow_top", "layer_multiface"}
    slopes = {form for form in forms if form.startswith("slope")}
    stairs = helper - {"layer_multiface"}
    prototypes = {"slope", "slope_shallow_lower", "slope_shallow_upper", "slope_steep_lower", "slope_steep_upper"}
    diagonal = {"block"} | stairs | prototypes

    def route(form):
        if form == "block":
            return "full_cube"
        if form in helper:
            return "physical_helper"
        if form in slopes:
            return "slope_surfaces"
        raise AssertionError(f"New Trim form requires source-routing review: {form}")

    rows = []
    for source, target in itertools.product(forms, repeat=2):
        mixed = (source in slopes and target in helper) or (target in slopes and source in helper)
        supported_mixed = (source in prototypes and target in stairs) or (target in prototypes and source in stairs)
        rows.append({"source_form": source, "target_form": target,
                     "source_physical_mask_route": route(source), "target_physical_mask_route": route(target),
                     "physical_mask_routing_available": True,
                     "diagonal_perimeter_source_allowed": source in diagonal,
                     "diagonal_perimeter_neighbour_contributor": target in diagonal,
                     "diagonal_pair_candidate": source in diagonal and target in diagonal,
                     "mixed_slope_stair_or_multiface": mixed,
                     "mixed_diagonal_union_supported": supported_mixed,
                     "limitation": "Vertical slope or multiface diagonal union remains outside this extension" if mixed and not supported_mixed
                         else "No diagonal perimeter route for this pair" if source not in diagonal or target not in diagonal
                         else "Candidate only; real side-face contact, visibility and nearby-slope activation still apply"})
    summary = {"contract": "source-routing coverage map, not runtime or visual proof",
               "ordered_form_pairs": len(rows), "physical_mask_routes_available": len(rows),
               "diagonal_pair_candidates": sum(r["diagonal_pair_candidate"] for r in rows),
               "mixed_slope_stair_or_multiface_pairs": sum(r["mixed_slope_stair_or_multiface"] for r in rows),
               "supported_mixed_slope_stair_pairs": sum(r["mixed_diagonal_union_supported"] for r in rows),
               "diagonal_forms": sorted(diagonal), "references": references,
               "limits": ["The ordered form counts describe the general ramp-side route. Focused runtime checks cover shallow flights and qualifying partial cube/stair and cube/layer contacts in cardinal planes.",
                          "The geometric perimeter uses the existing shared native Trim tiles.",
                          "trimNeighbours contributes full cubes, exact stair and layer patches, and eligible standard, shallow and steep slopes.",
                          "Most top, underside and folded joins retain the physical-mask path. The lower-tread/ramp-back hinge has focused runtime tests.",
                          "Vertical slope diagonal unions remain outside this extension."]}
    return rows, summary


def font(size):
    try:
        return ImageFont.truetype("DejaVuSans.ttf", size)
    except OSError:
        return ImageFont.load_default(size=size)


def diagram(path, records, variants):
    image = Image.new("RGB", (1560, 780), "#101722")
    draw = ImageDraw.Draw(image)
    draw.text((34, 24), "TRIM CONTACT ORACLE - HEADLESS GEOMETRY DIAGRAM", font=font(27), fill="#edf2fa")
    draw.text((34, 65), "Authored JSON volumes | not gameplay | gold = actual shared edge | red = edge that must stay closed",
              font=font(18), fill="#b4c0cf")
    lookup = {(f, s): b for f, s, b in variants}
    for column, contact in enumerate(("none", "partial", "full")):
        row = next(r for r in records if r["form"] == "stairs" and r["physical_contact"] == contact
                   and r["distance"] == 1 and r["neighbour_dx"] == 1 and r["cube_face"] == "up")
        left, top, scale = 50 + column * 510, 195, 180
        draw.text((left, 123), f"{contact.upper()} CONTACT", font=font(24), fill="#f1c462")
        shape = face_at(lookup[(row["form"], row["state"])], "up", 1)
        transform = lambda x, y: (left + x * scale, top + (1 - y) * scale)
        draw.rectangle((transform(0, 1), transform(1, 0)), fill="#50657d", outline="#9eafc5", width=2)
        pieces = list(shape.geoms) if hasattr(shape, "geoms") else [shape]
        for piece in pieces:
            if piece.is_empty or not hasattr(piece, "exterior"):
                continue
            draw.polygon([transform(x + 1, y) for x, y in piece.exterior.coords], fill="#71869b", outline="#bfd0df", width=2)
        draw.line((transform(1, 0), transform(1, 1)), fill="#e96e6e", width=7)
        covered = shape.intersection(LineString([(0, 0), (0, 1)]))
        for line in list(covered.geoms) if hasattr(covered, "geoms") else [covered]:
            if line.geom_type == "LineString":
                draw.line([transform(x + 1, y) for x, y in line.coords], fill="#ffd36c", width=7)
        draw.text((left, 412), "Cube", font=font(19), fill="#e4eaf2")
        draw.text((left + 195, 412), "Stair top face", font=font(19), fill="#e4eaf2")
        draw.text((left, 458), row["state"].replace(",", "\n"), font=font(18), fill="#bac7d9", spacing=6)
        draw.text((left, 552), f"Shared: {row['shared_edge_fraction'] * 100:g}%", font=font(23), fill="#f1c462")
    draw.text((34, 652), "One neighbour ID cannot represent these three different joins.", font=font(24), fill="#edf2fa")
    draw.text((34, 695), "Partial contact needs a split at the real stair boundary; the uncovered half keeps its perimeter.",
              font=font(21), fill="#b4c0cf")
    image.save(path)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--minecraft-jar", type=Path, default=Path.home() / ".gradle/caches/fabric-loom/1.20.1/minecraft-client.jar")
    parser.add_argument("--output", type=Path, default=ROOT / "build/reports/trim-connectivity")
    parser.add_argument("--pack", type=Path, action="append", default=[], help="Read-only Collection ZIP or source root; repeatable")
    args = parser.parse_args()
    inventory_rows, forms, materials = inventory()
    models = Models(args.minecraft_jar)
    rows, variants = matrix(models)
    stair_ids, stair_states = check_family_geometry(models, inventory_rows, variants)
    coverage = rule_coverage(inventory_rows, args.pack)
    routing_rows, routing_summary = source_routing_matrix(forms)
    touching = [r for r in rows if r["distance"] == 1]
    summary = {"contract": "independent authored JSON volume oracle, not runtime render proof",
               "registered_trim_ids": len(inventory_rows), "materials": len(materials), "metals": 2,
               "forms": forms, "unique_stair_states": len(variants),
               "registered_stair_ids_geometry_checked": stair_ids,
               "registered_stair_states_geometry_checked": stair_states, "touching_scenes": len(touching),
               "touching_contacts": dict(sorted(Counter(r["physical_contact"] for r in touching).items())),
               "detached_controls": len(rows) - len(touching),
               "rule_coverage": coverage,
               "source_routing": routing_summary,
               "waterlogging": "collapsed; identical models", "native_model_bounds_preserved": True,
               "limits": ["No runtime slope/custom-baked/multiface geometry is synthesized here.",
                          "No textures, shaders, resource packs, options or saves are changed.",
                          "Contact only; rendering of partial edges still needs runtime regressions and visual checking."]}
    args.output.mkdir(parents=True, exist_ok=True)
    (args.output / "inventory.json").write_text(json.dumps(inventory_rows, indent=2) + "\n")
    (args.output / "summary.json").write_text(json.dumps(summary, indent=2) + "\n")
    fixture = [{"form": form, "state": state, "properties": dict(s.split("=") for s in state.split(",")),
                "boxes": boxes} for form, state, boxes in variants]
    (args.output / "stair_geometry.json").write_text(json.dumps(fixture, indent=2) + "\n")
    (args.output / "source-routing.json").write_text(json.dumps(routing_summary, indent=2) + "\n")
    with (args.output / "form-pairs.csv").open("w", newline="", encoding="utf-8") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(routing_rows[0]))
        writer.writeheader()
        writer.writerows(routing_rows)
    with (args.output / "stair-cube-matrix.csv").open("w", newline="", encoding="utf-8") as stream:
        writer = csv.DictWriter(stream, fieldnames=list(rows[0]))
        writer.writeheader()
        writer.writerows(rows)
    diagram(args.output / "stair-cube-contact-diagram.png", rows, variants)
    print(json.dumps(summary, indent=2))


if __name__ == "__main__":
    main()
