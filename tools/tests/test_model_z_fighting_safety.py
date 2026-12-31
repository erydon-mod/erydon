from __future__ import annotations

import csv
import hashlib
import json
import re
import sys
import tempfile
import unittest
from pathlib import Path
from contextlib import redirect_stderr
from io import StringIO


TOOLS = Path(__file__).resolve().parents[1]
FIXTURES = Path(__file__).resolve().parent / "fixtures" / "zfight"
sys.path.insert(0, str(TOOLS))

import model_z_fighting_safety as scanner  # noqa: E402


class ModelZFightingSafetyTests(unittest.TestCase):
    def scan(self, name: str) -> dict:
        return scanner.scan_model_file(FIXTURES / name, base=FIXTURES)

    def test_duplicate_is_reported_without_a_recommendation(self) -> None:
        result = self.scan("duplicate.json")
        self.assertEqual(result["status"], "scanned")
        self.assertEqual(len(result["findings"]), 1)
        finding = result["findings"][0]
        self.assertEqual(finding["orientation"], "same")
        self.assertEqual(finding["overlap_class"], "exact")
        self.assertEqual(finding["repair_classification"], "REPORT_ONLY")
        self.assertIsNone(finding["candidate_id"])
        self.assertIsNone(finding["proposed_action"])
        self.assertFalse(result["repair_eligible"])

    def test_contained_same_facing_overlap_remains_report_only(self) -> None:
        finding = self.scan("contained.json")["findings"][0]
        self.assertEqual(finding["orientation"], "same")
        self.assertEqual(finding["overlap_class"], "contained")
        self.assertEqual(finding["repair_classification"], "REPORT_ONLY")
        self.assertIsNone(finding["candidate_id"])
        self.assertIsNone(finding["proposed_action"])

    def test_opposite_facing_internal_contact_remains_report_only(self) -> None:
        finding = self.scan("opposite.json")["findings"][0]
        self.assertEqual(finding["orientation"], "opposite")
        self.assertEqual(finding["overlap_class"], "exact")
        self.assertEqual(finding["repair_classification"], "REPORT_ONLY")
        self.assertIn("internal boundary", finding["reason"])

    def test_near_coplanar_pair_is_separate_warning_class(self) -> None:
        finding = self.scan("near.json")["findings"][0]
        self.assertEqual(finding["orientation"], "same")
        self.assertEqual(finding["overlap_class"], "near")
        self.assertEqual(finding["plane_quality"], "near")
        self.assertEqual(finding["repair_classification"], "REPORT_ONLY")

    def test_vanilla_rotation_with_rescale_is_transformed(self) -> None:
        result = self.scan("rotated_rescale_duplicate.json")
        self.assertEqual(result["status"], "scanned")
        self.assertEqual(result["unsupported"], [])
        self.assertEqual(len(result["findings"]), 1)
        self.assertEqual(result["findings"][0]["repair_classification"], "REPORT_ONLY")
        self.assertAlmostEqual(result["findings"][0]["coverage_a"], 1.0, places=8)

    def test_raw_euler_rotation_fails_closed(self) -> None:
        result = self.scan("raw_euler.json")
        self.assertEqual(result["status"], "unsupported")
        self.assertFalse(result["repair_eligible"])
        self.assertEqual(result["faces"], 0)
        self.assertEqual(result["findings"], [])
        self.assertIn("raw Euler", result["unsupported"][0]["reason"])

    def test_registered_raw_paths_match_java_loader_authoring_models(self) -> None:
        java = (
            TOOLS.parent
            / "src/main/java/com/oliver/erydon/client/model/ErydonRawModelLoadingPlugin.java"
        ).read_text(encoding="utf-8")
        loader_paths = set(
            re.findall(r'authoring_models/block/([^"\\]+\.json)', java)
        )
        self.assertEqual(loader_paths, set(scanner.REGISTERED_RAW_MODEL_PATHS))
        self.assertEqual(len(loader_paths), 174)
        self.assertEqual(
            {f"coping/georgian_grand/coping_georgian_grand_{pose}.json"
             for pose in ("flat", "slope", "shallow_lower", "shallow_upper", "steep_lower", "steep_upper")},
            {path for path in loader_paths if path.startswith("coping/georgian_grand/")},
        )

    def test_ordinary_file_audit_uses_raw_transforms_only_for_registered_models(self) -> None:
        repository = TOOLS.parent
        relative = "alcove/alcove_georgian_double_side_left.json"
        model_path = (
            repository
            / "src/main/resources/assets/erydon/authoring_models/block"
            / Path(relative)
        )
        source = model_path.read_bytes()
        document = json.loads(source.decode("utf-8-sig"))
        expected = scanner.scan_model_document(
            document,
            relative_path=scanner.RAW_CANONICAL_BLOCK_PREFIX + relative,
            source_sha256=hashlib.sha256(source).hexdigest(),
            raw_authoring=True,
            enable_raw_transforms=True,
        )
        ordinary = scanner.scan_model_file(model_path, base=repository)
        self.assertEqual(ordinary["status"], expected["status"])
        self.assertEqual(ordinary["findings"], expected["findings"])
        self.assertEqual(ordinary["rawAuthoring"], expected["rawAuthoring"])

        with tempfile.TemporaryDirectory() as temporary:
            unregistered = (
                Path(temporary)
                / "assets/erydon/authoring_models/block/test/unregistered.json"
            )
            unregistered.parent.mkdir(parents=True)
            unregistered.write_bytes((FIXTURES / "raw_euler_with_overlap.json").read_bytes())
            refused = scanner.scan_model_file(unregistered, base=Path(temporary))
            self.assertEqual(refused["status"], "unsupported")
            self.assertFalse(refused["repair_eligible"])

    def test_registered_raw_models_match_legacy_geometry_baseline(self) -> None:
        raw_root = (
            TOOLS.parent
            / "src/main/resources/assets/erydon/authoring_models/block"
        )
        intentional_triple_panel_overlaps = {
            "alcove/alcove_gothic_triple_side_center.json": 6,
            "alcove/alcove_gothic_triple_top_left.json": 7,
            "alcove/alcove_gothic_triple_top_right.json": 7,
            "alcove/alcove_modern_triple_side_center.json": 6,
            "alcove/alcove_modern_triple_top_left.json": 7,
            "alcove/alcove_modern_triple_top_right.json": 7,
        }
        intentional_georgian_slope_overlaps = {
            "wall/georgian/wall_georgian_27_lower.json": 644,
            "wall/georgian/wall_georgian_27_lower_onramp.json": 228,
            "wall/georgian/wall_georgian_27_upper.json": 188,
            "wall/georgian/wall_georgian_27_upper_offramp.json": 233,
            "wall/georgian/wall_georgian_45_offramp.json": 8,
            "wall/georgian/wall_georgian_45_onramp.json": 8,
        }
        # CopingGeometry trims these covered bevel end caps against the upper band
        # when rendering, preserving the supplied editable authoring geometry.
        # The approved pitched parents have six coplanar end-cap pairs. Their
        # north/south bevels stop short of the band's east plane; only the flat
        # parent has those two additional east-plane overlaps.
        intentional_coping_overlaps = {
            "coping/georgian/coping_georgian_flat.json": 8,
            "coping/georgian/coping_georgian_slope.json": 6,
            "coping/georgian/coping_georgian_shallow_lower.json": 6,
            "coping/georgian/coping_georgian_shallow_upper.json": 6,
            "coping/georgian/coping_georgian_steep_lower.json": 6,
            "coping/georgian/coping_georgian_steep_upper.json": 6,
        }
        # The saved Grand master retains two bands of authored bevel caps.
        # Their cropped UVs differ from the band sides: they are safe only
        # because CopingGeometry clips covered caps even for standalone joined(0).
        # The separate Grand overlap regression directly proves all 96 cap pairs
        # clip to zero area; broad-phase buckets must retain every slope pair.
        intentional_grand_coping_overlaps = {
            "coping/georgian_grand/coping_georgian_grand_flat.json": 16,
            "coping/georgian_grand/coping_georgian_grand_slope.json": 16,
            "coping/georgian_grand/coping_georgian_grand_shallow_lower.json": 16,
            "coping/georgian_grand/coping_georgian_grand_shallow_upper.json": 16,
            "coping/georgian_grand/coping_georgian_grand_steep_lower.json": 16,
            "coping/georgian_grand/coping_georgian_grand_steep_upper.json": 16,
        }
        coping_end_pairs = {
            tuple(sorted((("upper_band", face), (bevel, face))))
            for face, bevel in (
                ("west", "edge_north"), ("west", "edge_south"),
                ("north", "edge_east"), ("north", "edge_west"),
                ("south", "edge_east"), ("south", "edge_west"),
            )
        }
        flat_east_pairs = {
            tuple(sorted((("upper_band", "east"), (bevel, "east"))))
            for bevel in ("edge_north", "edge_south")
        }
        intentional_exact_same_overlaps = {
            **intentional_coping_overlaps,
            **intentional_grand_coping_overlaps,
            **intentional_triple_panel_overlaps,
            **intentional_georgian_slope_overlaps,
        }
        observed_intentional_overlaps = {}
        exact_same = 0
        near = 0
        georgian_near_contacts = {}
        capital_near_contacts = 0
        authored_cullfaces = 0
        for relative in scanner.REGISTERED_RAW_MODEL_PATHS:
            source = raw_root.joinpath(*relative.split("/")).read_bytes()
            document = json.loads(source.decode("utf-8-sig"))
            audit = scanner.scan_model_document(
                document,
                relative_path=scanner.RAW_CANONICAL_BLOCK_PREFIX + relative,
                source_sha256=hashlib.sha256(source).hexdigest(),
                raw_authoring=True,
                enable_raw_transforms=True,
            )
            same_findings = [
                finding
                for finding in audit["findings"]
                if finding["orientation"] == "same"
                and finding["plane_quality"] == "exact"
            ]
            if relative.startswith("alcove/alcove_georgian_"):
                self.assertFalse(same_findings, "Generated Georgian overlaps must be separated at bake time")
                near_contacts = [finding for finding in audit["findings"] if finding["plane_quality"] == "near"]
                if near_contacts:
                    self.assertTrue(all(finding["orientation"] == "opposite" for finding in near_contacts), relative)
                    georgian_near_contacts[relative] = len(near_contacts)
            if relative == "arch/romanesque/arch_romanesque_side_column_upper.json":
                contacts = [finding for finding in audit["findings"] if finding["plane_quality"] == "near"]
                # Saved shaft ribs meet at four opposing surfaces. One further
                # same-facing sliver is below 2e-8 square model units after BB
                # coordinate serialization; retain the user's enabled faces.
                self.assertEqual({
                    (63, "west", 64, "east"),
                    (18, "north", 26, "south"),
                    (18, "north", 19, "south"),
                    (36, "west", 44, "east"),
                }, {
                    (finding["a"]["element"], finding["a"]["face"],
                     finding["b"]["element"], finding["b"]["face"])
                    for finding in contacts if finding["orientation"] == "opposite"
                })
                slivers = [finding for finding in contacts if finding["orientation"] == "same"]
                self.assertEqual(len(slivers), 1)
                self.assertLess(slivers[0]["overlap_area"], 2e-8)
                capital_near_contacts = len(contacts)
            if same_findings:
                self.assertIn(relative, intentional_exact_same_overlaps)
                if relative in intentional_triple_panel_overlaps:
                    self.assertTrue(
                        all(
                            finding["overlap_class"] == "partial"
                            and finding["repair_classification"] == "REPORT_ONLY"
                            and finding["reason"]
                            == "overlap is not a literal identical-render duplicate"
                            and "_triple_" in document["elements"][finding["a"]["element"]]["name"]
                            and "_triple_" in document["elements"][finding["b"]["element"]]["name"]
                            for finding in same_findings
                        ),
                        relative,
                    )
                else:
                    self.assertTrue(
                        all(
                            finding["overlap_class"] in {"partial", "contained"}
                            and finding["repair_classification"] == "REPORT_ONLY"
                            and finding["reason"]
                            == "overlap is not a literal identical-render duplicate"
                            for finding in same_findings
                        ),
                        relative,
                    )
                observed_intentional_overlaps[relative] = len(same_findings)
                if relative in intentional_grand_coping_overlaps:
                    for finding in same_findings:
                        indices = [finding[side]["element"] for side in ("a", "b")]
                        self.assertTrue(all(0 <= index < 12 for index in indices), relative)
                        parts = [document["elements"][index] for index in indices]
                        band_parts = [part for part in parts if part["name"] in {"upper_band", "lower_band"}]
                        self.assertEqual(1, len(band_parts), relative)
                        band = band_parts[0]["name"]
                        cap = next(part for part in parts if part is not band_parts[0])
                        self.assertEqual(band, cap.get("erydon_coping_band", "upper_band"), relative)
                        self.assertEqual(finding["a"]["face"], finding["b"]["face"], relative)
                        face = finding["a"]["face"]
                        edge_names = {"edge_north", "edge_south"} if face in {"east", "west"} else {"edge_east", "edge_west"}
                        self.assertIn(face, {"north", "south", "east", "west"}, relative)
                        names = {part["name"] for part in parts}
                        self.assertIn(band, names, relative)
                        self.assertEqual(1, len(names & edge_names), relative)
                        for part in parts:
                            self.assertEqual("#stone", part["faces"][face]["texture"], relative)
                            self.assertNotIn("erydon_coping_corner", part, relative)
                if relative in intentional_coping_overlaps:
                    expected_pairs = coping_end_pairs | (
                        flat_east_pairs if relative.endswith("_flat.json") else set()
                    )
                    actual_pairs = {
                        tuple(sorted(
                            (document["elements"][finding[side]["element"]]["name"],
                             finding[side]["face"])
                            for side in ("a", "b")
                        ))
                        for finding in same_findings
                    }
                    self.assertEqual(actual_pairs, expected_pairs, relative)
            exact_same += sum(
                finding["orientation"] == "same"
                and finding["plane_quality"] == "exact"
                for finding in audit["findings"]
            )
            near += sum(
                finding["plane_quality"] == "near"
                for finding in audit["findings"]
            )
            authored_cullfaces += len(scanner._raw_cull_boundary_state(document))
        self.assertEqual(observed_intentional_overlaps, intentional_exact_same_overlaps)
        self.assertEqual(exact_same, 1483)
        self.assertEqual(georgian_near_contacts, {
            "alcove/alcove_georgian_single_top.json": 3,
            "alcove/alcove_georgian_icon.json": 3,
        })
        self.assertEqual(capital_near_contacts, 5)
        self.assertEqual(near - sum(georgian_near_contacts.values()) - capital_near_contacts, 36)
        # Existing families retain 933 authored cull entries. The saved manual
        # Romanesque face pass retains 2584, including the separate capital-row
        # shaft and symmetric narrow clipping. These are metadata; the loader
        # applies culling only to faces on the owning cell's boundary.
        # Georgian's native free-format faces carry no legacy cull entries.
        # Independent plain-arch templates add 1087 saved cull entries.
        self.assertEqual(authored_cullfaces, 933 + 2584 + 1087)

    def test_raw_nested_group_transform_order_matches_golden_vertices(self) -> None:
        source = (FIXTURES / "raw_nested_group_overlap.json").read_bytes()
        document = json.loads(source.decode("utf-8"))
        group_rotations, metadata = scanner._raw_group_state(
            document, len(document["elements"])
        )
        self.assertEqual(
            [
                (rotation.x_degrees, rotation.y_degrees, rotation.z_degrees)
                for rotation in group_rotations[0]
            ],
            [(0.0, 0.0, 45.0), (0.0, 30.0, 0.0)],
        )
        faces, unsupported = scanner._build_faces(
            document["elements"], raw_group_rotations=group_rotations
        )
        self.assertEqual(unsupported, [])
        expected = (
            (3.720927295920, 4.181327831092, 5.318732264383),
            (1.284065043925, 1.016367370147, 5.530221378659),
            (-0.897584334006, 2.882259845352, 8.315692840144),
            (1.539277917989, 6.047220306297, 8.104203725868),
        )
        for actual_vertex, expected_vertex in zip(faces[0].vertices, expected):
            for actual, wanted in zip(actual_vertex, expected_vertex):
                self.assertAlmostEqual(actual, wanted, places=10)
        self.assertEqual(metadata["groupedElementReferences"], 2)
        audit = scanner.scan_model_document(
            document,
            relative_path=(
                scanner.RAW_CANONICAL_BLOCK_PREFIX
                + "alcove/alcove_georgian_double_side_left.json"
            ),
            source_sha256=hashlib.sha256(source).hexdigest(),
            raw_authoring=True,
            enable_raw_transforms=True,
        )
        self.assertEqual(audit["status"], "scanned")
        self.assertEqual(len(audit["findings"]), 1)
        self.assertEqual(audit["findings"][0]["orientation"], "same")
        self.assertEqual(audit["findings"][0]["plane_quality"], "exact")

    def test_zero_thickness_faces_are_reported_but_never_candidates(self) -> None:
        result = self.scan("zero_thickness.json")
        self.assertEqual(result["status"], "unsupported")
        self.assertEqual(result["faces"], 4)
        self.assertGreater(len(result["findings"]), 0)
        self.assertTrue(
            all(finding["repair_classification"] == "UNSUPPORTED" for finding in result["findings"])
        )

    def test_file_sha_and_finding_id_are_stable(self) -> None:
        path = FIXTURES / "duplicate.json"
        expected_sha = hashlib.sha256(path.read_bytes()).hexdigest()
        first = self.scan("duplicate.json")
        second = self.scan("duplicate.json")
        self.assertEqual(first["sha256"], expected_sha)
        self.assertEqual(
            first["findings"][0]["finding_id"], second["findings"][0]["finding_id"]
        )

    def test_finding_id_survives_an_unrelated_file_edit_but_sha_lock_changes(self) -> None:
        document = json.loads((FIXTURES / "duplicate.json").read_text(encoding="utf-8"))
        first = scanner.scan_model_document(
            document,
            relative_path="duplicate.json",
            source_sha256=hashlib.sha256(b"before").hexdigest(),
        )
        edited = dict(document)
        edited["credit"] = "unrelated report metadata"
        second = scanner.scan_model_document(
            edited,
            relative_path="duplicate.json",
            source_sha256=hashlib.sha256(b"after").hexdigest(),
        )
        self.assertNotEqual(first["sha256"], second["sha256"])
        self.assertEqual(
            first["findings"][0]["finding_id"], second["findings"][0]["finding_id"]
        )

    def test_missing_root_is_refused_without_creating_reports(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            temporary_path = Path(temporary)
            json_report = temporary_path / "report.json"
            csv_report = temporary_path / "report.csv"
            exit_code = scanner.main(
                [
                    str(temporary_path / "missing"),
                    "--json-report",
                    str(json_report),
                    "--csv-report",
                    str(csv_report),
                ]
            )
            self.assertEqual(exit_code, 2)
            self.assertFalse(json_report.exists())
            self.assertFalse(csv_report.exists())

    def test_report_inside_source_root_is_refused(self) -> None:
        blocked_report = FIXTURES / "blocked-report.json"
        self.addCleanup(blocked_report.unlink, missing_ok=True)
        with tempfile.TemporaryDirectory() as temporary:
            csv_report = Path(temporary) / "report.csv"
            exit_code = scanner.main(
                [
                    str(FIXTURES),
                    "--json-report",
                    str(blocked_report),
                    "--csv-report",
                    str(csv_report),
                ]
            )
            self.assertEqual(exit_code, 2)
            self.assertFalse(blocked_report.exists())
            self.assertFalse(csv_report.exists())

    def test_report_cannot_equal_an_individual_source_file(self) -> None:
        source = FIXTURES / "duplicate.json"
        before = source.read_bytes()
        with tempfile.TemporaryDirectory() as temporary:
            exit_code = scanner.main(
                [
                    str(source),
                    "--json-report",
                    str(source),
                    "--csv-report",
                    str(Path(temporary) / "report.csv"),
                ]
            )
            self.assertEqual(exit_code, 2)
        self.assertEqual(source.read_bytes(), before)

    def test_nonpositive_max_files_is_rejected_by_argument_parser(self) -> None:
        with self.assertRaises(SystemExit) as caught:
            scanner.parse_args(["--max-files", "0"])
        self.assertEqual(caught.exception.code, 2)

    def test_cli_writes_json_and_csv_without_modifying_inputs(self) -> None:
        before = {path.name: path.read_bytes() for path in FIXTURES.glob("*.json")}
        with tempfile.TemporaryDirectory() as temporary:
            json_report = Path(temporary) / "report.json"
            csv_report = Path(temporary) / "report.csv"
            exit_code = scanner.main(
                [
                    str(FIXTURES),
                    "--base",
                    str(FIXTURES),
                    "--json-report",
                    str(json_report),
                    "--csv-report",
                    str(csv_report),
                ]
            )
            self.assertEqual(exit_code, 0)
            report = json.loads(json_report.read_text(encoding="utf-8"))
            self.assertEqual(report["mode"], "report-only")
            self.assertIs(report["sourceWrites"], False)
            self.assertIn("174 registered raw-authoring models", report["policy"]["rawTransforms"])
            self.assertEqual(report["summary"]["files"], len(before))
            self.assertEqual(report["summary"]["auto_candidates"], 0)
            with csv_report.open(encoding="utf-8", newline="") as stream:
                rows = list(csv.DictReader(stream))
            self.assertEqual(len(rows), report["summary"]["findings"])

        after = {path.name: path.read_bytes() for path in FIXTURES.glob("*.json")}
        self.assertEqual(before, after)

    def test_retired_cli_and_imports_fail_before_any_io(self) -> None:
        with tempfile.TemporaryDirectory() as temporary:
            root = Path(temporary)
            model = root / "edited.json"
            source = (FIXTURES / "duplicate.json").read_bytes()
            model.write_bytes(source)
            for flag in ("--apply-plan", "--expect-plan-sha256", "--apply-report",
                         "--generate-bulk-plan", "--validate-bulk-plan", "--apply-bulk-plan",
                         "--bulk-apply-report", "--include-full-recess-repair", "--full-recess"):
                with self.subTest(flag=flag), redirect_stderr(StringIO()) as errors:
                    args = [flag] if "recess" in flag else [f"{flag}={model}"]
                    self.assertEqual(2, scanner.main([*args, "--json-report", str(root / "unused.json")]))
                    self.assertIn("retired", errors.getvalue())
            for entry in (scanner.apply_nudge_plan, scanner.apply_full_recess_bulk_plan,
                          scanner.generate_bulk_nudge_plan, scanner.write_bulk_nudge_plan,
                          scanner.validate_bulk_nudge_plan):
                with self.assertRaisesRegex(scanner.ModelAuditError, "read-only"):
                    entry(model, hashlib.sha256(source).hexdigest(), include_full_recess_repair=True)
            self.assertEqual([model], list(root.iterdir()))
            self.assertEqual(source, model.read_bytes())

    def test_narrow_audit_cannot_overwrite_sibling_sources(self) -> None:
        with tempfile.TemporaryDirectory() as directory:
            for folder in ("models", "authoring_models", "meshes", "authoring", "blockstates",
                           "resources/assets/erydon", "synapheia", "tools/validation"):
                target = Path(directory) / folder / "other.json"
                target.parent.mkdir(parents=True)
                target.write_bytes(b"{}")
                with self.assertRaises(scanner.ModelAuditError):
                    scanner.write_csv_report(target, [])
                with self.assertRaises(scanner.ModelAuditError):
                    scanner.validate_report_destinations([target], [FIXTURES / "duplicate.json"])
                self.assertEqual(b"{}", target.read_bytes())

    def test_edited_legacy_raw_and_new_model_report_only_positive_area(self) -> None:
        def block(x, depth=0):
            return {"from": [x, 0, depth], "to": [x + 16, 16, 4],
                    "faces": {"north": {"texture": "#stone"}}}

        # Coordinates after placement of adjacent cells. Sharing the seam is
        # valid. A distinct glazing plane is intentional, even on the same ray.
        for legacy in (False, True):
            left = block(0)
            right = block(16)
            glass = block(0, 1.5)
            glass["faces"]["north"]["texture"] = "#glass"
            if legacy:
                for part in (left, right):
                    part["faces"]["north"]["erydon_normal_offset"] = 0.002
            document = {"elements": [left, right, glass]}
            for edge, count in ((16, 0), (15.5, 1)):
                right["from"][0] = edge
                before = json.dumps(document)
                result = scanner.scan_model_document(
                    document, relative_path="join.json", source_sha256="",
                    raw_authoring=legacy, enable_raw_transforms=legacy)
                self.assertEqual(before, json.dumps(document))
                self.assertEqual([], result["unsupported"])
                self.assertEqual(count, len(result["findings"]))
                if count:
                    conflict = result["findings"][0]
                    self.assertEqual("same", conflict["orientation"])
                    self.assertAlmostEqual(8, conflict["overlap_area"])
                    self.assertIsNone(conflict["proposed_action"])

    def test_embedded_self_test(self) -> None:
        scanner.run_self_test()


if __name__ == "__main__":
    unittest.main()
