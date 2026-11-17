# Trim contact matrix

`python -B tools/audit_trim_connectivity.py` performs a read-only source inventory
and an independent authored-model contact analysis. It reads vanilla stair models
from the existing Minecraft 1.20.1 client cache; `--minecraft-jar` can select an
existing client archive elsewhere. It does not launch Minecraft or build a JAR.
Outputs default to `build/reports/trim-connectivity/`.
Pass `--pack <existing ZIP or source-pack root>` to inspect effective native plus
Collection overrides; repeat the option to compare more than one pack. All pack
access is read-only. The audit resolves the approved permanent ID aliases before
checking rule membership and rejects UTF-8 BOMs in the inspected Trim rules.

## Catalogue inventory

The current registration source provides 624 canonical Trim IDs: 24 materials,
two metals, and 13 forms per material/metal pair. Those forms are plain blocks,
standard stairs, both shallow-stair profiles, multiface layers, standard slopes,
both shallow-slope profiles, both steep-slope profiles, vertical slopes, and both
vertical shallow-slope profiles. The script checks every blockstate exists and
records its placed model references in `inventory.json`.

Trim slabs, posts, ordinary layers, walls and slices are absent from the current
registered Trim family. They must not be presented as supported player shapes
merely because an older generator's list mentions them.

On 17 November 2026, native resources, the selected Collection pack
`ERYDON-Collection-64x-compat2-v1.6.1.1.zip`, and both current Collection source
trees each supplied 72 effective Trim rules: 24 repeat rules and 48 overlays.
Every scope covered all 624 canonical IDs with no missing overlay targets.
The overlays agreed on source geometry, rule-level connection membership,
all six faces, enabled inner-seam checks, priority 20, and the cutout-mipped
layer. The selected pack inherits native Trim artwork; absence of duplicate
Trim PNGs in that ZIP is intentional fallback rather than missing coverage.

## Authored stair geometry oracle

The script resolves model-parent chains and the actual blockstate X/Y rotations.
It retains coordinates outside the owner's unit cell, including the shallow
stairs' authored extension. Overlapping element boxes are treated as one volume;
only exposed, correctly oriented faces count. It never substitutes a collision
or targeting shape for the placed JSON geometry.

The 80 distinct non-waterlogged stair states comprise 40 standard stairs and
20 states for each shallow profile. They include all four horizontal facings,
straight stairs, both inner corners, both outer corners, and both halves where
the block exposes a half property. Waterlogging variants share the same models.
The audit verifies these representative volumes against all 144 registered Trim
stair IDs and their 3,840 distinct placed states across every material and metal;
it also checks that waterlogging leaves their geometry unchanged.

For each stair state, six cube-face directions and four tangent neighbour cells
produce 1,920 touching scenes. The independent geometric result is:

| Shared edge | Scenes | Required perimeter treatment |
| --- | ---: | --- |
| Full | 692 | Remove the shared border along the whole edge. |
| Partial | 760 | Split at the actual contact boundary; retain the uncovered border. |
| None | 468 | Retain the complete border despite the matching neighbour ID. |

Another 1,920 scenes move the neighbour two cells away. Every detached control
has zero shared edge. A matching material/metal rule alone therefore cannot
decide the physical edge connection in 1,228 of the touching scenes.

`stair-cube-matrix.csv` records every scene and exact shared-edge fraction.
`stair_geometry.json` records the independent normalized authored boxes for the
80 states, allowing Java runtime checks to compare the production surface cache
against the real model definitions. `stair-cube-contact-diagram.png` illustrates
absent, partial and full contact; it is explicitly a headless geometry diagram,
not a gameplay capture.

## All-form source-routing map

`form-pairs.csv` enumerates all 13 by 13 ordered registered form pairs: 169 rows.
Its columns identify the source and target physical-mask routes, whether the
source can enter the geometric diagonal perimeter renderer, whether the target
can contribute to that renderer's union, and mixed slope/stair or slope/multiface
limitations. `source-routing.json` records the counts and exact live source
pointers. This is a source-routing coverage map, **not 169 runtime pass results**.

| Forms | Physical-mask geometry route | Geometric diagonal perimeter role |
| --- | --- | --- |
| Plain cube | Full cube face | Conditional source and contributor; source activates beside an eligible slope. |
| Three stair profiles | Authored stair geometry in the physical helper | Neither source nor neighbour contributor. |
| Multiface layer | Physical layer helper | Neither source nor neighbour contributor. |
| Standard and two shallow slopes | Captured slope surfaces | Eligible source and neighbour contributor on supported side projections. |
| Two steep and three vertical slope profiles | Captured slope surfaces | Neither source nor neighbour contributor. |

All 169 pairs have a physical-mask routing path in the current source. Only
16 pairs have both forms admitted as geometric diagonal-perimeter candidates;
these still require real eligible geometry, visibility, matching rules and,
for cubes, nearby-slope activation. The other 153 pairs are outside that complete
diagonal source/contributor combination. Route availability does not prove a
shared edge exists, the correct tile was selected, or the final border joins.

The 64 ordered pairs mixing any slope profile with stairs or multiface layers
are explicitly flagged. In particular, `trimNeighbours` contributes only full
cubes and eligible standard/shallow slopes. It does **not** include stair or
multiface surfaces in the geometric diagonal union. A continuous diagonal
perimeter across those mixed shapes remains unsupported and is not claimed
fixed by the isolated stair connection work.

The map's source pointers are `SynapheiaMultifaceConnections.supports` for
stairs/layers, `ErydonSlopeModelClassifier.familyForPath` for all slope profiles,
`SynapheiaRepeatBakedModel.connectionMask` and `surfaceConnectionMask` for mask
routing, and `SynapheiaDiagonalTrim.eligible` plus
`SynapheiaRepeatBakedModel.physicalTrimSurface` / `trimNeighbours` for the
narrower diagonal renderer. Exact current file names and line numbers are
included in the generated JSON.

## Isolated stair fix and regression results

The stair connection fix uses the authored visible stair geometry, including
shallow-profile corners and extensions, rather than treating every matching
neighbour as a complete face. It splits partial contacts and partial seam
occlusion at their real boundaries. The change remains limited to Trim stairs;
it does not extend the diagonal union's supported shape set.

The demonstrated faults were whole borders removed beside partial or detached
stairs, valid joins hidden by empty portions of a foreground stair, and missed
joins where a shallow stair extends below its owner cell. The helper now uses
full coplanar coverage intervals and exact visible stair volumes. Its 80 shared
geometry slots are independent of stone, metal and waterlogging; no chunk-rebuild
performance measurement or gameplay sign-off is implied.

Run `python -B tools/run_trim_connectivity_checks.py` after the existing
`verifyCopingPlacement` development classpath has been configured. This source
probe compiles and checks the isolated files without creating a mod JAR or
opening a game window. `python -B tools/run_trim_connectivity_checks.py --baseline`
checks the pre-fix helper from `HEAD` and is expected to fail: the reproduced air gap
returns connection mask 4 where the real geometry requires mask 0.

The corrected source passed the focused checks on 17 November 2026:

| Check | Coverage |
| --- | ---: |
| Authored stair states | 80 |
| Cube-target and seam scenes | 3,840 |
| Stair-source scenes | 5,856 |
| Connection fragments checked | 6,032 |
| Authored-surface samples | 7,920 |
| Existing ordinary-cube masks | 3,072 |
| Existing folded slope/cube masks | 112 |
| Existing vertical overlay cases | 240 |
| Existing overlay selection cases | 24 |
| Existing multiface cases | 1,118 |

The player-facing change is recorded in the live `CL Erydon` changelog as
`2.0.2-005`, with a date of change of 17 November 2026. In-game texture-phase,
shader and final visual checks remain separate from these source probes.

## Interpretation and limits

A continuous perimeter surrounds the exposed union of matching Trim faces.
Shared coplanar edges disappear only where a real exposed neighbour exists.
Detached faces, point contacts, incompatible material/metal rules, opposite
parallel faces, and an occluded joining face remain intentional boundaries.
Concave corners require the relevant diagonal surface as well as both adjoining
edge connections; two neighbouring IDs do not prove that corner is filled.

This matrix is an independent contact oracle, not a runtime-render pass claim.
The runtime slope and multiface tests still cover their specialised geometry and
folded joins. This script inventories those forms without synthesizing their
custom baked models. Native and active Collection-pack rule coverage passed the
separate audit above; final placed appearance, texture phase, shaders and
gameplay still need visual checks. No textures, resource packs, options, saves
or installed mods are changed.
