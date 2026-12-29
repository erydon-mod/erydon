#!/usr/bin/env python3
"""Maintain the player assets and dedicated CTM rules for vertical slope layers."""

import argparse
from collections import Counter
import json
from pathlib import Path

from audit_wall_light_ctm import Resources
from sync_extra_languages import block_name
from sync_layer_placement_ctm import aliases, properties


ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "src/main/resources"
ASSETS = RES / "assets/erydon"
CTM = RES / "assets/minecraft/synapheia/erydon"
WRAPPED = "block/internal/wrapped"
STOCK_SUFFIX = "_slope_vertical"
LAYER_SUFFIX = STOCK_SUFFIX + "_layer"
RULE_PREFIX = "z_slope_vertical_layer_"
LOOT = RES / "data/erydon/loot_tables/blocks"
TEXT = {
    "en_us": (
        "vertical slope layer diagonal layer diagonal wall diagonal cladding eighth",
        "Place it like a Vertical Slope. Click the top of either half to add one eighth.",
        "Click the diagonal step or the floor in the empty half to fill that side with the same material.",
    ),
    "de_de": (
        "vertikale Schrägschicht diagonale Schicht diagonale Wand Verkleidung Achtel",
        "Wie eine vertikale Schräge platzieren. Ein Klick auf die Oberseite einer Hälfte fügt ein Achtel hinzu.",
        "Mit demselben Material auf die diagonale Stufe oder den Boden der leeren Hälfte klicken, um diese Seite zu füllen.",
    ),
    "es_es": (
        "capa de pendiente vertical capa diagonal pared diagonal revestimiento octavo",
        "Colócala como una pendiente vertical. Haz clic arriba de cualquiera de las mitades para añadir un octavo.",
        "Con el mismo material, haz clic en el escalón diagonal o en el suelo de la mitad vacía para rellenarla.",
    ),
    "fr_fr": (
        "couche de pente verticale couche diagonale mur diagonal parement huitième",
        "Placez-la comme une pente verticale. Cliquez sur le dessus de l’une des moitiés pour ajouter un huitième.",
        "Avec le même matériau, cliquez sur la marche diagonale ou sur le sol de la moitié vide pour la remplir.",
    ),
    "ja_jp": (
        "垂直斜面レイヤー 対角レイヤー 斜め壁 斜めの外装 8分の1",
        "垂直斜面と同じように設置します。どちらか半分の上面をクリックすると、8分の1ずつ高くなります。",
        "同じ素材を持ち、斜めの段差か空いている半分の床をクリックすると、その側を埋められます。",
    ),
}


def json_data(value):
    return (json.dumps(value, ensure_ascii=False, indent=2) + "\n").encode("utf-8")


def layer_loot(identifier):
    def count_at(property_name, value, *, add):
        function = {"function": "minecraft:set_count", "count": value}
        if add:
            function["add"] = True
        function["conditions"] = [{
            "condition": "minecraft:block_state_property",
            "block": identifier,
            "properties": {property_name: str(value)},
        }]
        return function

    functions = [count_at("first_layers", depth, add=False) for depth in range(9)]
    functions.extend(count_at("second_layers", depth, add=True) for depth in range(1, 9))
    entry = {"type": "minecraft:item", "name": identifier, "functions": functions}
    pool = {"rolls": 1, "entries": [entry], "conditions": [{"condition": "minecraft:survives_explosion"}]}
    # The functions repeat the same condition shape at every depth. Keep that list compact on disk.
    return (json.dumps({"type": "minecraft:block", "pools": [pool]}, separators=(",", ":")) + "\n").encode("utf-8")


def localized_name(source, locale, english):
    if locale in ("fr_fr", "ja_jp"):
        return block_name(english, locale)
    if locale == "en_us":
        return english
    if locale == "de_de":
        return source.replace("Vertikale Schräge", "Schicht für vertikale Schräge")
    return source.replace("Pendiente vertical", "Capa de pendiente vertical").replace(
        "Vertical Pendiente", "Capa de pendiente vertical")


def language_files(family):
    en = json.loads((ASSETS / "lang/en_us.json").read_bytes())
    keys = ["search.erydon.slope_vertical_layer", "tooltip.erydon.family.slope_vertical_layer.1",
            "tooltip.erydon.family.slope_vertical_layer.2"]
    for locale, phrases in TEXT.items():
        path = ASSETS / "lang" / (locale + ".json")
        original = path.read_bytes()
        data = json.loads(original)
        expected = dict(zip(keys, phrases))
        for source, target in family.items():
            source_key = "block.erydon." + source
            english = en[source_key].removesuffix("Vertical Slope") + "Vertical Slope Layer"
            target_name = localized_name(data[source_key], locale, english)
            if target_name == data[source_key]:
                raise ValueError(f"Missing {locale} slope layer name for {source}")
            expected["block.erydon." + target] = target_name
        # Keep existing hand-authored entries and whitespace in place, including unrelated edits.
        newline = b"\r\n" if b"\r\n" in original else b"\n"
        content = original.rstrip()[:-1].rstrip()
        added = []
        for key, value in expected.items():
            if key not in data:
                added.append(("    " + json.dumps(key) + ": " + json.dumps(value, ensure_ascii=False)).encode("utf-8"))
            elif data[key] != value:
                raise ValueError(f"Out of date generated entry in {locale}: {key}")
        yield path, content + b"," + newline + (b"," + newline).join(added) + newline + b"}" + newline if added else original


def ctm_files(family):
    remap = aliases()
    by_source = {"erydon:" + source: "erydon:" + target for source, target in family.items()}
    coverage = Counter()
    for source in sorted(CTM.rglob("*.properties")):
        if source.name.startswith(RULE_PREFIX):
            continue
        rule = properties(source.read_bytes())
        if rule.get("method") not in ("repeat", "overlay_ctm"):
            continue
        names = {remap.get(name, name) for name in rule.get("matchBlocks", "").split()}
        selected = sorted(by_source[name] for name in names & by_source.keys())
        if not selected:
            continue
        if rule["method"] == "repeat":
            coverage.update(selected)
        rule["matchBlocks"] = " \\\n  ".join(selected)
        header = "# Generated by tools/generate_vertical_slope_layers.py from " + source.name + ".\n"
        output = header + "".join(f"{key}={value}\n" for key, value in rule.items())
        yield source.with_name(RULE_PREFIX + source.name), output.encode("utf-8")
    missing = sorted(identifier for identifier in by_source.values() if coverage[identifier] != 1)
    if missing:
        raise ValueError(f"Expected one dedicated repeat rule per layer: {missing}")


def source_model(identifier):
    stock = json.loads((ASSETS / "blockstates" / (identifier + ".json")).read_bytes())
    return stock["multipart"][0]["apply"]["model"]


def prepared_files(family):
    for source, target in family.items():
        model = f"erydon:{WRAPPED}/{target}"
        yield ASSETS / "blockstates" / (target + ".json"), json_data({"multipart": [{"apply": {"model": model}}]})
        yield ASSETS / "models" / WRAPPED / (target + ".json"), json_data({"parent": source_model(source)})
        yield ASSETS / "models/item" / (target + ".json"), json_data({"parent": model})
        yield LOOT / (target + ".json"), layer_loot("erydon:" + target)
    yield from language_files(family)
    yield from ctm_files(family)


def audit_resources(family, rules, packs):
    native = Resources()
    for pack in (None, *packs):
        overlay = Resources(pack) if pack else native

        def read(path, size=None):
            return overlay.read(path, size) or native.read(path, size)

        for source, target in family.items():
            first_model = f"erydon:{WRAPPED}/{target}"
            state = json.loads(read(f"assets/erydon/blockstates/{target}.json"))
            if state != {"multipart": [{"apply": {"model": first_model}}]}:
                raise ValueError(f"Unexpected placed model for {target}: {pack}")
            model = json.loads(read(f"assets/erydon/models/{WRAPPED}/{target}.json"))
            parent = source_model(source)
            if model.get("parent") != parent:
                raise ValueError(f"Unexpected inherited stock sprite for {target}: {pack}")
            namespace, model_path = parent.split(":", 1)
            sprite = json.loads(read(f"assets/{namespace}/models/{model_path}.json"))["textures"]["particle"]
            namespace, texture = sprite.split(":", 1)
            if not read(f"assets/{namespace}/textures/{texture}.png", 8):
                raise ValueError(f"Missing slope layer sprite {sprite}: {pack}")
        tiles = set()
        for path, expected in rules.items():
            actual = read(path.relative_to(RES).as_posix())
            if actual != expected:
                raise ValueError(f"Pack replaces a new dedicated slope layer rule: {path.name} ({pack})")
            for tile in properties(actual)["tiles"].split():
                namespace, tile = tile.split(":", 1) if ":" in tile else ("minecraft", tile)
                tiles.add(f"assets/{namespace}/{tile}.png")
        for tile in tiles:
            if read(tile, 8) != b"\x89PNG\r\n\x1a\n":
                raise ValueError(f"Missing slope layer CTM tile {tile}: {pack}")
        if pack:
            overlay.zip.close()
        print(f"{pack.name if pack else 'native'}: {len(family)} slope layers, {len(rules)} CTM rules, {len(tiles)} distinct tile files")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Verify files without writing.")
    parser.add_argument("--pack", type=Path, action="append", default=[], help="Verify an optional pack above native resources.")
    args = parser.parse_args()
    family = {path.stem: path.stem.removesuffix(STOCK_SUFFIX) + LAYER_SUFFIX
              for path in sorted((ASSETS / "blockstates").glob("*" + STOCK_SUFFIX + ".json"))}
    if not family:
        raise ValueError("No stock vertical slopes found")
    files = dict(prepared_files(family))
    changed = [path for path, data in files.items() if not path.is_file() or path.read_bytes() != data]
    if changed and args.check:
        raise SystemExit(f"{len(changed)} generated files are out of date. First: {changed[0].relative_to(ROOT)}")
    for path in changed:
        path.parent.mkdir(parents=True, exist_ok=True)
        path.write_bytes(files[path])
    generated_rules = {path: data for path, data in files.items() if path.name.startswith(RULE_PREFIX)}
    audit_resources(family, generated_rules, args.pack)
    print(f"Vertical slope layer assets: {len(changed)} files updated")


if __name__ == "__main__":
    main()
