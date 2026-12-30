"""Cross-resource coverage for the complete Ektabron stone/aged catalogue."""
from __future__ import annotations

import json
import re
import tempfile
import unittest
from pathlib import Path
from zipfile import ZipFile

from tools.generate_ektabron import ASSETS, LOCALES, RES, ROOT, language_entries, material_sources, resource_documents, update_language


def read(path: Path):
    return json.loads(path.read_text(encoding="utf-8"))


def rule_properties(raw: bytes) -> dict[str, str]:
    if raw.startswith(b"\xef\xbb\xbf"):
        raise AssertionError("Java Properties cannot parse a BOM-prefixed method key")
    return dict(re.findall(r"(?m)^([A-Za-z]+)=([^\r\n]*)", raw.decode("utf-8")))


class EktabronResourcesTest(unittest.TestCase):
    def test_locale_edits_preserve_unrelated_bytes_and_mixed_line_endings(self):
        original = b'{\r\n    "unrelated": "Keep this",\n    "own": "old"\r\n}\n'
        expected = b'{\r\n    "unrelated": "Keep this",\n    "own": "new",\n    "added": "value"\n}\n'
        with tempfile.TemporaryDirectory() as directory:
            path = Path(directory) / "language.json"
            path.write_bytes(original)
            self.assertTrue(update_language(path, {"own": "new", "added": "value"}, check=True))
            self.assertEqual(original, path.read_bytes())
            self.assertTrue(update_language(path, {"own": "new", "added": "value"}, check=False))
            self.assertEqual(expected, path.read_bytes())
            self.assertFalse(update_language(path, {"own": "new", "added": "value"}, check=False))
            self.assertEqual(expected, path.read_bytes())

    def test_optional_catalogue_names_do_not_depend_on_an_external_translation_tool(self):
        self.assertEqual("Ektabron vieilli en Aganite",
                         language_entries("fr_fr")["block.erydon.aganite_aged_ektabron"])
        self.assertEqual("Aganiteの風化したEktabron",
                         language_entries("ja_jp")["block.erydon.aganite_aged_ektabron"])

    def test_every_stone_and_aged_finish_has_its_own_complete_resource_chain(self):
        sources = material_sources()
        self.assertEqual(54, len(sources))
        self.assertEqual(27, sum("_aged_" in source for source in sources))
        for source in sources:
            target = source.removesuffix("_column_circular") + "_ektabron"
            with self.subTest(block=target):
                self.assertNotRegex(target, r"_ektabron_aged$")
                state = read(ASSETS / f"blockstates/{target}.json")
                model_id = state["multipart"][0]["apply"]["model"]
                self.assertEqual(f"erydon:block/internal/wrapped/{target}", model_id)
                wrapper = read(ASSETS / f"models/{model_id.split(':', 1)[1]}.json")
                self.assertEqual([], wrapper["elements"])
                self.assertEqual(wrapper["textures"]["particle"], wrapper["textures"]["stone"])
                namespace, texture = wrapper["textures"]["stone"].split(":", 1)
                self.assertTrue((RES / f"assets/{namespace}/textures/{texture}.png").is_file())
                self.assertEqual(model_id, read(ASSETS / f"models/item/{target}.json")["parent"])
                loot = read(RES / f"data/erydon/loot_tables/blocks/{target}.json")
                self.assertEqual(f"erydon:{target}", loot["pools"][0]["entries"][0]["name"])
                self.assertEqual("minecraft:survives_explosion", loot["pools"][0]["conditions"][0]["condition"])

    def test_native_rules_are_isolated_and_keep_every_material_tile_available(self):
        for source in material_sources():
            finish = source.removesuffix("_column_circular")
            path = RES / f"assets/minecraft/synapheia/erydon/{finish}/a_ektabron.properties"
            with self.subTest(rule=finish):
                rule = rule_properties(path.read_bytes())
                self.assertEqual("repeat", rule["method"])
                self.assertEqual(f"erydon:{finish}_ektabron", rule["matchBlocks"])
                self.assertEqual("all", rule["faces"])
                tiles = rule["tiles"].split()
                self.assertEqual(int(rule["width"]) * int(rule["height"]), len(tiles))
                for tile in tiles:
                    self.assertTrue((RES / f"assets/minecraft/{tile}.png").is_file(), tile)

    def test_every_locale_includes_the_name_controls_cost_and_search_vocabulary(self):
        for locale in LOCALES:
            language = read(ASSETS / f"lang/{locale}.json")
            for key, expected in language_entries(locale).items():
                with self.subTest(locale=locale, key=key):
                    self.assertEqual(expected, language[key])
            for key in ("message.erydon.ektabron.diameter", "message.erydon.ektabron.items"):
                self.assertEqual(1, language[key].count("%s"))
            self.assertIn("Ektabron", language["block.erydon.aganite_ektabron"])

    def test_player_tags_include_each_variant_without_classifying_it_as_a_full_cube(self):
        for kind in ("blocks", "items"):
            root = RES / f"data/erydon/tags/{kind}"
            variants = set(read(root / "ektabron.json")["values"])
            self.assertEqual(54, len(variants))
            for source in material_sources():
                finish = source.removesuffix("_column_circular")
                target = finish + "_ektabron"
                value = "erydon:" + target
                material = target.split("_", 1)[0]
                with self.subTest(kind=kind, block=target):
                    self.assertIn(value, variants)
                    self.assertIn(value, read(root / f"{material}.json")["values"])
                    self.assertIn(value, read(root / "erydon_blocks.json")["values"])
                    self.assertNotIn(value, read(root / "block.json")["values"])
                    self.assertIn(value, read(root / ("aged.json" if "_aged_" in target else "polished.json"))["values"])
            for name in ("plinth", "pedestal", "expandable", "reeded", "fluted", "round"):
                data = read(root / f"{name}.json")
                self.assertTrue("#erydon:ektabron" in data["values"] or variants.issubset(data["values"]))

    def test_generated_resources_match_the_live_catalogue(self):
        for path, expected in resource_documents().items():
            with self.subTest(path=path.relative_to(ROOT)):
                self.assertEqual(expected, path.read_text(encoding="utf-8"))

    def test_active_official_collection_pack_retains_the_isolated_native_rules_and_tiles(self):
        options = ROOT / "run-dev/options.txt"
        if not options.is_file():
            self.skipTest("No local enabled Collection pack; native source coverage is still mandatory")
        line = next((line for line in options.read_text(encoding="utf-8").splitlines()
                     if line.startswith("resourcePacks:")), "resourcePacks:[]")
        enabled = json.loads(line.split(":", 1)[1])
        checked = 0
        for entry in enabled:
            if not entry.startswith("file/"):
                continue
            pack = ROOT / "run-dev/resourcepacks" / entry.removeprefix("file/")
            if not pack.is_file() or pack.suffix.lower() != ".zip":
                continue
            with ZipFile(pack) as archive:
                marker_path = "assets/erydon/erydon_collection_pack.json"
                if marker_path not in archive.namelist():
                    continue
                marker = json.loads(archive.read(marker_path))
                self.assertEqual(2, marker["family_asset_generation"])
                self.assertEqual(3, marker["family_compatibility_generation"])
                names = set(archive.namelist())
                for source in material_sources():
                    finish = source.removesuffix("_column_circular")
                    rule_path = f"assets/minecraft/synapheia/erydon/{finish}/a_ektabron.properties"
                    native = (RES / rule_path).read_bytes()
                    rule = rule_properties(archive.read(rule_path) if rule_path in names else native)
                    self.assertIn("erydon:" + finish + "_ektabron", rule["matchBlocks"].split())
                    for tile in rule["tiles"].split():
                        self.assertIn("assets/minecraft/" + tile + ".png", names)
                checked += 1
        if not checked:
            self.skipTest("No enabled official Collection ZIP; native source coverage remains mandatory")


if __name__ == "__main__":
    unittest.main()
