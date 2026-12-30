#!/usr/bin/env python3
"""Generate the Tiled models, language entries, loot and texture rules."""

import argparse
import json
import re
from pathlib import Path


ROOT = Path(__file__).resolve().parents[1]
RESOURCES = ROOT / "src/main/resources"
ASSETS = RESOURCES / "assets/erydon"
MATERIALS = (
    "aganite", "aterzon", "borealis", "brectite", "calacattum", "chalstrom",
    "chrysonyx", "etruscus", "gelastrum", "glacium", "hesperion", "imperium",
    "kelastrion", "kylorion", "latmion", "laurentium", "mielonyx", "nerium",
    "noxoplis", "porphyros", "portorium", "psamatheon", "rosinium",
    "sanguenite", "selenephos", "solistra", "striatus",
)
DARK_GROUT = {"calacattum", "glacium", "latmion", "mielonyx", "rosinium", "striatus"}
FORMS = (
    "block", "slab", "stairs", "layer", "layer_multiface", "layer_vertical",
    "slope", "slope_shallow_lower", "slope_shallow_upper", "slope_steep_lower", "slope_steep_upper",
    "slope_vertical", "slope_vertical_shallow_broad", "slope_vertical_shallow_narrow",
    "slice_horizontal", "slice_vertical", "post", "stairs_shallow_bottom", "stairs_shallow_top",
)
PITCHED_SLOPES = ("slope", "slope_shallow_lower", "slope_shallow_upper", "slope_steep_lower", "slope_steep_upper")
STACKED_FORMS = {"layer", "layer_vertical", "layer_multiface", "slice_horizontal", "slice_vertical", "post"}
MODEL_REFERENCE = re.compile(r'"erydon:(block/(?:[a-z0-9_]+/)+calacattum_[a-z0-9_]+)"')


def json_bytes(value):
    return (json.dumps(value, indent=2, ensure_ascii=False) + "\n").encode("utf-8")


def generate_models(outputs, prefix):
    stone = prefix.removesuffix("_tiled")
    stock_sprite = f'"minecraft:optifine/ctm/{stone}/0"'.encode("ascii")

    def clone(source):
        destination = source.with_name(source.name.replace("calacattum_", prefix + "_", 1))
        if destination in outputs:
            return

        template = source.read_bytes()
        content = template.replace(b"calacattum_", (prefix + "_").encode("ascii"))
        outputs[destination] = content.replace(f'"erydon:block/{prefix}_block"'.encode("ascii"), stock_sprite)
        # Block models refer to nested block model paths. Textures use the flat block/ path.
        for model in MODEL_REFERENCE.findall(template.decode("utf-8")):
            clone(ASSETS / "models" / (model + ".json"))

    for form in FORMS:
        for folder in ("blockstates", "models/item"):
            clone(ASSETS / folder / f"calacattum_{form}.json")
    # The vertical-layer wrapper requests these children directly rather than via its anchor JSON.
    for depth in range(2, 17, 2):
        clone(ASSETS / "models/block/layer/layer" / f"calacattum_layer_vertical_depth{depth}.json")


def generate_loot(path, form):
    block_id = "erydon:" + path
    entry = {"type": "minecraft:item", "name": block_id}

    def set_count(prop, value, count, *, add=False):
        return {
            "function": "minecraft:set_count",
            "count": count,
            **({"add": True} if add else {}),
            "conditions": [{
                "condition": "minecraft:block_state_property",
                "block": block_id,
                "properties": {prop: str(value)},
            }],
        }

    if form == "slab":
        entry["functions"] = [set_count("type", "double", 2)]
    elif form == "layer_multiface":
        # Players place each face once and spend one item per additional shared depth step.
        entry["functions"] = [set_count("layers", layers, layers - 1) for layers in range(1, 9)]
        entry["functions"].extend(
            set_count(face, "true", 1, add=True) for face in ("north", "south", "west", "east", "up", "down")
        )
    elif form in STACKED_FORMS:
        entry["functions"] = [set_count("layers", layers, layers) for layers in range(2, 9)]

    return json_bytes({
        "type": "minecraft:block",
        "pools": [{"rolls": 1, "entries": [entry], "conditions": [{"condition": "minecraft:survives_explosion"}]}],
    })


def generate_languages(outputs):
    wording = {
        "en_us": ("Aged", "Tiled {form}", "tiled square tile grout paving"),
        "de_de": ("Gealtert", "Gefliest {form}", "gefliest Fliese Fuge Pflaster"),
        "es_es": ("Envejecido", "{form} con baldosas", "embaldosado baldosa junta pavimento"),
    }
    for locale, (aged_word, tiled_form, search_terms) in wording.items():
        path = ASSETS / "lang" / (locale + ".json")
        original = path.read_bytes().decode("utf-8")
        labels = json.loads(original)
        additions = {"search.erydon.tiled": search_terms}
        for material in MATERIALS:
            for aged in (False, True):
                prefix = f"{material}{'_aged' if aged else ''}_tiled"
                name = f"{material.title()}{' ' + aged_word if aged else ''}"
                for form in FORMS:
                    form_name = labels[f"block.erydon.calacattum_{form}"].removeprefix("Calacattum ")
                    additions[f"block.erydon.{prefix}_{form}"] = name + " " + tiled_form.format(form=form_name)

        # Keep the existing locale file's formatting and unrelated entries intact.
        newline = "\r\n" if original.endswith("\r\n") else "\n"
        missing = []
        for key, value in additions.items():
            label = json.dumps(value, ensure_ascii=False)
            if key not in labels:
                missing.append(f'  "{key}": {label}')
            elif labels[key] != value:
                original = re.sub(r'("' + re.escape(key) + r'"\s*:\s*)"[^"\r\n]*"',
                                  lambda match: match[1] + label, original, count=1)
        if missing:
            original = original.rsplit("}", 1)[0].rstrip() + "," + newline
            original += ("," + newline).join(missing) + newline + "}" + newline
        outputs[path] = original.encode("utf-8")


def generate_shader_mappings(outputs):
    path = ASSETS / "shaders/block.properties"
    original = path.read_bytes().decode("utf-8")
    mapping = {
        f"erydon:{stone}_{slope}:waterlogged=true": f"erydon:{stone}_tiled_{slope}:waterlogged=true"
        for material in MATERIALS
        for stone in (material, material + "_aged")
        for slope in PITCHED_SLOPES
    }
    lines = []
    seen = set()
    for line in original.splitlines(keepends=True):
        content = line.rstrip("\r\n")
        tokens = content.partition("=")[2].split()
        additions = [mapping[token] for token in tokens if token in mapping]
        seen.update(additions)
        additions = [token for token in additions if token not in tokens]
        lines.append(content + "".join(" " + token for token in additions) + line[len(content):])
    if seen != set(mapping.values()):
        raise ValueError(f"Missing source waterlogged slope mappings: {sorted(set(mapping.values()) - seen)}")
    outputs[path] = "".join(lines).encode("utf-8")


def generate_ctm(outputs):
    minecraft = RESOURCES / "assets/minecraft"
    atlas = minecraft / "atlases/blocks.json"
    atlas_text = atlas.read_bytes().decode("utf-8")
    mask_directory = "optifine/ctm/tiled_grout"
    if mask_directory not in {source.get("source") for source in json.loads(atlas_text)["sources"]}:
        base_dir = "optifine/ctm/aganite"
        anchor = re.compile(
            r"(?m)^ {20}\{\r?\n"
            r'[^\n]*"type":\s+"directory",\r?\n'
            r'[^\n]*"source":\s+"' + re.escape(base_dir) + r'",\r?\n'
            r'[^\n]*"prefix":\s+"' + re.escape(base_dir) + r'/"\r?\n'
            r"[^\n]*\},\r?\n"
        )
        atlas_text, inserted = anchor.subn(
            lambda match: match[0] + match[0].replace(base_dir, mask_directory), atlas_text,
        )
        if inserted != 1:
            raise ValueError(f"Expected a single atlas entry for {base_dir}")
    # Alternate source phases between the two selection pools.
    phases = (*range(0, 36, 2), *range(1, 36, 2))
    for material in MATERIALS:
        for stone in (material, material + "_aged"):
            tiled = stone + "_tiled"
            base_dir = f"optifine/ctm/{stone}"
            tiled_dir = f"synapheia/erydon/{tiled}"
            tiles = " ".join(f"textures/{base_dir}/{index}" for index in phases)
            finish = "aged" if stone.endswith("_aged") else "polished"
            tone = "dark" if material in DARK_GROUT else "light"
            matches = (" " + chr(92) + "\n  ").join(f"erydon:{tiled}_{form}" for form in FORMS)
            outputs[minecraft / tiled_dir / f"a_{tiled}_base.properties"] = (
                "method=repeat\nwidth=6\nheight=6\nsynapheiaRepeatSelection=staggered_random\n"
                f"synapheiaGrout={finish}_{tone}\n"
                "# Separate even and odd source phases to keep the two selection pools tonally balanced.\n"
                f"tiles={tiles}\nmatchBlocks={matches}\n"
            ).encode("ascii")
    outputs[atlas] = atlas_text.encode("utf-8")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    outputs = {}
    for material in MATERIALS:
        for stone in (material, material + "_aged"):
            prefix = stone + "_tiled"
            generate_models(outputs, prefix)
            for form in FORMS:
                path = f"{prefix}_{form}"
                outputs[RESOURCES / "data/erydon/loot_tables/blocks" / (path + ".json")] = generate_loot(path, form)
    generate_languages(outputs)
    generate_shader_mappings(outputs)
    generate_ctm(outputs)

    changes = [path for path, content in outputs.items() if not path.is_file() or path.read_bytes() != content]
    if not args.check:
        for path in changes:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(outputs[path])
    print(f"{len(outputs)} Tiled shape resources, {len(changes)} {'out of date' if args.check else 'updated'}")
    return int(args.check and bool(changes))


if __name__ == "__main__":
    raise SystemExit(main())
