#!/usr/bin/env python3
"""Generate thin arch blockstates, item anchors, loot and localised catalogue text.

Run sync_catalogue_tags.py and generate_arch_layer_ctm.py for the related tags
and texture rules. All three tools support read-only --check runs.
"""

import argparse
import json
import re
from pathlib import Path

from sync_extra_languages import MATERIALS, block_name, read


RES = Path(__file__).resolve().parents[1] / "src/main/resources"
ASSETS = RES / "assets/erydon"
STATES = ASSETS / "blockstates"
ITEMS = ASSETS / "models/item"
LOOT = RES / "data/erydon/loot_tables/blocks"
STYLES = {
    "romanesque": ("romanischen", "románico"),
    "modern": ("modernen", "moderno"),
    "gothic": ("gotischen", "gótico"),
    "georgian": ("georgianischen", "georgiano"),
}
TEXT = {
    "en_us": (
        "arch layer thin arch vertical layer profiled arch eighth",
        "Place pieces of the same style side by side or stack them to form an arch up to six pieces wide.",
        "Click the front with a matching piece to add 1/8, up to 8/8. Sneak to place a separate piece.",
    ),
    "de_de": (
        "Bogenschicht dünner Bogen vertikale Schicht profilierter Bogen Achtel",
        "Setze Teile desselben Stils neben- oder übereinander. Ein Bogen kann bis zu sechs Teile breit sein.",
        "Klicke mit dem passenden Teil auf die Vorderseite, um jeweils 1/8 bis 8/8 hinzuzufügen. Schleiche, um das Teil separat zu platzieren.",
    ),
    "es_es": (
        "capa de arco arco fino capa vertical arco perfilado octavo",
        "Coloca piezas del mismo estilo en fila o apílalas para formar un arco de hasta seis piezas de ancho.",
        "Haz clic en el frente con una pieza igual para añadir 1/8 cada vez, hasta 8/8. Agáchate para colocar otra pieza por separado.",
    ),
    "fr_fr": (
        "couche d’arc arc fin couche verticale arc profilé huitième",
        "Alignez ou empilez des pièces du même style pour former un arc de six pièces de large au maximum.",
        "Cliquez sur la face avant avec une pièce identique pour ajouter 1/8 à la fois, jusqu’à 8/8. Accroupissez-vous pour la poser séparément.",
    ),
    "ja_jp": (
        "アーチレイヤー 薄いアーチ 垂直レイヤー 装飾アーチ 8分の1",
        "同じ様式の部材を横や縦に並べてアーチを作ります。幅は最大6個分です。",
        "同じ部材を持って正面をクリックすると、厚さが1/8ずつ増え、最大8/8になります。スニークすると隣に別の部材を置けます。",
    ),
}


def family():
    finishes = ("", "_aged", "_ashlar", "_rusticated", "_hewn", "_rock")
    prefixes = {stone.lower() + finish for stone in MATERIALS for finish in finishes}
    result = {}
    for style in STYLES:
        suffix = "_arch_" + style
        sources = {p.stem for p in STATES.glob("*" + suffix + ".json")}
        if sources != {prefix + suffix for prefix in prefixes}:
            raise ValueError(f"Unexpected {style} arch material or finish set")
        for source in sorted(sources):
            result[source] = source.replace("_arch_", "_arch_layer_")
    return result


def layer_loot(identifier):
    # A single item is the default. Higher depths return the stack in that cell.
    functions = [{
        "function": "minecraft:set_count", "count": depth,
        "conditions": [{"condition": "minecraft:block_state_property", "block": identifier,
                        "properties": {"layers": str(depth)}}],
    } for depth in range(2, 9)]
    entry = {"type": "minecraft:item", "name": identifier, "functions": functions}
    pool = {"rolls": 1, "entries": [entry], "conditions": [{"condition": "minecraft:survives_explosion"}]}
    return {"type": "minecraft:block", "pools": [pool]}


def display_name(source, english, locale, data):
    name = english["block.erydon." + source] + " Layer"
    if locale == "en_us":
        return name
    if locale in ("fr_fr", "ja_jp"):
        return block_name(name, locale)
    # Modern has a consistent localised stone/finish prefix in both languages.
    prefix, style = source.rsplit("_arch_", 1)
    template = data["block.erydon." + prefix + "_arch_modern"]
    german, spanish = STYLES[style]
    if locale == "de_de":
        return template.removesuffix("Modern Bogen") + f"Schicht für {german} Bogen"
    return template.removesuffix("Arco moderno") + f"Capa de arco {spanish}"


def languages(ids):
    english = read(ASSETS / "lang/en_us.json")
    keys = ("search.erydon.arch_layer", "tooltip.erydon.family.arch_layer.1", "tooltip.erydon.family.arch_layer.2")
    for locale, phrases in TEXT.items():
        path = ASSETS / "lang" / (locale + ".json")
        data = read(path)
        expected = dict(zip(keys, phrases, strict=True))
        for source, target in ids.items():
            expected["block.erydon." + target] = display_name(source, english, locale, data)
        # Preserve hand-authored formatting and line endings outside this family.
        original = path.read_bytes()
        added = []
        for key, value in expected.items():
            entry = f'    "{key}": {json.dumps(value, ensure_ascii=False)}'.encode()
            if key not in data:
                added.append(entry)
            elif data[key] != value:
                pattern = rb'(?m)^[ \t]*"' + re.escape(key.encode()) + rb'": *"[^\r\n]*"'
                original, count = re.subn(pattern, lambda _: entry, original)
                if count != 1:
                    raise ValueError(f"Cannot update {key} in {locale}")
        if added:
            original = original.rstrip()[:-1].rstrip() + b",\n" + b",\n".join(added) + b"\n}\n"
        if json.loads(original) != data | expected:
            raise ValueError(f"Unexpected changes in {locale}")
        yield path, original


def generated(ids):
    for source, target in ids.items():
        # Some aged anchors still use legacy resource names. Read each real binding.
        state = json.loads((STATES / (source + ".json")).read_bytes())
        model = state["multipart"][0]["apply"]["model"]
        if not model.startswith("erydon:block/internal/wrapped/") or not (ITEMS / (source + ".json")).is_file():
            raise ValueError(f"Unexpected arch model for {source}")
        yield STATES / (target + ".json"), (json.dumps(state, indent=2) + "\n").encode()
        yield ITEMS / (target + ".json"), (json.dumps({"parent": "erydon:item/" + source}, indent=2) + "\n").encode()
        loot = json.dumps(layer_loot("erydon:" + target), separators=(",", ":"))
        yield LOOT / (target + ".json"), (loot + "\n").encode()
    yield from languages(ids)


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true", help="Report stale files without writing.")
    args = parser.parse_args()
    ids = family()
    changes = {path: value for path, value in generated(ids) if not path.is_file() or path.read_bytes() != value}
    if args.check and changes:
        raise SystemExit(f"{len(changes)} out-of-date files, first: {next(iter(changes)).relative_to(RES)}")
    for path, value in changes.items():
        path.write_bytes(value)
    print(f"{len(ids)} arch layers, {len(changes)} files updated")


if __name__ == "__main__":
    main()
