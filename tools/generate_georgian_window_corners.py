"""Derive Georgian fixed fanlights, open cluster edges and corner assemblies.

The authored ordinary-window templates remain authoritative. Fixed frame stone,
UVs and pane coatings are retained; the cluster jamb is clipped below the fanlight
to clear its opening, and exposed stone cuts gain implicit-UV caps.
Wing selection uses canonical JSON. Mesh bindings require the same normalized
source bytes as the runtime loader, even when the parsed JSON is unchanged.
"""

from __future__ import annotations

import argparse
import copy
import hashlib
import json
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
MODELS = ROOT / "src/main/resources/assets/erydon/models/block/window/french_georgian"
PREFIX = "window_french_georgian_"
MODEL_ID = "erydon:block/window/french_georgian/"
# Common depth of the fixed frame and a two-eighth vertical layer, in model units.
FRAME_DEPTH = 4
# Explicit authored assemblies: bars, rails, edge stiles and the swinging pane.
# Do not infer ownership from individual baked faces: front edges of a wing can
# occupy the same depth as a fixed fanlight.
WINGS = {
    "single_lh": ({0, 3, 4, 5, 14, 23, 24, 33, 35, 36},
                  "4471f802445fdb478e02f063181e40449e3dbc7e08acee60fcc7b622d5788701"),
    "single_rh": ({0, 10, 11, 12, 13, 23, 24, 33, 34, 36},
                  "895747e3553379eff8f34931181e8b32b595d13aa79e31c6e77aabfcf39a9579"),
    "multi_lh": ({1, 2, 3, 4, 12, 13, 14, 15, 16, 42},
                  "f19384dec98e8ec07e1f1a16515fc16e7dd7d11fe887785ff18009d0064d473b"),
    "multi_rh": ({1, 2, 3, 4, 5, 13, 15, 16, 17, 43},
                  "0a19be872a8045bdb8539ef536ae44de73364ac20b18e60ca2d102fa4257e65a"),
}


# Removing complete wings/jambs also removes the solids that hid these omitted
# element faces. Keep every original face, and cap only the newly exposed cuts.
# Indices are in the derived assemblies, protected by the source hashes above.
CUT_CAPS = {
    "open_corner_upper_multi_lh": {32: ("down",)},
    "open_corner_upper_multi_rh": {33: ("down",)},
    "open_upper_single_mid": {18: ("west",)},
    "open_upper_single_edge_lh": {18: ("west",)},
    "open_upper_single_edge_rh": {18: ("west",)},
}


def cap_exposed_cuts(suffix: str, model: dict) -> None:
    for index, directions in CUT_CAPS.get(suffix, {}).items():
        element = model["elements"][index]
        if any(face["texture"] != "#stone" for face in element["faces"].values()):
            raise ValueError(f"Cut cap targeted non-stone geometry: {suffix} element {index}")
        for direction in directions:
            if direction in element["faces"]:
                raise ValueError(f"Cut cap already exists: {suffix} element {index} {direction}")
            # These cuts sit inside the cell, so neighbour culling is invalid.
            # Implicit UVs let the existing Continuity repeat rule project them.
            element["faces"][direction] = {"texture": "#stone"}


def load(path: Path) -> dict:
    return json.loads(path.read_text(encoding="utf-8"))


def outputs() -> dict[Path, dict]:
    result = {}
    sources = {}
    for suffix, (removed, expected_hash) in WINGS.items():
        source_name = PREFIX + "open_upper_" + suffix
        source = load(MODELS / (source_name + ".json"))
        actual = hashlib.sha256(json.dumps(source, sort_keys=True, separators=(",", ":")).encode()).hexdigest()
        if actual != expected_hash:
            raise ValueError(f"Authored {source_name} changed; review wing ownership before regenerating")
        sources[suffix] = source
        derived = copy.deepcopy(source)
        derived["elements"] = [element for index, element in enumerate(source["elements"]) if index not in removed]
        # Keep the fixed pane and every authored UV/tint/face attribute unchanged.
        fixed_panes = [element for element in derived["elements"]
                       if any(face["texture"] == "#pane" for face in element["faces"].values())]
        if len(fixed_panes) != 1 or fixed_panes[0]["to"][2] - fixed_panes[0]["from"][2] > 0.3:
            raise ValueError(f"Unexpected fixed pane in {source_name}")
        target_name = source_name.replace("_open_upper_", "_open_corner_upper_")
        result[MODELS / (target_name + ".json")] = derived
        for path in sorted(MODELS.glob("*_open_upper_" + suffix + "*.json")):
            if path.name.startswith(PREFIX):
                continue
            child = load(path)
            if child.get("parent") != MODEL_ID + source_name:
                raise ValueError(f"Unexpected authored parent: {path.name}")
            child["parent"] = MODEL_ID + target_name
            result[path.with_name(path.name.replace("_open_upper_", "_open_corner_upper_"))] = child

    # The one-wide fanlight is fixed in every column. Only the lower portion of
    # its full-height jamb belongs to the opening: the upper stone still fills
    # the gaps around the angled arch blocks. Match the opposite fixed jamb's
    # foot, then keep the original wide edge wings without any centre leaves.
    single = sources["single_lh"]
    jamb = single["elements"][34]
    if jamb["from"] != [0, 0, 0] or jamb["to"] != [1.5, 14.5, FRAME_DEPTH]:
        raise ValueError("Authored fixed jamb changed; review open cluster fanlight")
    removed = WINGS["single_lh"][0] | {34}
    fanlight = [copy.deepcopy(element) for index, element in enumerate(single["elements"]) if index not in removed]
    # The standalone left jamb hides the rail's first 1.5 units. Clipping that
    # jamb above the opening exposes the full authored, one-wide bottom rail.
    fanlight[18]["from"][0] = 0
    fixed_jamb = copy.deepcopy(jamb)
    fixed_jamb["from"][1] = single["elements"][2]["from"][1]
    # The clipped bottom lies inside the cell, not on its neighbour boundary.
    fixed_jamb["faces"]["down"].pop("cullface", None)
    fanlight.append(fixed_jamb)
    for suffix in ("mid", "edge_lh", "edge_rh"):
        derived = copy.deepcopy(single)
        derived["elements"] = copy.deepcopy(fanlight)
        if suffix != "mid":
            wing = suffix.replace("edge_", "multi_")
            derived["elements"].extend(copy.deepcopy(element)
                                       for index, element in enumerate(sources[wing]["elements"])
                                       if index in WINGS[wing][0])
        target_name = PREFIX + "open_upper_single_" + suffix
        result[MODELS / (target_name + ".json")] = derived
        for path in sorted(MODELS.glob("*_closed_upper_single*.json")):
            if path.name.startswith(PREFIX):
                continue
            child = load(path)
            if child.get("parent") != MODEL_ID + PREFIX + "closed_upper_single":
                raise ValueError(f"Unexpected authored parent: {path.name}")
            child["parent"] = MODEL_ID + target_name
            result[path.with_name(path.name.replace("_closed_upper_single", "_open_upper_single_" + suffix))] = child

    post_name = PREFIX + "open_corner_post"
    result[MODELS / (post_name + ".json")] = {
        "ambientocclusion": True,
        "elements": [{
            "from": [0, 0, 0], "to": [FRAME_DEPTH, 16, FRAME_DEPTH],
            "faces": {face: {"texture": "#stone"} for face in ("north", "east", "south", "west", "up", "down")},
        }],
    }
    for path in sorted(MODELS.glob("*_closed_lower_single*.json")):
        if path.name.startswith(PREFIX):
            continue
        child = load(path)
        if child.get("parent") != MODEL_ID + PREFIX + "closed_lower_single":
            raise ValueError(f"Unexpected material parent: {path.name}")
        child["parent"] = MODEL_ID + post_name
        result[path.with_name(path.name.replace("_closed_lower_single", "_open_corner_post"))] = child
    for path, model in result.items():
        if path.name.startswith(PREFIX):
            cap_exposed_cuts(path.stem.removeprefix(PREFIX), model)
    return result


# Four fixed corners use authored geometry outside the compiled head plan.
CORNER_MASTERS = {
    "french_georgian/window_french_georgian_open_corner_upper_multi_lh": "e83b12eec87fedb297aa6a264c13108f14dd71dd4709542d780b7e24a5f9c62a",
    "french_georgian/window_french_georgian_open_corner_upper_multi_rh": "9aa8adcef2304c01a6049636fd11684c4c4d922fb632ed807ecd43d82be038a9",
    "french_georgian/window_french_georgian_open_corner_upper_single_lh": "3eb718914aa452cc25c8be6c94b8519333d77e0bf4ae3110f1fd66994ebca067",
    "french_georgian/window_french_georgian_open_corner_upper_single_rh": "9788f37ad2ee7cbd0fc89df31cb190c34bfb5d843c2bc2b28c779e674319c65d"
}


def verify_bindings(generated):
    """Preflight the complete batch, including the post used by corner clipping."""
    plans = load(ROOT / "src/main/resources/assets/erydon/meshes/windows.json")
    for suffix in ("open_upper_single_lh", "open_upper_single_rh", "closed_upper_single",
                   "closed_lower_single", "sill"):
        source = MODELS / (PREFIX + suffix + ".json")
        expected = plans.get("french_georgian/" + source.stem, {}).get("sha256")
        if hashlib.sha256(source.read_text(encoding="utf-8").encode()).hexdigest() != expected:
            raise ValueError(f"{source.name}: source digest would bypass the compiled window mesh. "
                             "Review the corner and its straight neighbour together. No files written.")
    for path, model in generated.items():
        existing = load(path) if path.is_file() else {}
        if not path.name.startswith(PREFIX):
            if model.get("elements") or existing.get("elements"):
                raise ValueError(f"{path.name}: material child overrides the shared window geometry")
            continue
        key = "french_georgian/" + path.stem
        digest = CORNER_MASTERS.get(key) or plans.get(key, {}).get("sha256")
        proposal = (json.dumps(model, indent=2) + "\n").encode()
        if hashlib.sha256(proposal).hexdigest() != digest:
            raise ValueError(f"{path.name}: proposal would bypass the reviewed window mesh. "
                             "Review the fanlight, rail and post together. No files written.")
        if path.is_file() and hashlib.sha256(path.read_text(encoding="utf-8").encode()).hexdigest() != digest:
            raise ValueError(f"{path.name}: changed window master. Preserve the edit and review its mesh digest.")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Verify current generated outputs without writing")
    args = parser.parse_args()
    generated = outputs()
    verify_bindings(generated)
    mismatches = []
    for path, content in generated.items():
        if path.is_file() and load(path) == content:
            continue
        if args.check:
            mismatches.append(str(path.relative_to(ROOT)))
        else:
            path.write_text(json.dumps(content, indent=2) + "\n", encoding="utf-8", newline="\n")
    if mismatches:
        raise SystemExit("Outdated Georgian corner models:\n" + "\n".join(mismatches))
    print(f"Georgian open models {'verified' if args.check else 'generated'}: {len(generated)} files; fixed frame retained; lower cluster jamb cleared; exposed stone cuts capped")


if __name__ == "__main__":
    main()
