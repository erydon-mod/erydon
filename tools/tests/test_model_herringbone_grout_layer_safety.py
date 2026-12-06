import json
import unittest
from functools import lru_cache
from pathlib import Path


ASSETS = Path(__file__).resolve().parents[2] / "src/main/resources/assets/erydon"


@lru_cache(None)
def read_model(name):
    return json.loads((ASSETS / "models" / (name.removeprefix("erydon:") + ".json")).read_bytes())


class HerringboneGroutLayerTest(unittest.TestCase):
    def test_mounted_grout_matches_layer_height_texture_and_culling(self):
        states = sorted((ASSETS / "blockstates").glob("*_herringbone_grout_layer.json"))
        self.assertGreaterEqual(len(states), 27)
        for path in states:
            variants = json.loads(path.read_bytes())["variants"]
            self.assertEqual(len(variants), 32)
            sprite = "erydon:block/" + path.stem.removesuffix("_layer") + "_block"
            for layers in range(1, 9):
                height = layers * 2
                for top in ("false", "true"):
                    key = f"layers={layers},waterlogged=false,top={top}"
                    with self.subTest(block=path.stem, layers=layers, top=top):
                        dry = variants[key]
                        self.assertEqual(dry, variants[key.replace("waterlogged=false", "waterlogged=true")])
                        self.assertEqual(set(dry), {"model"})  # No blockstate rotation or UV lock.
                        child = read_model(dry["model"])
                        self.assertEqual(child["textures"]["all"], sprite)
                        self.assertEqual(child["textures"]["particle"], sprite)
                        template = read_model(child["parent"])
                        self.assertEqual(template["textures"]["texture"], "#all")

                        if height == 16 or top == "false":
                            vanilla = "snow_block" if height == 16 else f"snow_height{height}"
                            self.assertEqual(template["parent"], "minecraft:block/" + vanilla)
                            self.assertNotIn("elements", template)
                            continue

                        element, = template["elements"]
                        self.assertEqual(element["from"], [0, 16 - height, 0])
                        self.assertEqual(element["to"], [16, 16, 16])
                        self.assertEqual(template["parent"], "minecraft:block/thin_block")
                        faces = {face: {"texture": "#texture", "cullface": face}
                                 for face in ("up", "north", "south", "east", "west")}
                        faces["down"] = {"texture": "#texture"}
                        self.assertEqual(element["faces"], faces)  # Implicit UVs follow world height.
                        bronze = read_model(dry["model"].replace("_grout_", "_bronze_"))
                        self.assertEqual(template["elements"], bronze["elements"])
