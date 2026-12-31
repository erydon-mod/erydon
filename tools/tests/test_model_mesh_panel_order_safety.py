"""Regression checks for cross-platform panel ordering and frozen sweeps."""
import copy
import json
from pathlib import Path
import sys
import tempfile
import unittest
from unittest.mock import patch

sys.path.insert(0, str(Path(__file__).resolve().parents[1]))
import generate_surface_meshes as mesh
from mesh_panel_order import panel_order


class MeshOrderTests(unittest.TestCase):
    def test_only_cyclic_order_is_interchangeable(self):
        a = [(0, 0, 0), (1, 0, 0), (1, 1, 0), (0, 1, 0)]
        b = [(0, 0, 1), (1, 0, 1), (1, 1, 1)]
        old = [a, b]
        self.assertIs(panel_order([b, a[1:] + a[:1]], old), old)
        for changed in ([a[::-1], b], [a, a], [a], [a, b, b],
                        [[(0, 0, 1.e-12)] + a[1:], b]):
            self.assertIs(panel_order(changed, old), changed)

    def test_frozen_caps_require_the_exact_master_and_complete_plan(self):
        previous = json.loads((mesh.OUT / "standard.json").read_text(encoding="utf-8"))
        locked = mesh.reviewed_caps(previous)
        self.assertEqual(set(locked), {k for k, plan in previous.items() if "moves" in plan})
        with patch.object(mesh, "digest", return_value="edited"):
            with self.assertRaisesRegex(ValueError, "face addresses"):
                mesh.reviewed_caps(previous)
        next(iter(locked.values()))["moves"][0][-1] += .00001
        with self.assertRaisesRegex(ValueError, "edited legacy cap plan"):
            mesh.reviewed_caps(previous)

    def test_new_close_layers_are_never_flattened_by_depth(self):
        model = {"elements": [{"from": [0, 0, z], "to": [16, 16, 16],
                               "faces": {"north": {"texture": "#stone"}}} for z in (0, .001)]}
        original = copy.deepcopy(model)
        self.assertEqual(list(mesh.candidate_groups(model, False)), [])
        self.assertEqual(model, original)
        with tempfile.TemporaryDirectory() as folder:
            assets = Path(folder)
            path = assets / "models/block/surround/new.json"
            path.parent.mkdir(parents=True)
            before = json.dumps(model).encode()
            path.write_bytes(before)
            # Use the complete compiler so a renamed late repair pass fails too.
            with (patch.object(mesh, "ASSETS", assets), patch.object(mesh, "FROZEN_CAPS", {}),
                  patch.object(mesh, "FROZEN_SWEEPS", {})):
                self.assertEqual(mesh.build(False), {})
            self.assertEqual(path.read_bytes(), before)

    def test_new_raw_source_cannot_introduce_normal_offset(self):
        with tempfile.TemporaryDirectory() as folder:
            assets = Path(folder)
            path = assets / "authoring_models/block/arch/new.json"
            path.parent.mkdir(parents=True)
            before = b'{"elements":[{"faces":{"north":{"erydon_normal_offset":0.0001}}}]}'
            path.write_bytes(before)
            with patch.object(mesh, "ASSETS", assets):
                with self.assertRaisesRegex(ValueError, r"new.json: elements\[0\].north"):
                    mesh.build(True)
            self.assertEqual(path.read_bytes(), before)

    def test_no_filename_or_uncompiled_icon_exception_for_new_or_edited_raw_models(self):
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            path = root / "arch/georgian/arch_georgian_icon.json"
            path.parent.mkdir(parents=True)
            path.write_bytes((mesh.ASSETS / "authoring_models/block" / path.relative_to(root)).read_bytes())
            mesh.verify_legacy_faces(root)
            changed = json.loads(path.read_bytes())
            changed["elements"][0]["from"][0] += .001
            path.write_text(json.dumps(changed))
            before = path.read_bytes()
            with self.assertRaisesRegex(ValueError, "changed legacy fallback"):
                mesh.verify_legacy_faces(root)
            self.assertEqual(before, path.read_bytes())
            path.unlink()
            extra = path.with_name("arch_georgian_new_icon.json")
            extra.write_bytes(before)
            with self.assertRaisesRegex(ValueError, "new normal offset"):
                mesh.verify_legacy_faces(root)
            self.assertEqual(before, extra.read_bytes())

    def test_frozen_sweep_rejects_any_other_profile_or_digest(self):
        old = json.loads((mesh.OUT / "standard.json").read_text(encoding="utf-8"))
        for key, (source, approved, _) in mesh.FROZEN_SWEEPS.items():
            self.assertEqual(mesh.digest(mesh.ASSETS / key), source)
            self.assertEqual(mesh.group_digest(old[key]["groups"]), approved)
            data = copy.deepcopy(old)
            data[key]["groups"][0][1][0][0][0] += .00001
            with self.assertRaisesRegex(ValueError, "unreviewed sweep"):
                mesh.preserve_order(data, old)
            data[key]["sha256"] = "edited"
            with self.assertRaisesRegex(ValueError, "edited swept master"):
                mesh.preserve_order(data, old)

    def test_known_alternate_requires_exact_reviewed_groups(self):
        old = {"sweep": {"sha256": "source", "groups": [["approved"]]}}
        data = {"sweep": {"sha256": "source", "groups": [["alternate"]]}}
        lock = ("source", mesh.group_digest(old["sweep"]["groups"]), mesh.group_digest(data["sweep"]["groups"]))
        with patch.object(mesh, "FROZEN_SWEEPS", {"sweep": lock}):
            for bad in ({}, {"sweep": {"sha256": "source", "groups": []}}):
                with self.assertRaisesRegex(ValueError, "approved mesh"):
                    mesh.preserve_order(copy.deepcopy(data), bad)
            mesh.preserve_order(data, old)
            self.assertEqual(data, old)

    def test_surface_compiler_cannot_bypass_frozen_arch_bindings(self):
        previous = json.loads((mesh.OUT / "raw.json").read_text(encoding="utf-8"))
        candidate = copy.deepcopy(previous)
        name = next(key for key in candidate if Path(key).stem.startswith(mesh.FROZEN_RAW))
        candidate[name]["sha256"] = "recomputed"
        with self.assertRaisesRegex(ValueError, "changed frozen raw binding"):
            mesh.check_raw_bindings(candidate, previous)
        with self.assertRaisesRegex(ValueError, "plan drift"):
            mesh.check_raw_bindings(candidate, candidate)

    def test_blocked_standard_sweep_never_writes_raw_plan(self):
        with tempfile.TemporaryDirectory() as folder:
            base = Path(folder)
            raw = base / "raw.json"
            raw.write_bytes(b"untouched")
            with (patch.object(mesh, "OUT", base), patch.object(mesh, "build", side_effect=[{}, ValueError("blocked sweep")]),
                  patch.object(sys, "argv", ["generate_surface_meshes.py"])):
                with self.assertRaisesRegex(ValueError, "blocked sweep"):
                    mesh.main()
            self.assertEqual(raw.read_bytes(), b"untouched")
            self.assertFalse((base / "standard.json").exists())


if __name__ == "__main__":
    unittest.main()
