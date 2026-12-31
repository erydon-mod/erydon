"""Bind the Gothic wall to the shared dressed-stone palette and native Synapheia tiles."""
import argparse
import json
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1] / "src/main/resources/assets"
ASSETS = ROOT / "erydon"
RULES = ROOT / "minecraft/synapheia/erydon"


def files():
    windows = sorted((ASSETS / "blockstates").glob("*_window_gothic.json"))
    assert len(windows) == 81
    for source in windows:
        stone = source.stem.removesuffix("_window_gothic")
        name = stone + "_wall_gothic"
        anchor = "block/internal/wrapped/" + name
        model = "erydon:" + anchor
        rule = (RULES / stone / ("a_" + source.stem + ".properties")).read_text(encoding="utf-8")
        texture = json.loads((ASSETS / f"models/item/{stone}_wall_georgian.json").read_text())["textures"]["particle"]
        assert "matchTiles=" + texture + "\n" in rule
        assert "matchBlocks=erydon:" + source.stem + "\n" in rule
        yield RULES / stone / ("a_" + name + ".properties"), rule.replace(source.stem, name)
        yield ASSETS / f"blockstates/{name}.json", {"multipart": [{"apply": {"model": model}}]}
        yield ASSETS / f"models/{anchor}.json", {"textures": {"particle": texture}, "elements": []}
        yield ASSETS / f"models/item/{name}.json", {
            "parent": model,
            "display": {
                "gui": {"rotation": [17, 152, 0], "translation": [0, -1, 0], "scale": [.89]*3},
                "fixed": {"scale": [.85]*3},
                "ground": {"translation": [0, 3, 0], "scale": [.25]*3},
                "thirdperson_righthand": {"rotation": [75,45,0], "translation": [0,2.5,0], "scale": [.375]*3},
                "firstperson_righthand": {"rotation": [0,45,0], "scale": [.65]*3}
            }
        }


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    check = parser.parse_args().check
    for path, data in files():
        value = data if isinstance(data, str) else json.dumps(data, indent=2) + "\n"
        if check:
            if path.read_text(encoding="utf-8") != value:
                raise SystemExit(f"Stale wall asset: {path}")
        else:
            path.write_text(value, encoding="utf-8", newline="\n")
    print("Gothic tracery | 81 wall finishes | common mesh and 81 native rules")
