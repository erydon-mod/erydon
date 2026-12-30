"""Bind the shared Gothic components to the French Georgian material set."""
import argparse
import json
from pathlib import Path

ASSETS = Path(__file__).resolve().parents[1] / "src/main/resources/assets"
ROOT = ASSETS / "erydon"
CTM = ASSETS / "minecraft/synapheia/erydon"
FOLDER = "block/window/gothic/"
MODELS = ROOT / "models" / FOLDER
GEORGIAN = "_window_french_georgian"
GOTHIC = "_window_gothic"
SUFFIXES = ("head", "lower", "single_lh", "single_rh", "multi_lh", "multi_rh",
            "top_rail_lh", "top_rail_rh", "post", "sill", "sill_lh", "sill_rh", "rail")


def files():
    for state in sorted((ROOT / "blockstates").glob("*" + GEORGIAN + ".json")):
        prefix = state.stem.removesuffix(GEORGIAN)
        block = prefix + GOTHIC
        rule = CTM / prefix / ("a_" + state.name.replace(".json", ".properties"))
        properties = rule.read_text(encoding="utf-8")
        fields = dict(line.split("=", 1) for line in properties.splitlines() if "=" in line)
        old = fields["matchBlocks"]
        stone = fields["matchTiles"]
        assert old == "erydon:" + state.stem or old == "erydon:" + state.stem.replace("_aged_", "_") + "_aged"
        assert fields["width"] == fields["height"] == "6" and fields["method"] == "repeat"
        assert fields["tiles"].split() == [f"textures/optifine/ctm/{prefix}/{i}" for i in range(36)]
        assert stone == "erydon:block/" + (prefix[:-5] + "_block_aged" if prefix.endswith("_aged") else prefix + "_block")
        yield rule.with_name("a_" + block + ".properties"), properties.replace(old, "erydon:" + block)
        anchor = "block/internal/wrapped/" + block
        yield state.with_name(block + ".json"), {"multipart": [{"apply": {"model": "erydon:" + anchor}}]}
        yield ROOT / "models" / (anchor + ".json"), {"textures": {"particle": stone}, "elements": []}
        for suffix in (*SUFFIXES, "icon"):
            target = ROOT / "models/item" / (block + ".json") if suffix == "icon" else MODELS / f"{block}_{suffix}.json"
            yield target, {"parent": "erydon:" + FOLDER + "window_gothic_" + suffix,
                           "textures": {"stone": stone}}


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    expected = set()
    for path, obj in files():
        text = obj if isinstance(obj, str) else json.dumps(obj, indent=2) + "\n"
        if args.check:
            if not path.exists() or path.read_text(encoding="utf-8") != text:
                raise SystemExit(f"Missing or stale Gothic window file: {path}")
        else:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_text(text, encoding="utf-8", newline="\n")
        expected.add(path)
    for suffix in (*SUFFIXES, "icon"):
        path = MODELS / f"window_gothic_{suffix}.json"
        elements = json.loads(path.read_text(encoding="utf-8"))["elements"]
        assert elements and not any("cullface" in f for c in elements for f in c["faces"].values())
    actual = set(MODELS.glob("*_window_gothic_*.json")) | set(CTM.glob("*/a_*_window_gothic.properties"))
    for folder in ("blockstates", "models/block/internal/wrapped", "models/item"):
        actual.update((ROOT / folder).glob("*_window_gothic.json"))
    if expected != actual:
        raise SystemExit(f"Gothic material coverage mismatch: {sorted(actual ^ expected)[:5]}")
    print(f"{len(expected) // (len(SUFFIXES) + 4)} Gothic finishes, {len(SUFFIXES)} shared components plus icon.")


if __name__ == "__main__":
    main()
