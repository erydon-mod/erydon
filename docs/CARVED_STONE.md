# Romanesque stonework and Byzantine shell alcoves

All four styles use the existing placement controllers. Stone finishes come from the Georgian alcove and Gothic cornice material sets.

| ID after the finish | Finishes | States per block | Shared meshes |
| --- | ---: | ---: | ---: |
| `_alcove_romanesque` | 162 | 192 | 25 |
| `_alcove_byzantine` | 162 | 192 | 25 |
| `_surround_romanesque` | 54 | 128 | 22 |
| `_cornice_romanesque` | 54 | 72 | 4 |

Each of the 27 stones has plain and aged trim. Alcoves also have ashlar, rusticated, hewn and rock versions. Together they add 432 block and item pairs.

## Placement and geometry

- Both alcoves join in widths of one, two or three. A single row compresses the complete design into one block. A taller assembly uses a base and a head with any additional rows inserted between them. Four facings and waterlogging use the standard alcove logic.
- The Romanesque alcove has its original proportions at two blocks wide and three high. The three recessed orders and the central keystone come from the large Romanesque arch in `authoring_models/block/arch/romanesque`. The same orders repeat across the lintel and the cornice, with three complete arches per straight block.
- The Byzantine shell has its original proportions at three blocks wide and three high. Eleven flutes meet the plain curved moulding. The 86 ornament faces of `surround_guilloche_shaft.json` repeat only on the vertical jambs. The head owns the bottom 2.35 model units below its row to keep the entire shell together. Each additional middle block adds exactly 16 units of jamb and one full guilloche repeat.
- The handed surround uses paired shafts and a square lintel. In a three-by-three or larger frame, leave the bottom middle open for a doorway or complete the bottom row for a hearth. Its short form, single pillar and mirrored sections use the same end-piece selection for rendering and interaction.
- The cornice has a fitted inside mitre and a solid outside return. Both use the straight profile at the join. Slope and half-support variants use the normal cornice connections and crop rules.

## Rendering and interaction

The 76 shared parts include four inventory previews. Each reload binds the components in `assets/erydon/meshes/carved_stone` to the existing stone sprites. A physical child at the corresponding `models/block` path takes precedence over a virtual one. Shared mode reuses one mesh per component. Without the Fabric renderer, or in baseline mode, a component and finish bake on their first vanilla quad request. World UVs split at sprite boundaries. The supplementary Synapheia rules in `z_carved_stone.properties` reuse each finish's 36 repeat tiles.

The generator cuts the backing to the outline of the carving and removes coincident planar faces. It samples front depth on a 1/16-block grid, rounded to 1/64 of a block, to generate the 69 alcove and surround contact profiles in `interaction_shapes/carved_stone.json`. These are approximations of the visible recess and mouldings. Cornice contacts use the profile bands in `CorniceBlock` and the standard placement transforms.

## Verification

Run from the repository root with the Python requirements installed. Omit `--check` to regenerate the assets.

```sh
python -B tools/generate_carved_stone.py --check
python -B -m unittest discover -s tools/tests -p test_model_carved_stone_safety.py
python -B -m unittest discover -s tools/tests -p test_model_raw_loader_contract_safety.py
./gradlew test --tests com.oliver.erydon.client.model.CarvedStoneModelsTest
```

In the client, check single and joined alcoves at heights one through four, including the shell spring and the projected sill. Verify open and closed bottom rows on a surround. Run the cornice around both turns, a half support and a slope. Repeat with aged stone, reload resources and inspect inventory icons, connected textures, Axiom previews and selection outlines.
