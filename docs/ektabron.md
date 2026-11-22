# Ektabron

Ektabron is an expanding circular pedestal in every existing circular-column
stone and Aged finish. Its concave carved grooves follow the circular column's
design, with narrow lands and smoothed normals. A stack has one lower lip and
one upper lip, with continuous sides between them.

## Building

1. Place an Ektabron to start a one-block-diameter circle.
2. Use the debug stick on any of its pieces: right-click increases the diameter,
   and sneak-right-click decreases it. The control stops at 1 and 8.
3. Hold the matching Ektabron and click an exposed top or bottom to add a complete
   layer. Sneaking keeps normal placement, starting an independent small piece.

The debug control follows Minecraft's Creative/operator permission. In Survival,
automatic layer placement consumes one matching item for each new block cell;
the held stack and inventory can contribute together. Existing pieces are not
charged again. Drops remain one item per block cell.

Resizing keeps the centre fixed and changes the contiguous stack together. It
adds pieces in air or water cells, preserving existing walls, slabs, decorations,
other stones and independently centred Ektabrons. Shrinking removes only pieces
owned by that circle. A slab or other partial block still occupies its whole
cell, so the fitted pedestal may have a larger cutout than that block's visible
surface. It does not share cells with other blocks.

The diameter is a physical width, not a count of occupied grid rows. An even
diameter centred on the original block crosses one extra row of cells. The
occupied cells per complete layer for diameters 1–8 are **1, 9, 9, 21, 25, 45,
45 and 69**. Every outer cell intersects visible geometry; empty square corners
are never placed.

Mining any piece removes all pieces owned by the same circle at that height.
Pieces above and below stay in place, and their exposed rims update locally.
Each cell can hold water, including pieces placed or expanded into source water.
Removing a wet piece leaves its water behind. Existing saved pieces without a
waterlogged property load dry. Tool edits can still create incomplete layers.
Resizing or recalculating a stack can refill empty cells within its geometry.

Edits preflight loaded chunks, world bounds and modification permissions. They
never force chunk loading, and occupied cells do not cause an all-or-nothing
clear-space rejection. Piston movement is disabled for this assembled family.

## Rendering and saved layouts

There are 224 append-only horizontal layouts, four vertical sections and dry
and waterlogged states, giving 1,792 states per material. Each stores enough information to recover its
centre without a controller or block entity. Rotation and mirroring transform
the signed offsets. Existing compact transition, model-ID and shape-cache
integration explicitly includes this family.

Carved topology, cell clipping, smooth normals, collision and optional cut faces
are prepared once and shared across materials. Terrain emission replays cached
meshes; Axiom/state-only previews cache the corresponding baked quads. No ticker
or per-frame block-entity renderer is used. Normal placement and end updates are
local. Explicit whole-stack resizing is bounded by the world height and circle
footprint, and its work grows with stack height.

Dedicated native repeat rules reuse the existing material tiles. Their separate
rule paths retain coverage when older Collection packs replace their material
rules. Source projection tags preserve the texture plane independently of the
curved lighting normals. Geometry supplies the grooves without requiring POM.

## Validation

`verifyEktabron` runs the production planner and real Minecraft/Fabric state,
debug-stick, paid placement, renderer and fallback contracts without opening a
world or creating a JAR. Its optional
`-Perydon.ektabron.foreignInitializer=true` variant checks a replacement state
initializer; `erydon.ektabron.testMods` accepts existing optimizer JARs.

`tools/generate_ektabron.py --check` and
`python -B -m unittest tools.tests.test_model_ektabron_safety` check deterministic
resources, all materials/locales and native/optional Collection-pack coverage.

Live lighting, Synapheia phase, shader/POM appearance and Axiom interaction still
require a restarted-client in-game review. Offline mesh checks do not establish
FPS or visual correctness in a world.
