"""Maintain Ektabron's lightweight models, drops, languages and isolated CTM rules.

Uses only the live circular-column resources as its material/finish catalogue.
No texture, existing model, resource pack or legacy identifier is replaced.
"""
from __future__ import annotations

import argparse
import json
import re
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
RES = ROOT / "src/main/resources"
ASSETS = RES / "assets/erydon"
CORE_LOCALES = ("en_us", "de_de", "es_es")
# Include the additional local catalogue languages when installed, without making
# this family depend on an unrelated language-tool rollout in a clean checkout.
LOCALES = CORE_LOCALES + tuple(locale for locale in ("fr_fr", "ja_jp")
                              if (ASSETS / f"lang/{locale}.json").is_file())

TEXT = {
    "en_us": (
        "Expandable circular plinth with carved grooves; diameter 1–8 metres.",
        "Place on top or underneath to add a whole layer. Existing construction stays untouched.",
        "Debug stick: right-click to enlarge; sneak-right-click to shrink.",
        "Lips stay at the bottom and top of the stack.",
        "Survival placement uses one piece per filled cell.",
        "Diameter: %s blocks",
        "Need %s Ektabron pieces for this layer.",
        "Load the whole Ektabron before resizing.",
        "expandable plinth expanding plinth circular plinth round base pedestal carved reeded fluted stackable resizable",
    ),
    "de_de": (
        "Erweiterbarer Rundsockel mit geschnitzten Rillen; Durchmesser 1–8 Meter.",
        "Oben oder unten platzieren, um eine ganze Ebene hinzuzufügen. Vorhandene Bauten bleiben unverändert.",
        "Debug-Stab: Rechtsklick zum Vergrößern; Schleichen und Rechtsklick zum Verkleinern.",
        "Die Ränder bleiben am unteren und oberen Ende des Stapels.",
        "Im Überlebensmodus wird ein Teil pro gefülltem Rasterfeld benötigt.",
        "Durchmesser: %s Blöcke",
        "Für diese Ebene werden %s Ektabron-Teile benötigt.",
        "Lade den gesamten Ektabron, bevor du seine Größe änderst.",
        "erweiterbarer Sockel vergrößerbarer Sockel Rundsockel runde Basis Podest geschnitzt gerillt kanneliert stapelbar größenverstellbar",
    ),
    "es_es": (
        "Plinto circular ampliable con estrías talladas; diámetro de 1–8 metros.",
        "Coloca encima o debajo para añadir una capa completa. Las construcciones existentes se conservan.",
        "Palo de depuración: clic derecho para ampliar; agacharse y clic derecho para reducir.",
        "Los rebordes permanecen en la parte inferior y superior de la pila.",
        "En Supervivencia se utiliza una pieza por cada celda rellenada.",
        "Diámetro: %s bloques",
        "Necesitas %s piezas de Ektabron para esta capa.",
        "Carga todo el Ektabron antes de cambiar su tamaño.",
        "plinto ampliable plinto expandible plinto circular base redonda pedestal tallado estriado acanalado apilable tamaño ajustable",
    ),
    "fr_fr": (
        "Socle circulaire extensible à cannelures sculptées ; diamètre de 1 à 8 mètres.",
        "Placez au-dessus ou en dessous pour ajouter une couche complète. Les constructions existantes sont conservées.",
        "Bâton de débogage : clic droit pour agrandir ; s'accroupir et clic droit pour réduire.",
        "Les rebords restent en bas et en haut de l'empilement.",
        "En Survie, une pièce est utilisée pour chaque case remplie.",
        "Diamètre : %s blocs",
        "Il faut %s pièces d'Ektabron pour cette couche.",
        "Chargez tout l'Ektabron avant de modifier sa taille.",
        "socle extensible socle agrandissable socle circulaire base ronde piédestal sculpté cannelé empilable redimensionnable",
    ),
    "ja_jp": (
        "彫り込まれた溝のある拡張可能な円形台座。直径は1～8メートルです。",
        "上か下に設置すると段全体を追加します。既存の建築物はそのまま残ります。",
        "デバッグ棒：右クリックで拡大、スニークしながら右クリックで縮小します。",
        "縁飾りは積み重ねた台座の最下部と最上部だけに付きます。",
        "サバイバルでは、埋めるマスごとに部品を1個使用します。",
        "直径：%sブロック",
        "この段にはEktabronが%s個必要です。",
        "サイズを変更する前にEktabron全体を読み込んでください。",
        "拡張可能 台座 円形台座 丸い土台 ペデスタル 彫刻 縦溝 カンネリュール 積み重ね サイズ変更",
    ),
}


def json_text(value: object) -> str:
    return json.dumps(value, ensure_ascii=False, indent=2) + "\n"


def material_sources() -> list[str]:
    sources = sorted(path.stem for path in (ASSETS / "blockstates").glob("*_column_circular.json"))
    if len(sources) != 54:
        raise ValueError(f"Expected 54 circular stone/finish variants, found {len(sources)}")
    if any(not re.fullmatch(r"[a-z]+(?:_aged)?_column_circular", source) for source in sources):
        raise ValueError("Unexpected circular-column identifier; review Ektabron material routing")
    return sources


def resource_documents() -> dict[Path, str]:
    documents = {}
    for source in material_sources():
        finish = source.removesuffix("_column_circular")
        target = finish + "_ektabron"
        state = json.loads((ASSETS / f"blockstates/{source}.json").read_text(encoding="utf-8"))
        source_model = state["multipart"][0]["apply"]["model"].split(":", 1)[1]
        textures = json.loads((ASSETS / f"models/{source_model}.json").read_text(encoding="utf-8"))["textures"]
        stone = textures["particle"]
        documents[ASSETS / f"blockstates/{target}.json"] = json_text({
            "multipart": [{"apply": {"model": f"erydon:block/internal/wrapped/{target}"}}],
        })
        documents[ASSETS / f"models/block/internal/wrapped/{target}.json"] = json_text({
            "parent": "minecraft:block/block", "textures": {"stone": stone, "particle": stone}, "elements": [],
        })
        # The family renderer uses the same cached diameter-one carved geometry
        # for the inventory. No duplicate heavy JSON icon is needed.
        documents[ASSETS / f"models/item/{target}.json"] = json_text({
            "parent": f"erydon:block/internal/wrapped/{target}",
        })
        documents[RES / f"data/erydon/loot_tables/blocks/{target}.json"] = json_text({
            "type": "minecraft:block",
            "pools": [{"rolls": 1, "entries": [{"type": "minecraft:item", "name": f"erydon:{target}"}],
                       "conditions": [{"condition": "minecraft:survives_explosion"}]}],
        })
        # Unique native file survives an older pack replacing a_*_base.properties.
        # Tile identifiers still resolve to the active pack's authored material tiles.
        rule = (RES / f"assets/minecraft/synapheia/erydon/{finish}/a_{finish}_base.properties").read_text(encoding="utf-8-sig")
        properties = dict(re.findall(r"(?m)^([A-Za-z]+)=([^\r\n]*)", rule))
        if properties.get("method") != "repeat":
            raise ValueError(f"Ektabron needs an explicit repeat-material rule for {finish}")
        documents[RES / f"assets/minecraft/synapheia/erydon/{finish}/a_ektabron.properties"] = (
            "method=repeat\n"
            f"width={properties['width']}\nheight={properties['height']}\n"
            f"tiles={properties['tiles']}\nmatchBlocks=erydon:{target}\n"
            "faces=all\nconnect=block\ninnerSeams=true\npriority=10\n"
        )
    return documents


def language_entries(locale: str) -> dict[str, str]:
    if locale not in TEXT:
        raise ValueError(f"Unsupported Ektabron locale: {locale}")
    labels = (json.loads((ASSETS / f"lang/{locale}.json").read_text(encoding="utf-8"))
              if locale in CORE_LOCALES else {})
    entries = {}
    for source in material_sources():
        target = source.removesuffix("_column_circular") + "_ektabron"
        if locale in CORE_LOCALES:
            old_label = labels[f"block.erydon.{source}"]
            old_form = {"en_us": "Circular Column", "de_de": "Rund Säule", "es_es": "Circular Columna"}[locale]
            if old_form not in old_label:
                raise ValueError(f"Unexpected source display name: {old_label}")
            label = old_label.replace(old_form, "Ektabron")
        else:
            # This proper-name family has only one modifier. Keep it standalone
            # while matching the optional full catalogue translator exactly.
            material = source.split("_", 1)[0].capitalize()
            aged = "_aged_" in source
            label = (("Ektabron" + (" vieilli" if aged else "") + " en " + material)
                     if locale == "fr_fr"
                     else material + "の" + ("風化した" if aged else "") + "Ektabron")
        entries[f"block.erydon.{target}"] = label
    keys = [f"tooltip.erydon.family.ektabron.{index}" for index in range(1, 6)] + [
        "message.erydon.ektabron.diameter", "message.erydon.ektabron.items",
        "message.erydon.ektabron.unloaded", "search.erydon.ektabron",
    ]
    entries.update(zip(keys, TEXT[locale], strict=True))
    return entries


def update_language(path: Path, expected: dict[str, str], check: bool) -> bool:
    raw = path.read_bytes().decode("utf-8")
    current = json.loads(raw)
    missing = {key: value for key, value in expected.items() if current.get(key) != value}
    if not missing:
        return False
    if not check:
        # Change only our entries. In particular, preserve concurrent hand-authored
        # locale work and established ordering, whitespace and newline conventions.
        lines = raw.splitlines(keepends=True)
        for key, value in missing.items():
            encoded = json.dumps(value, ensure_ascii=False)
            for index, line in enumerate(lines):
                match = re.match(r'^[ \t]*"' + re.escape(key)
                                 + r'":[ \t]*("(?:\\.|[^"\\])*")', line)
                if match:
                    lines[index] = line[:match.start(1)] + encoded + line[match.end(1):]
                    break
            else:
                closing = next(index for index in range(len(lines)-1, -1, -1) if lines[index].strip() == "}")
                previous = closing - 1
                previous_body = lines[previous].rstrip("\r\n")
                previous_ending = lines[previous][len(previous_body):]
                if previous_body.strip() != "{" and not previous_body.rstrip().endswith(","):
                    lines[previous] = previous_body + "," + ("\n" if previous_ending else "")
                lines.insert(closing, f'    "{key}": {encoded}\n')
        result = "".join(lines)
        json.loads(result)
        path.write_bytes(result.encode("utf-8"))
    return True


def generate(check: bool = False) -> int:
    changed = []
    for path, content in resource_documents().items():
        if path.exists() and path.read_text(encoding="utf-8") == content:
            continue
        changed.append(path.relative_to(ROOT).as_posix())
        if not check:
            path.parent.mkdir(parents=True, exist_ok=True)
            path.write_bytes(content.encode("utf-8"))
    for locale in LOCALES:
        path = ASSETS / f"lang/{locale}.json"
        if update_language(path, language_entries(locale), check):
            changed.append(path.relative_to(ROOT).as_posix())
    print(json.dumps({"variants": len(material_sources()), "changed": changed, "check": check}))
    return 1 if check and changed else 0


if __name__ == "__main__":
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    raise SystemExit(generate(parser.parse_args().check))
