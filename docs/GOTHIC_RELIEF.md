# Gothic arches and alcoves

The spandrels on stone arches repeat the Oikos timber arch’s actual carved border, quatrefoil and diamonds. Both arch faces carry the relief. Alcoves have a carved front, a curved lining and a plain back. The timber alcove uses the same fitted cells, with the ridges of each inlaid motif assigned the second wood. The two mods load their own geometry independently.

The full arch and the arch layer use the same corner, crown and jamb cells. The two-row three-wide crown and its shallower variant share one central keystone. Wider arches use the existing clipping and scaling rules. The shallow three-wide alcove widens the border and preserves the shape of the rose. Inventory models use the same fitted surfaces.

## Geometry and fallback

- `tools/gothic_spandrels.json` contains the visible part of the three Oikos corner mouldings split on the front plane. Only the wooden ridge is retained where the old timber mesh also carried a separate inlay. The material assignment identifies the ridge in timber without introducing duplicate geometry.
- `tools/generate_gothic_relief.py` fits the soffit, upright edges and lining to the measured profiles. It subtracts the exact footprint of the carving from the flat field, then divides that field at cell boundaries before triangulating. No face displacement is needed.
- Each resource reload checks all participating authoring masters by digest. A changed master or a structural child override keeps the original multipart assembly for that family. Texture-only overrides retain the normal sprite binding. The original Blockbench files, the frozen surface plans, the placement rules and the collision data remain unchanged.
- `meshes/gothic/arch.json` and `meshes/gothic/alcove.json` hold complete fitted cells. The selected crown includes the jamb, so drawing the old side child as well would duplicate the front. The ordinary and shared renderers use the same geometric normals and world projection, including the UV seam on small bevels.

## Verify and regenerate

Run from the ERYDON root with the repository's Python requirements installed.

```sh
python -B tools/generate_gothic_relief.py --check
python -B -m unittest tools.tests.test_model_gothic_relief
```

Add `--oikos <checkout>` to the first command to verify the source against the OIK2 timber arch. Omit `--check` to rebuild the stone cells. Use `--extract --oikos <checkout>` only when intentionally importing a new master.

Run `python -B tools/joinery/gothic_alcove.py <ERYDON-checkout> --check` from Oikos to validate the independent timber export. Omitting `--check` writes only the separate alcove bank. Its old joinery exporter stays frozen.

The Python tests assemble both icons, the crowns and the repeating sections. They check oriented edge pairs, seam closure, one projected surface per visible point and inlay ownership. `GothicReliefTest` checks the runtime projection and source override guard. The wide-arch launch probe checks the resolved child models, both renderer paths and a half-depth layer.

Run `./gradlew verifyWideArches` once on its own and again with `"-Perydon.arch.testMods=/path/to/continuity-3.0.0+1.20.1.jar"`. Check for `ERYDON_GOTHIC_RELIEF_OK` with `wrapper=Fabric` and then `wrapper=EmissiveBakedModel`. The second run loads Continuity's own wrapper. Both runs compare the faces emitted for plain, wrapped and nested Glacium children, and verify that a structural replacement keeps the original multipart assembly. The probe uses a test atlas. Check final textures, emissive effects and shader lighting in the client.
