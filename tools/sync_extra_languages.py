#!/usr/bin/env python3
"""Maintain the French/Japanese catalogue; reject missing prose and unknown names.

Run after an existing family generator, then use --check in validation. Material
and product names remain unchanged. The two locale JSON files own hand-authored
UI text; this tool only regenerates regular block names and checks every locale
against English, including Java format arguments and Minecraft formatting codes.
"""

import argparse
import collections
import json
import re
import unicodedata
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
LANG = ROOT / "src/main/resources/assets/erydon/lang"
MATERIALS = "Aganite Aterzon Borealis Brectite Calacattum Chalstrom Chrysonyx Etruscus Gelastrum Glacium Hesperion Imperium Kelastrion Kylorion Latmion Laurentium Mielonyx Nerium Noxoplis Porphyros Portorium Psamatheon Rosinium Sanguenite Selenephos Solistra Striatus".split()
# English suffix: French noun phrase, Japanese noun phrase, French gender.
FORMS = {
    "Ektabron": ("Ektabron", "Ektabron", "m"),
    "Georgian Grand Coping": ("Grande couvertine géorgienne", "ジョージアン様式の大型笠石", "f"),
    "Georgian Coping": ("Couvertine géorgienne", "ジョージアン様式の笠石", "f"),
    "French Georgian Window": ("Fenêtre géorgienne à la française", "ジョージアン様式の両開き窓", "f"),
    "Gothic Window": ("Fenêtre gothique", "ゴシック様式の窓", "f"),
    "Gothic Ornate Surround": ("Encadrement gothique orné", "装飾ゴシック様式の囲み枠", "m"),
    "Large Circular Column": ("Grande colonne circulaire", "大型の円柱", "f"),
    "Large Spiral Stairs": ("Grand escalier en colimaçon", "大型のらせん階段", "m"),
    "Broad Shallow Vertical Slope": ("Pente verticale douce large", "幅広の緩い垂直斜面", "f"),
    "Narrow Shallow Vertical Slope": ("Pente verticale douce étroite", "幅狭の緩い垂直斜面", "f"),
    "Shallow Stairs (Bottom)": ("Escalier doux (partie inférieure)", "緩い階段（下側）", "m"),
    "Shallow Stairs (Top)": ("Escalier doux (partie supérieure)", "緩い階段（上側）", "m"),
    "Lower Shallow Slope": ("Pente douce inférieure", "緩い斜面（下側）", "f"),
    "Upper Shallow Slope": ("Pente douce supérieure", "緩い斜面（上側）", "f"),
    "Lower Steep Slope": ("Pente raide inférieure", "急斜面（下側）", "f"),
    "Upper Steep Slope": ("Pente raide supérieure", "急斜面（上側）", "f"),
    "Vertical Diagonal": ("Diagonale verticale", "垂直斜め形状", "f"),
    "Vertical Slope Layer": ("Couche de pente verticale", "垂直斜面レイヤー", "f"),
    "Vertical Slope": ("Pente verticale", "垂直斜面", "f"),
    "Multiface Layer": ("Couche multiface", "多面レイヤー", "f"),
    "Vertical Layer": ("Couche verticale", "垂直レイヤー", "f"),
    "Horizontal Slice": ("Tranche horizontale", "水平スライス", "f"),
    "Vertical Slice": ("Tranche verticale", "垂直スライス", "f"),
    "Coffered Ceiling": ("Plafond à caissons", "格天井", "m"),
    "Circular Pilaster": ("Pilastre semi-circulaire", "半円形の付け柱", "m"),
    "Circular Column": ("Colonne circulaire", "円柱", "f"),
    "Square Column": ("Colonne carrée", "角柱", "f"),
    "Circular Chimney": ("Cheminée circulaire", "円形の煙突", "f"),
    "Arch Window": ("Fenêtre cintrée", "アーチ窓", "f"),
    "Arch Layer": ("Couche d’arc", "アーチレイヤー", "m"),  # The style modifies the arc.
    "Modern Light": ("Lampe moderne", "モダンな照明", "f"),
    "Wall Light": ("Applique murale", "壁付け照明", "f"),
    "Pendant Light": ("Suspension", "ペンダント照明", "f"),
    "Oil Burner": ("Lampe à huile", "オイルバーナー", "f"),
    "Surface Cover": ("Revêtement de surface", "表面カバー", "m"),
    "Framed Glazing": ("Vitrage encadré", "枠付きガラス", "m"),
    "Block": ("Bloc", "ブロック", "m"),
    "Slab": ("Dalle", "ハーフブロック", "f"),
    "Stairs": ("Escalier", "階段", "m"),
    "Window": ("Fenêtre", "窓", "f"),
    "Wall": ("Muret", "塀", "m"),
    "Layer": ("Couche", "レイヤー", "f"),
    "Slope": ("Pente", "斜面", "f"),
    "Post": ("Poteau", "支柱", "m"),
    "Arch": ("Arc", "アーチ", "m"),
    "Cornice": ("Corniche", "コーニス", "f"),
    "Surround": ("Encadrement", "囲み枠", "m"),
    "Column": ("Colonne", "柱", "f"),
    "Alcove": ("Alcôve", "アルコーブ", "f"),
    "Pane": ("Vitre", "板ガラス", "f"),
    "Inlay": ("Incrustation", "象嵌", "f"),
    "Brazier": ("Brasero", "火鉢", "m"),
}
STYLES = {
    "Romanesque": (("roman", "romane"), "ロマネスク様式の"),
    "Georgian": (("géorgien", "géorgienne"), "ジョージアン様式の"),
    "Byzantine": (("byzantin", "byzantine"), "ビザンティン様式の"),
    "Modern": (("moderne", "moderne"), "モダンな"),
    "Gothic": (("gothique", "gothique"), "ゴシック様式の"),
}
FINISHES = {
    "Aged": (("vieilli", "vieillie"), "風化した"),
    "Hewn": (("taillé", "taillée"), "粗く削った"),
    "Rock": (("rocheux", "rocheuse"), "岩肌の"),
    "Rusticated": (("à bossage", "à bossage"), "ルスティカ仕上げの"),
    "Ashlar": (("en pierre de taille", "en pierre de taille"), "切石積みの"),
    "Tiled": (("carrelé", "carrelée"), "タイル張りの"),
    # Coping's base finish is supplied by the runtime label pack.
    "Polished": (("", ""), ""),
    "Diaphanes": (("Diaphanes", "Diaphanes"), "Diaphanesの"),
}
PATTERNS = {
    "Bronze Herringbone": ("à chevrons incrustés de bronze", "ブロンズ象嵌のヘリンボーン模様の"),
    "Herringbone Bronze": ("à chevrons incrustés de bronze", "ブロンズ象嵌のヘリンボーン模様の"),
    "Herringbone Grout": ("à chevrons avec joints", "目地付きヘリンボーン模様の"),
    "Bronze Weave": ("à motif tressé incrusté de bronze", "ブロンズ象嵌の編み模様の"),
    "Weave Bronze": ("à motif tressé incrusté de bronze", "ブロンズ象嵌の編み模様の"),
    "Weave Grout": ("à motif tressé avec joints", "目地付きの編み模様の"),
}
for metal, fr, ja in (("Bronze", "bronze", "ブロンズ"), ("Silver", "argent", "銀")):
    for motif, fr_motif, ja_motif in (("Guilloche", "guillochis", "ギヨシェ模様"),
            ("Quatrefoil", "quadrilobes", "四つ葉模様"), ("Rosette", "rosaces", "ロゼット模様"),
            ("Trim", "bordure", "縁取り")):
        PATTERNS[f"{metal} {motif}"] = (f"à {fr_motif} en {fr}", f"{ja}の{ja_motif}の")


def block_name(source, locale):
    """Translate controlled catalogue phrases, never arbitrary prose."""
    rest = source
    stones = [word for word in rest.split() if word in MATERIALS]
    rest = " ".join(word for word in rest.split() if word not in MATERIALS and word != "and")
    for suffix in sorted(FORMS, key=len, reverse=True):
        if rest == suffix or rest.endswith(" " + suffix):
            rest = rest[:-len(suffix)].strip()
            fr, ja, gender = FORMS[suffix]
            break
    else:
        raise ValueError(f"Unknown catalogue form: {source}")
    feminine = gender == "f"
    for style, (french, japanese) in STYLES.items():
        if rest.endswith(style):
            rest = rest[:-len(style)].strip()
            fr += " " + french[feminine]
            ja = japanese + ja
            break
    color = ""
    for english, french, japanese in (("White", ("blanc", "blanche"), "白い"),
                                      ("Black", ("noir", "noire"), "黒い")):
        if rest.startswith(english):
            rest = rest[len(english):].strip()
            color = french[feminine]
            ja = japanese + ja
            break
    modifiers = []
    for word, (french, japanese) in FINISHES.items():
        if word in rest.split():
            rest = " ".join(part for part in rest.split() if part != word)
            if french[feminine]: modifiers.append(french[feminine])
            ja = japanese + ja
    fr += (" " + " ".join(modifiers) if modifiers else "")
    if color: fr += " " + color
    if stones:
        fr += " en " + " et ".join(stones)
        ja = "と".join(stones) + "の" + ja
    if rest in PATTERNS:
        french, japanese = PATTERNS[rest]
        fr += " " + french
        # Put pattern next to the shape while preserving the material prefix.
        if stones: ja = "と".join(stones) + "の" + japanese + ja.split("の", 1)[1]
        else: ja = japanese + ja
        rest = ""
    elif "Glazing" in rest:
        framed = "Framed" in rest
        finish = rest.replace("Framed", "").replace("Glazing", "").strip()
        glass = {"Bronze": ("bronzé", "ブロンズ色の"), "Silver": ("argenté", "銀色の"),
                 "Crystal": ("cristallin", "クリスタル"), "Tinted": ("teinté", "色付き")}
        french, japanese = glass[finish]
        fr += " en verre " + french + (" encadré" if framed else "")
        prefix = ("枠付き" if framed else "") + japanese
        if suffix == "Pane": ja = prefix + "板ガラス"
        elif suffix == "Block": ja = prefix + "ガラスブロック"
        elif suffix == "Vertical Diagonal": ja = prefix + "垂直斜めガラス"
        else: ja = prefix + "ガラスの" + ja
        rest = ""
    elif suffix == "Framed Glazing":
        french, japanese = {"Bronze": ("bronzé", "ブロンズ色の"), "Silver": ("argenté", "銀色の"),
                            "Crystal": ("cristallin", "クリスタル"), "Tinted": ("teinté", "色付き")}[rest]
        fr = "Vitrage " + french + " encadré"
        ja = "枠付き" + japanese + "ガラス"
        rest = ""
    elif rest in ("Bronze", "Silver"):
        fr += " en " + {"Bronze": "bronze", "Silver": "argent"}[rest]
        ja = {"Bronze": "ブロンズ", "Silver": "銀"}[rest] + "の" + ja
        rest = ""
    if rest: raise ValueError(f"Unknown catalogue modifiers: {source}: {rest}")
    return fr if locale == "fr_fr" else ja


def read(path):
    def no_duplicates(pairs):
        result = {}
        for key, value in pairs:
            if key in result: raise ValueError(f"Duplicate key in {path}: {key}")
            if not isinstance(value, str) or not value: raise ValueError(f"Empty/non-string value in {path}: {key}")
            result[key] = value
        return result
    raw = path.read_bytes()
    if raw.startswith(b"\xef\xbb\xbf"): raise ValueError(f"UTF-8 BOM in {path}")
    return json.loads(raw.decode("utf-8"), object_pairs_hook=no_duplicates)


FORMAT = re.compile(r"%(?:\d+\$)?[-#+0,(]*\d*(?:\.\d+)?[sdbBoxXfFeEgGaAhHcC%]|§.")


def audit(reference, data, path):
    missing, extra = reference.keys() - data.keys(), data.keys() - reference.keys()
    if missing or extra: raise ValueError(f"{path}: missing={sorted(missing)}, extra={sorted(extra)}")
    for key, original in reference.items():
        value = data[key]
        if "\ufffd" in value: raise ValueError(f"{path}: replacement character: {key}")
        if Path(path).stem == "ja_jp":
            if unicodedata.normalize("NFC", value) != value:
                raise ValueError(f"{path}: non-normalized Japanese text: {key}")
            for character in value:
                if character != "\n" and unicodedata.category(character).startswith("C"):
                    raise ValueError(f"{path}: hidden or unsupported Japanese character U+{ord(character):04X}: {key}")
        if collections.Counter(FORMAT.findall(original)) != collections.Counter(FORMAT.findall(value)):
            raise ValueError(f"{path}: format arguments changed: {key}")
        if original.count("\n") != value.count("\n"):
            raise ValueError(f"{path}: newline count changed: {key}")


def main():
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--check", action="store_true")
    args = parser.parse_args()
    reference = read(LANG / "en_us.json")
    for locale in ("fr_fr", "ja_jp"):
        path = LANG / (locale + ".json")
        authored = read(path)
        missing_prose = [key for key in reference if not key.startswith("block.erydon.") and key not in authored]
        if missing_prose: raise ValueError(f"Translate new UI entries in {path}: {missing_prose}")
        expected = {key: block_name(value, locale) if key.startswith("block.erydon.") else authored[key]
                    for key, value in reference.items()}
        audit(reference, expected, path)
        if args.check:
            audit(reference, authored, path)
            if authored != expected: raise ValueError(f"Stale catalogue names: {path}; run this tool without --check")
        else:
            path.write_text(json.dumps(expected, ensure_ascii=False, indent=2) + "\n", encoding="utf-8", newline="\n")
    for path in sorted(LANG.glob("*.json")):
        data = read(path)
        audit(reference, data, path)
        print(f"{path.name}: {len(data)} entries; keys, format arguments and line breaks match English")


if __name__ == "__main__":
    main()
