"""Exercise generation at the output boundary, regardless of helper names."""
import copy
import json
from pathlib import Path
import sys
import tempfile
import unittest

TOOLS = Path(__file__).resolve().parents[1]
sys.path.insert(0, str(TOOLS))
import authoring_surfaces as policy
import generate_georgian_alcove as alcove
import generate_georgian_arch as georgian
import generate_gothic_arch as gothic
import generate_romanesque_arch as roman
import model_z_fighting_safety as audit


class AuthoringSurfacesTest(unittest.TestCase):
    def test_direct_import_and_bake_helpers_refuse_legacy_displacement(self):
        element = {"name": "old", "from": [0, 0, 0], "to": [16, 16, 16],
                   "faces": {"south": {"texture": "#stone", "erydon_normal_offset": .01}}}
        before = copy.deepcopy(element)
        for transform in (roman.baked, alcove.baked_element):
            with self.assertRaisesRegex(ValueError, "cannot copy or bake"):
                transform(element, lambda p: p)
        with self.assertRaisesRegex(ValueError, "cannot copy or bake"):
            roman.translated(element, [0, 0, 16])
        self.assertEqual(element, before)

    def test_unconverted_families_fail_before_opening_a_source_or_target(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            for generator in (georgian, roman, alcove):
                with self.subTest(generator=generator.__name__):
                    with self.assertRaisesRegex(ValueError, r"frozen.*_icon.json elements.*No files written"):
                        generator.generate(root)
                    self.assertEqual([], list(root.iterdir()))

    def test_reported_icon_blockers_are_actual_positive_area_conflicts(self):
        for family, generator in (("arch_georgian", georgian), ("arch_romanesque", roman),
                                  ("alcove_georgian", alcove)):
            # Only a detached test fixture models the old, unseparated icon.
            path = generator.ROOT / generator.RAW / (family + "_icon.json")
            document = json.loads(path.read_bytes())
            for element in document["elements"]:
                for fields in element["faces"].values():
                    fields.pop("erydon_normal_offset", None)
            report = audit.scan_model_document(document, relative_path=path.name, source_sha256="",
                                               raw_authoring=True, enable_raw_transforms=True)
            pairs = {" and ".join(f"elements[{f[key]['element']}].{f[key]['face']}" for key in ("a", "b"))
                     for f in report["findings"] if f["orientation"] == "same"
                     and f["plane_quality"] == "exact" and f["overlap_area"] > 0}
            self.assertIn(policy.CONFLICT[family], pairs, family)

    def test_gothic_binding_cannot_move_a_face_or_disguise_a_shift_as_metadata(self):
        with tempfile.TemporaryDirectory() as directory:
            raw = Path(directory) / "authoring_models"
            raw.mkdir()
            path = raw / "test.json"
            source = {"elements": [{"from": [0, 2.25, 0], "to": [16, 8, 4],
                                     "faces": {"south": {"texture": "#stone"}}}]}
            saved = json.dumps(source).encode()
            path.write_bytes(saved)

            def preflight(candidate):
                policy.require_binding_only({path: json.dumps(candidate).encode()}, raw)

            candidate = copy.deepcopy(source)
            candidate["elements"][0]["faces"]["south"]["uv"] = [0, 0, 16, 8]
            preflight(candidate)
            for field in ("erydon_normal_offset", "other_depth_field", "erydon_vertices", "cullface"):
                with self.subTest(field=field), self.assertRaises(ValueError):
                    candidate = copy.deepcopy(source)
                    candidate["elements"][0]["faces"]["south"][field] = .0002
                    preflight(candidate)
            candidate = copy.deepcopy(source)
            candidate["elements"][0]["from"][2] += .0002
            with self.assertRaisesRegex(ValueError, "changed the authored geometry"):
                preflight(candidate)
            self.assertEqual(saved, path.read_bytes())
            with self.assertRaisesRegex(ValueError, "replace the shared geometry"):
                policy.require_binding_only({raw.parent / "models/icon.json": saved}, raw)

    def test_existing_gothic_ownership_conflict_blocks_even_a_uv_rewrite(self):
        with tempfile.TemporaryDirectory() as directory:
            raw = Path(directory) / "authoring_models"
            raw.mkdir()
            path = raw / "alcove_gothic_triple_top_left.json"
            saved = (TOOLS.parent / policy.RAW / "block/alcove" / path.name).read_bytes()
            path.write_bytes(saved)
            with self.assertRaisesRegex(ValueError, r"overlap.*triple_side_left\[7\]\.west.*triple_top_left\[42\]\.west"):
                policy.require_binding_only({path: saved + b"\n"}, raw)
            self.assertEqual(saved, path.read_bytes())

    def test_manual_gothic_edit_cannot_silently_change_an_unresolved_join(self):
        with tempfile.TemporaryDirectory() as directory:
            raw = Path(directory) / "authoring_models"
            raw.mkdir()
            path = raw / "arch_gothic_corner_medium.json"
            model = json.loads((TOOLS.parent / policy.RAW / "block/arch/gothic" / path.name).read_bytes())
            model["elements"][10]["to"][1] += .001
            edited = json.dumps(model).encode()
            path.write_bytes(edited)
            with self.assertRaisesRegex(ValueError, "mirrored left and right"):
                policy.require_binding_only({path: edited}, raw)
            self.assertEqual(edited, path.read_bytes())

    def test_gothic_normalization_preserves_edits_to_the_filler_and_icon(self):
        raw = TOOLS.parent / policy.RAW / "block/arch/gothic"
        for suffix, index in (("corner_medium", 11), ("corner_small", 17), ("top_large", 5), ("icon", 9)):
            model = json.loads((raw / f"arch_gothic_{suffix}.json").read_bytes())
            # An author may change an intentional depth. A previous depth
            # correction table rejected this edit or silently reapplied its own.
            model["elements"][index]["from"][2] += .125
            before = copy.deepcopy(model)
            normalized = gothic._normalize_authoring_model(model, suffix=suffix)
            self.assertEqual(before, model)
            self.assertEqual(policy._structure(before), policy._structure(normalized))

    def test_mesh_digest_drift_and_imported_bias_fail_before_any_write(self):
        with tempfile.TemporaryDirectory() as directory:
            root = Path(directory)
            plan = root / policy.ASSETS / "meshes/surfaces/raw.json"
            path = policy.RAW / "block/arch/test.json"
            plan.parent.mkdir(parents=True)
            (root / path).parent.mkdir(parents=True)
            plan.write_text(json.dumps({path.relative_to(policy.ASSETS).as_posix(): {"sha256": "stale"}}))
            before = b'{"elements": []}'
            (root / path).write_bytes(before)
            with self.assertRaisesRegex(ValueError, "bypass the surface mesh"):
                policy.fingerprints(root, {path: before})
            with self.assertRaisesRegex(ValueError, "cannot copy or bake"):
                policy.fingerprints(root, {path: b'{"elements":[{"faces":{"up":{"erydon_normal_offset":0.01}}}]}'})
            self.assertEqual(before, (root / path).read_bytes())


if __name__ == "__main__":
    unittest.main()
