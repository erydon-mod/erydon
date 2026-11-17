"""Functional drip coverage across the placed catalogue, including thin/internal blocks."""

import unittest

from tools.sync_catalogue_tags import RES, TAGS, impermeable_blocks, read


class ImpermeableTagsTest(unittest.TestCase):
    def test_rock_is_the_only_permeable_finish_for_every_placed_block(self):
        placed = {path.stem for path in (RES / "assets/erydon/blockstates").glob("*.json")}
        tag = read(TAGS / "blocks/internal/impermeable.json")
        actual = {value.removeprefix("erydon:") for value in tag["values"]}
        expected = impermeable_blocks(placed)
        self.assertFalse(tag["replace"])
        self.assertEqual(expected, actual)
        self.assertEqual(len(actual), len(tag["values"]), "No duplicate tag members")
        rock = placed - actual
        self.assertTrue(rock, "The real Rock catalogue must exercise the negative case")
        self.assertTrue(all("rock" in block.split("_") for block in rock))
        self.assertFalse(any("rock" in block.split("_") for block in actual))

    def test_partial_glazing_covers_and_internal_carriers_are_included(self):
        tag = set(read(TAGS / "blocks/internal/impermeable.json")["values"])
        for block in ("aganite_block", "aganite_aged_block", "aganite_ashlar_slab",
                      "aganite_layer", "aganite_layer_multiface", "aganite_slice_horizontal",
                      "aganite_slice_vertical", "glazing_tinted_block", "glazing_tinted_layer_vertical",
                      "cover_silver", "cover_bronze", "cornice_assembly", "light_pendant_halo"):
            with self.subTest(block=block):
                self.assertIn("erydon:" + block, tag)

    def test_vanilla_extension_is_additive_and_functional_tag_has_no_item_mirror(self):
        vanilla = read(RES / "data/minecraft/tags/blocks/impermeable.json")
        self.assertFalse(vanilla["replace"])
        self.assertIn("#erydon:internal/impermeable", vanilla["values"])
        self.assertFalse((TAGS / "items/internal/impermeable.json").exists())

    def test_classification_includes_future_forms_and_only_excludes_the_rock_token(self):
        inventory = {"aganite_rock_future_shape", "aganite_aged_future_shape",
                     "future_glazing_shape", "rocksalt_block", "cornice_assembly"}
        self.assertEqual(inventory - {"aganite_rock_future_shape"}, impermeable_blocks(inventory))


if __name__ == "__main__":
    unittest.main()
