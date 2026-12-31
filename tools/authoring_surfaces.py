"""Authoring boundaries for unconverted compound models and binding-only tools.

Raw fallback and compiled geometry are a pair. Only the loader and the audit
of a released assembly may resolve old face offsets to displaced vertices.
A fresh derivation must never acquire those vertices, even under another key.
"""
from __future__ import annotations

import argparse
import hashlib
import json
from pathlib import Path

import model_raw_uv_safety as uv

ASSETS = Path("src/main/resources/assets/erydon")
RAW = ASSETS / "authoring_models"

# An exact same-facing pair in each unbiased icon, outside the placed mesh
# plans. Indexing is zero-based. Retire the lock only with a geometric solution
# for the complete family, including the fallback, icon and multi-cell joins.
CONFLICT = {
    "arch_georgian": "elements[204].south and elements[216].south",
    "arch_romanesque": "elements[89].up and elements[96].up",
    "alcove_georgian": "elements[57].north and elements[109].north",
}

# SHA-256 of (1) released raw fallbacks plus their compiled bindings and
# authoring references, (2) fresh in-memory geometry with no separation pass.
# Separate fingerprints are essential. The old short Georgian and non-column
# Romanesque references contain baked displacement even without a face field.
FROZEN = {
    "arch_georgian": (
        "b35aa8e107a32e7b46a131618b8e1eeb533ae678ff9525d9712dc578bd12ebee",
        "0d8a01dd14dcd60f1fd32544d179bba7779fceaa7e1ae031eafc5f31460d7315",
    ),
    "arch_romanesque": (
        "9e9818d81c45776d426c0c1877740cf217a461832b52690bbbef6669c6e94649",
        "9570f3fda4b5da245143490f8c779011644249599d45513fe23a190dc6fb414c",
    ),
    "alcove_georgian": (
        "5ae196bd33dbd50b006b2e1f3a003be051950ca2f17eb61329cd338925f86ca7",
        "0ba921875445710a4b8696553af27c23340016c6bf354201971ddf62f5fa444d",
    ),
}


# Known positive-area overlaps in the assembled Gothic children. Each example
# remains exposed from the shared face normal after clipping away nearer stone.
# Excludes hidden contacts and edge-only joins. Bindings may still regenerate.
FROZEN_JOINS = {
    "alcove_gothic_double_side_left": (
        "1164c3a1825e6832318340e576b0b6da4e215028d2352598c7418e30b93a85d7",
        "2x1 alcove_gothic_single_back[0].west / alcove_gothic_double_side_left[4].north"),
    "alcove_gothic_double_side_right": (
        "87b978537647cfbeddec6865c1f9566afd5fb6d16a3d3faab4c87b5a98755f07",
        "2x1 alcove_gothic_single_back[0].east / alcove_gothic_double_side_right[4].north"),
    "alcove_gothic_double_top_left": (
        "746d8de0641bdb145830c1beaedfe60f3981279b49acfc3f757f0ef740033c2f",
        "2x1 alcove_gothic_single_back[0].up / alcove_gothic_double_top_left[41].up"),
    "alcove_gothic_double_top_right": (
        "8ed438ae7343b13d2855fc54aad220e2707c10f36aefa8314a62fc06dfa4dc63",
        "2x1 alcove_gothic_single_back[0].up / alcove_gothic_double_top_right[41].up"),
    "alcove_gothic_single_back": (
        "bf7e3ec7d0c7bb119a4a89a75bc63f3462532bbd49fc5038157c60239fa5d03a",
        "1x1 alcove_gothic_single_back[0].up / alcove_gothic_single_top[72].up"),
    "alcove_gothic_single_sides": (
        "d8a84031cfb1d219743cccd6721321a1dcce47f9cfc5ab9fc705fbcdff188e6a",
        "1x1 alcove_gothic_single_back[0].west / alcove_gothic_single_sides[8].north"),
    "alcove_gothic_single_top": (
        "ca178d4e14ccc129337d887c127c456239e225650e666a90de5c5b613d5b59ce",
        "1x1 alcove_gothic_single_back[0].up / alcove_gothic_single_top[72].up"),
    "alcove_gothic_triple_side_center": (
        "80dd95cf8bbf9522432a815d26c176026f4ff0e4ec9787659144332473491369",
        "3x1 alcove_gothic_triple_side_center[1].up / alcove_gothic_triple_side_center[2].up"),
    "alcove_gothic_triple_side_left": (
        "7614787e64d46fa8fc61fb0528162b0c619d3edc1520f620d848d6635f5a873b",
        "3x1 alcove_gothic_triple_side_left[7].west / alcove_gothic_triple_top_left[42].west"),
    "alcove_gothic_triple_side_right": (
        "11359083c579f03dff3e557b2a9831b5277e22b1330f14f029e93005930a73ad",
        "3x1 alcove_gothic_triple_side_right[7].east / alcove_gothic_triple_top_right[40].east"),
    "alcove_gothic_triple_top_center": (
        "afadc1fe31dd30c6728c9b62e5f4ca029bc91b714c6340c84c98238c7d8cfc55",
        "3x1 alcove_gothic_single_back[0].up / alcove_gothic_triple_top_center[32].up"),
    "alcove_gothic_triple_top_left": (
        "262ce4f3955e2b9eafb4f711501c3371084604762dcf59b18b904a8fc48ae7ed",
        "3x1 alcove_gothic_triple_side_left[7].west / alcove_gothic_triple_top_left[42].west"),
    "alcove_gothic_triple_top_right": (
        "ac3888144f8c9431e989b70cbbd8e56b55e29a0de6a9d82f329202ab69a49e09",
        "3x1 alcove_gothic_triple_side_right[7].east / alcove_gothic_triple_top_right[40].east"),
    "arch_gothic_corner_medium": (
        "d27af43db2c8208edb4ec0092ee47ebc475282c91f8a352e74628468155b17da",
        "2x1 mirrored left and right arch_gothic_corner_medium[10].up"),
    "arch_gothic_corner_small": (
        "37f9da8dcc49289edb1038c1ebc658f1370ddf98c060e1d20594e29ce1de972c",
        "1x1 arch_gothic_corner_small[16].up / arch_gothic_side_small[0].up"),
    "arch_gothic_side_small": (
        "8cb54d78c64c64fe82d494500a722213c237fc8a8204c4a44572397dc3d72a20",
        "1x1 arch_gothic_corner_small[16].up / arch_gothic_side_small[0].up"),
}


def reject_offsets(document, source):
    for index, element in enumerate(document.get("elements", [])):
        for direction, face in element.get("faces", {}).items():
            if "erydon_normal_offset" in face:
                raise ValueError(f"{source}: elements[{index}].faces.{direction} has a legacy "
                                 "normal offset. Authoring cannot copy or bake it into a new surface.")


def _structure(model):
    # Only neutral texture binding and the existing raw UV contract may change.
    # Comparing everything else catches both coordinate edits and renamed fields.
    result = {k: v for k, v in model.items() if k not in ("textures", "elements")}
    result["elements"] = [
        {**element, "faces": {
            name: {k: v for k, v in face.items() if k not in ("texture", "uv", uv.OFFSET_KEY)}
            for name, face in element["faces"].items()
        }} for element in model["elements"]
    ]
    return result


def require_binding_only(outputs: dict[Path, bytes], raw: Path) -> None:
    """Check the entire proposed Gothic batch before opening any output."""
    for path, data in outputs.items():
        if path.is_relative_to(raw.parent / "models"):
            if json.loads(data).get("elements"):
                raise ValueError(f"{path}: a material or icon binding cannot replace the shared geometry")
            continue
        if not path.is_relative_to(raw):
            continue
        stored = path.read_bytes()
        current = json.loads(stored)
        proposed = json.loads(data)
        reject_offsets(proposed, path)
        if _structure(current) != _structure(proposed):
            raise ValueError(f"{path}: texture or UV normalization changed the authored geometry. "
                             "Review the fitted join and its lighting before generating. No files written.")
        if path.stem in FROZEN_JOINS:
            expected, join = FROZEN_JOINS[path.stem]
            digest = hashlib.sha256(stored.replace(b"\r\n", b"\n")).hexdigest()
            if stored != data or digest != expected:
                raise ValueError(f"{path}: unresolved assembled overlap at {join}. "
                                 "Raw geometry frozen. No files written.")
        if stored == data:
            continue
        import model_z_fighting_safety as audit
        report = audit.scan_model_document(proposed, relative_path=path.name, source_sha256="",
                                           raw_authoring=True, enable_raw_transforms=True)
        for finding in report["findings"]:
            if finding["orientation"] == "same" and finding["plane_quality"] == "exact":
                a, b = finding["a"], finding["b"]
                raise ValueError(f"{path}: elements[{a['element']}].{a['face']} and "
                                 f"elements[{b['element']}].{b['face']} overlap over "
                                 f"{finding['overlap_area']:.9g} square units. No files written.")
        if report["unsupported"]:
            raise ValueError(f"{path}: review {report['unsupported'][0]} before normalization")


def _record(digest, path, body):
    digest.update(path.as_posix().encode() + b"\0")
    digest.update(hashlib.sha256(body.replace(b"\r\n", b"\n").replace(b"\r", b"\n")).digest())


def fingerprints(repo, outputs):
    saved, candidate = hashlib.sha256(), hashlib.sha256()
    plans = json.loads((repo / ASSETS / "meshes/surfaces/raw.json").read_bytes())
    for path, proposed in sorted(outputs.items(), key=lambda item: item[0].as_posix()):
        stored = (repo / path).read_bytes()
        if path.is_relative_to(RAW):
            reject_offsets(json.loads(proposed), path)
            key = path.relative_to(ASSETS).as_posix()
            plan = plans.get(key)
            if plan:
                source = hashlib.sha256(stored.replace(b"\r\n", b"\n").replace(b"\r", b"\n")).hexdigest()
                if source != plan["sha256"]:
                    raise ValueError(f"{path}: stale source digest would bypass the surface mesh")
                _record(saved, path, json.dumps(plan, sort_keys=True).encode())
        elif not path.is_relative_to("authoring"):
            if stored != proposed:
                raise ValueError(f"{path}: material binding or collision differs from the saved master")
            continue
        _record(saved, path, stored)
        _record(candidate, path, proposed)
    return saved.hexdigest(), candidate.hexdigest()


def check_frozen(repo, family, derive, *, check):
    blocker = (f"{family} regeneration frozen. Without legacy offsets, {family}_icon.json "
               f"{CONFLICT[family]} overlap on the same plane. Review the icon, placed joins, "
               "fallback and mesh digests together. No files written.")
    if not check:
        raise ValueError(blocker + " Use --check for read-only verification.")
    outputs = derive(repo)
    saved, candidate = fingerprints(repo, outputs)
    if saved != FROZEN[family][0]:
        raise ValueError("Existing fallback, assembly or compiled plan changed. " + blocker)
    if candidate != FROZEN[family][1]:
        raise ValueError("Unbiased derivation differs from its reviewed master. " + blocker)
    return len(outputs)


def main(description, root, generate):
    parser = argparse.ArgumentParser(description=description)
    parser.add_argument("--check", action="store_true", help="Derive in memory and verify frozen assets")
    args = parser.parse_args()
    try:
        count = generate(root, check=args.check)
    except (OSError, ValueError) as error:
        parser.error(str(error))
    print(f"Read-only check passed for {count} paths. Legacy assets remain frozen.")
