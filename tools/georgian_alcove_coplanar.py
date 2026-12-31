"""Read-only checks of Georgian alcove component and multi-cell joins."""
from __future__ import annotations

import copy

import model_z_fighting_safety as geometry


def state_children(width: int, column: int, part: str) -> tuple[str, ...]:
    prefix = "" if width == 1 else "double_" if width == 2 else "triple_"
    side = "left" if column == 0 else "right" if column == width - 1 else "center"
    sides = "single_sides" if width == 1 else prefix + "side_" + side
    crown = "single_top" if width == 1 else prefix + "top_" + side
    suffixes = ["single_back"]
    if part in ("single", "top"):
        suffixes.append(crown)
    else:
        suffixes.append(sides)
        if column == 0:
            suffixes.append(prefix + part + "_detail_left")
        if column == width - 1:
            suffixes.append(prefix + part + "_detail_right")
    return tuple("alcove_georgian_" + suffix + ".json" for suffix in suffixes)


def _translate(element: dict, dx: int, dy: int) -> dict:
    result = copy.deepcopy(element)
    delta = (dx, dy, 0)
    for key in ("from", "to", "origin"):
        if key in result:
            result[key] = [value + offset for value, offset in zip(result[key], delta)]
    rotation = result.get("rotation")
    if isinstance(rotation, dict) and "origin" in rotation:
        rotation["origin"] = [value + offset for value, offset in zip(rotation["origin"], delta)]
    for face in result.get("faces", {}).values():
        if "erydon_vertices" in face:
            face["erydon_vertices"] = [[value + offset for value, offset in zip(point, delta)]
                                       for point in face["erydon_vertices"]]
    return result


def audit(models: dict[str, dict]) -> dict:
    """Identify both original faces without changing the input documents."""
    conflicts = []
    for name, document in models.items():
        rotations, _ = geometry._raw_group_state(document, len(document["elements"]))
        if rotations:
            raise ValueError(f"Unbaked group rotation in Georgian alcove: {name}")

    def scan(document: dict, identities: list[tuple[str, int]], label: str) -> None:
        report = geometry.scan_model_document(document, relative_path=label, source_sha256="",
                                              raw_authoring=True, enable_raw_transforms=True)
        unexpected = [entry for entry in report["unsupported"]
                      if entry["reason"] != "zero-thickness element is unsupported"]
        if unexpected:
            raise ValueError(f"Unsupported geometry in {label}: {unexpected}")
        for finding in report["findings"]:
            if finding["orientation"] != "same" or finding["plane_quality"] != "exact":
                continue
            endpoints = []
            for side in ("a", "b"):
                face = finding[side]
                endpoints.append((*identities[face["element"]], face["face"]))
            conflicts.append((label, *endpoints, finding["overlap_area"]))

    def layout(cells, label):
        elements, identities = [], []
        for width, column, row, part in cells:
            for name in state_children(width, column, part):
                for index, element in enumerate(models[name]["elements"]):
                    elements.append(_translate(element, column * 16, row * 16))
                    identities.append((name, index))
        scan({"elements": elements}, identities, label)

    for name, document in sorted(models.items()):
        scan(document, [(name, index) for index in range(len(document["elements"]))], name)
    states = clusters = 0
    for width in (1, 2, 3):
        for column in range(width):
            for part in ("single", "base", "middle", "top"):
                layout([(width, column, 0, part)], f"state/{width}/{column}/{part}")
                states += 1
        for height in (1, 2, 3, 4):
            parts = ["single"] if height == 1 else ["base"] + ["middle"] * (height - 2) + ["top"]
            cells = [(width, column, row, part) for row, part in enumerate(parts) for column in range(width)]
            layout(cells, f"cluster/{width}/{height}")
            clusters += 1
    return {"standalone_models_checked": len(models), "single_cell_states_checked": states,
            "cluster_layouts_checked": clusters, "conflicts": conflicts}
