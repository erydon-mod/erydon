# Column orientation

Square and Gothic columns turn as a unit. With empty hands, hold Shift and
right-click the side of any part to turn the whole stack 45 degrees. Repeat
to turn it back. The shaft, base, capital, bare top and isolated plinth all
follow the same setting.

- Right-click the side with empty hands to change the capital or base style.
  With a block in either hand, the click goes to placement, even if the space
  is occupied. This keeps a bare top (`capital=none`) ready for a Daedalon
  capital. The same placement rule applies to circular pilasters and large
  circular columns.
- Circular columns keep separate controls for each end. Shift-right-click
  the side of the capital or base, or use the lower 45% of the shaft for
  the base and the rest for the capital. The circular shaft stays straight.
- The debug stick exposes one turn control on square and Gothic columns.
  Both old orientation keys still work if the stick remembers one of them.
  Circular columns retain both controls.
- Only neighbours above and below affect the automatic part of a column.
  Extending a column inherits both orientations from its adjacent column block.
  Recalculation changes structural parts without resetting either choice.
- Existing saves keep `capital_orientation` and `base_orientation`. A square
  or Gothic block with either setting saved as `diagonal` displays diagonally.
  The next turn writes the same value to both settings on every connected
  block. The `erydon:whole_column_rotation` flag lets Daedalon distinguish
  turned bare shafts from earlier versions with straight shafts.

Gothic capital side-clicks cycle the existing Gothic head (`georgian`), the
Byzantine placeholder (`guilloche`) and None (`none`). The published internal
`guilloche` value stays unchanged. Until a separate Gothic Byzantine model is
authored, that option displays the existing Gothic head. None uses the existing
raw Gothic pillar. Its collision and outline follow the turned shaft's
footprint. The lower Gothic base keeps its fixed style in both orientations.

These are visual choices over existing baked components: no block entities,
tickers, extra model JSONs, duplicated baked geometry, or new block/item IDs.
The saved state space remains 128 states per column block; all states
continue to share the existing unconditional wrapper and child model set.
The generated shape library includes diagonal square and Gothic shafts for
collision, selection and targeting.

The shared `WorldAlignedYRotation` path applies the turn after model baking, so
existing element rotations (including Byzantine/Guilloche and raw Gothic
geometry) compose without vanilla JSON rotation restrictions. Normals rotate
with geometry, and diagonal components are unculled because they may overhang
the original cell. Axiom fallback geometry uses the same turn and unculled
bucket. Safe flat stone tops and undersides use world projection; faces whose
projection crosses a sprite boundary retain their authored UVs without wrapping
or shifting their texture phase. Existing quarter-turn callers are unchanged.

## Verification

`ColumnBlockTest`, `ColumnBakedModelTest`, and `ColumnOrientationRenderingTest`
cover enum cycling, whole turns, legacy end settings, independent circular ends,
composition with tilted geometry, normals, source-data preservation, matching
Fabric/Axiom geometry, and cull buckets. The state audit includes both options.
`GothicColumnControlsLaunchProbe` calls the real `onUse` callback for Gothic,
square and circular stacks on all four side faces and both orientations, and
checks saved-state round trips, vertical and horizontal updates, and debug-stick
controls. It also checks placement with either hand on these columns, circular
pilasters and large circular columns. Run it without a JAR using
`-I gradle/erydon-gothic-column-validation.init.gradle verifyGothicColumnControls`.
`test_model_gothic_column_controls_safety.py` checks all 54 stone/aged Gothic
model routes and native repeat rules. The existing child models and block IDs
also remain covered by both Collection resolutions; no pack source changes or
new material rules are needed. Actual lighting and texture joins remain a live
client check.

In game, compare straight and diagonal square and Gothic stacks with and
without fitted capitals. Check the independent circular ends, stone tops,
undersides, overhangs beside solid blocks, and Axiom previews. Check save/reload,
stack extension, and `/erydon recalc` preserve the settings.
