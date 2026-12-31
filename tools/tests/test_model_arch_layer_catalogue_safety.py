"""Cross-check arch layer resources against their full-depth counterparts."""

import json
import sys
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import generate_arch_layers as layers


def load(folder, name):
    return json.loads((folder / (name + ".json")).read_bytes())


class ArchLayerCatalogueTests(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        cls.ids = layers.family()

    def test_generator_matches_each_registered_form(self):
        self.assertEqual(27 * 6 * 4, len(self.ids))
        for folder in (layers.STATES, layers.ITEMS, layers.LOOT):
            self.assertEqual(set(self.ids.values()), {p.stem for p in folder.glob("*_arch_layer_*.json")})
        for path, expected in layers.generated(self.ids):
            self.assertEqual(path.read_bytes(), expected, str(path))

    def test_placed_and_inventory_models_reuse_the_same_material(self):
        for source, target in self.ids.items():
            state = load(layers.STATES, target)
            self.assertEqual(load(layers.STATES, source), state)
            model = state["multipart"][0]["apply"]["model"].removeprefix("erydon:")
            wrapper = load(layers.ASSETS / "models", model)
            self.assertEqual("erydon:item/" + source, load(layers.ITEMS, target)["parent"])
            item = load(layers.ITEMS, source)
            self.assertEqual(wrapper["textures"]["particle"], item["textures"]["stone"], source)

    def test_mining_returns_one_item_per_layer(self):
        for target in self.ids.values():
            identifier = "erydon:" + target
            pool, = load(layers.LOOT, target)["pools"]
            self.assertEqual(1, pool["rolls"])
            entry, = pool["entries"]
            self.assertEqual(identifier, entry["name"])
            counts = {1: 1}
            for function in entry["functions"]:
                self.assertEqual("minecraft:set_count", function["function"])
                condition, = function["conditions"]
                self.assertEqual("minecraft:block_state_property", condition["condition"])
                self.assertEqual(identifier, condition["block"])
                counts[int(condition["properties"]["layers"])] = function["count"]
            self.assertEqual({n: n for n in range(1, 9)}, counts)

    def test_search_tags_and_localised_names(self):
        for kind in ("blocks", "items"):
            tags = layers.RES / "data/erydon/tags" / kind
            for category in ("arch", "layer", "vertical"):
                self.assertIn("#erydon:arch_layer", load(tags, category)["values"])
            for style in layers.STYLES:
                tag = "arch_layer_" + style
                expected = {"erydon:" + target for target in self.ids.values() if target.endswith("_" + style)}
                self.assertEqual(expected, set(load(tags, tag)["values"]))
                for parent in ("arch_layer", style):
                    self.assertIn("#erydon:" + tag, load(tags, parent)["values"])
        for locale in layers.TEXT:
            data = load(layers.ASSETS / "lang", locale)
            names = {data["block.erydon." + target] for target in self.ids.values()}
            self.assertEqual(len(self.ids), len(names), locale)
            self.assertTrue(data["search.erydon.arch_layer"])
            self.assertIn("1/8", data["tooltip.erydon.family.arch_layer.2"])


if __name__ == "__main__":
    unittest.main()
