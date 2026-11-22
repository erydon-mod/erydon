"""Player-visible language regressions and completeness of the five locales."""

import unittest

from tools.sync_extra_languages import LANG, audit, block_name, read


class TranslationsTest(unittest.TestCase):
    def test_all_languages_match_english_and_keep_unicode(self):
        english = read(LANG / "en_us.json")
        for locale in ("de_de", "es_es", "fr_fr", "ja_jp"):
            path = LANG / (locale + ".json")
            with self.subTest(locale=locale):
                audit(english, read(path), path)

    def test_french_nouns_agree_and_japanese_keeps_material_names(self):
        french = read(LANG / "fr_fr.json")
        japanese = read(LANG / "ja_jp.json")
        self.assertEqual("Bloc vieilli en Aganite", french["block.erydon.aganite_aged_block"])
        self.assertEqual("Dalle vieillie en Aganite", french["block.erydon.aganite_aged_slab"])
        self.assertEqual("Aganiteの風化したハーフブロック", japanese["block.erydon.aganite_aged_slab"])
        self.assertIn("Calacattum et Portorium", french["block.erydon.calacattum_portorium_weave_bronze_block"])
        self.assertIn("CalacattumとPortorium", japanese["block.erydon.calacattum_portorium_weave_bronze_block"])

    def test_architecture_and_metal_motif_are_distinct(self):
        for locale, byzantine, guilloche in (("fr_fr", "byzantine", "guillochis"),
                                             ("ja_jp", "ビザンティン", "ギヨシェ")):
            language = read(LANG / (locale + ".json"))
            self.assertIn(byzantine, language["block.erydon.aganite_cornice_byzantine"])
            self.assertIn(guilloche, language["block.erydon.aganite_guilloche_bronze_block"])
            self.assertNotEqual(language["block.erydon.aganite_surround_gothic_ornate"],
                                language["block.erydon.aganite_surround_modern"])

    def test_german_accents_and_spanish_tooltips_do_not_regress_to_english(self):
        german = read(LANG / "de_de.json")
        self.assertIn("Schräge", german["block.erydon.aganite_rusticated_slope"])
        self.assertIn("Mehrflächige", german["block.erydon.aganite_rusticated_layer_multiface"])
        self.assertIn("Säule", german["block.erydon.aganite_column_circular"])
        english = read(LANG / "en_us.json")
        spanish = read(LANG / "es_es.json")
        for key in ("tooltip.erydon.family.arch_romanesque.1", "tooltip.erydon.family.column_square.1",
                    "tooltip.erydon.family.ceiling_coffered.1"):
            self.assertNotEqual(english[key], spanish[key], key)

    def test_unknown_catalogue_word_requires_a_translation(self):
        with self.assertRaises(ValueError):
            block_name("Aganite Future Shape", "fr_fr")

    def test_japanese_rejects_invisible_controls_and_unnormalized_kana(self):
        for value in ("ガラス\u200b", "ガラス\u202e", "ガラス\x00", "カ\u3099ラス"):
            with self.subTest(value=value), self.assertRaises(ValueError):
                audit({"label": "Glass"}, {"label": value}, LANG / "ja_jp.json")
        audit({"label": "Glass\nBlock"}, {"label": "ガラス\nブロック"}, LANG / "ja_jp.json")

    def test_japanese_glazing_keeps_glass_and_orientation_uses_spatial_wording(self):
        japanese = read(LANG / "ja_jp.json")
        self.assertEqual("正面", japanese["option.erydon.column.orientation.straight"])
        self.assertEqual("ブロンズ色のガラスブロック", japanese["block.erydon.glazing_bronze_block"])
        self.assertEqual("色付きガラスの垂直レイヤー", japanese["block.erydon.glazing_tinted_layer_vertical"])
        self.assertEqual("枠付き色付きガラスの斜面", japanese["block.erydon.glazing_framed_tinted_slope"])
        self.assertEqual("枠付き色付き垂直斜めガラス", japanese["block.erydon.glazing_framed_tinted_vertical_diagonal"])


if __name__ == "__main__":
    unittest.main()
