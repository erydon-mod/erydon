# Stone casement windows

Each Modern, Romanesque and Byzantine column has a complete head. A Byzantine
Sun Fan has seven rays around a semicircular centre and solid stone shoulders.
Two fixed lights below the fan line up with the tall panes in the moving sash.
Each extra block of height adds two rows of panes, so a three-block column
has two panes across and five down. Each family uses all 27 stones in plain,
aged and ashlar finishes.

Click the window to open the lower leaves. Only the ends remain in a wider
opening. The fixed heads stay in place. The Gothic window controls also apply
to these windows, including an inward, outward or absent sill and either
direction of two-way glass. Normal panes use `glazing_crystal` throughout.
The square stone bars and bronze grip swing with each Byzantine sash.

The selection outline follows the raised sill from 0 to 1.5 model units
above the base. The projection is 2.27 units for Modern, 2.40 for Romanesque
and 2.29 for Byzantine. It remains selectable on either side of a turn and
adds no collision outside the frame.

## State and rendering

Each of the 243 block IDs has 288 states, giving 69,984 in total. The
casements inherit placement, interaction, redstone, mirroring and recalc from
`WindowGothicBlock`. Previously paired Sun Fans now show a full fan on each
side. Existing block IDs and saved hinges are unchanged. Neither placement nor
`/recalc windows` needs to pair columns. A step or corner keeps a full head.

`CasementWindowBakedModel` shares immutable, material-independent panels across
all finishes. The family and Synapheia caches use one placed wrapper per block
ID. Each wrapper binds only the component variants it uses. Their keys include
the part, corner, projection and covered edges. Resource reload replaces the
wrappers and bound sprites. Neighbour-dependent layout is never cached. Both
the inventory and placed shapes come from `meshes/casement_windows.json`.

The generator cuts at cell boundaries, subtracts shared jamb contacts, joins
the arch to its shoulders and gives each visible pane surface tint index 0.
The opaque frame continues past the edge of the clear pane. Romanesque
tracery and leading have exposed backs where they meet the glazing.
At a Byzantine join the 2.75-unit sash hides only the front of the 4-unit
hinge jamb, leaving the remaining 1.25 units visible from inside.
The bars measure 0.64 model units on each side. The rail beneath the fixed
lights has the same height. When a single block carries both head and sill,
`head_single` raises the lights to clear the 1.5-unit sill. The bevel starts
at the top edge of the sill so its back meets solid stone on either side.
The generator splits the glass around the bars and continues it across block
boundaries.
Stone and hardware use the opaque pass. Window glass uses the same
`WindowArchBakedModel.applyGlassFinish` path as Gothic windows. The family
wrapper rotates components with the Gothic helper before the Synapheia
repeat pass. Each finish has its own rule, targeting only that block's stone
sprite and reusing its normal 6 × 6 tile set.

| Whole example, outward sill | Closed faces | Open faces | Closed triangles | Open triangles |
| --- | ---: | ---: | ---: | ---: |
| Modern, 3 × 3 | 234 | 222 | 428 | 404 |
| Romanesque, 3 × 3 | 2,926 | 2,542 | 5,482 | 4,714 |
| Byzantine, 1 × 3 | 640 | 645 | 1,169 | 1,179 |
| Byzantine, 3 × 3 | 1,896 | 1,751 | 3,467 | 3,187 |

These counts use the authored panels, with glass, hardware and exposed edge
caps. A triangle occupies one Minecraft quad with a repeated final vertex.
Renderer and texture processing can split these surfaces further.

## Checks

Use the authoring dependencies in `requirements.txt`. Run the generator without
`--check` to regenerate only these casements and their bindings.

```sh
python -B tools/generate_casement_windows.py --check
python -B -m unittest discover -s tools/tests -p test_model_casement_window_safety.py
bash gradlew verifyWideArches
```

The offline tests check that the opaque heads stay sealed with the glass
removed, and that the leading has equal front and back coverage. They also
cover pane spacing at heights of one to five blocks, both opening directions,
inventory, radial spacing and native CTM bindings. The launch checks cover
runs of one to five columns, saved opposite hinges,
all four directions, sill selection, turns, both two-way settings, the
editor and Indigo.

In game, compare native textures and Collection textures across the joins,
then compare the front and back with Complementary enabled. Include an
inward sill, a stepped head and a corner in the visual and performance checks.
