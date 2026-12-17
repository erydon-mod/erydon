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
trees each supplied 96 effective Trim rules in the latest audit: 48 repeat
rules and 48 overlays.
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
| Three stair profiles | Authored stair geometry in the physical helper | A real standard, shallow or steep ramp join activates the side face. Convex exterior patches contribute to the union. |
| Multiface layer | Physical layer helper | Neither source nor neighbour contributor. |
| Standard, two shallow and two steep slopes | Captured slope surfaces | Eligible source and neighbour contributor on supported side projections. |
| Three vertical slope profiles | Captured slope surfaces | Neither source nor neighbour contributor. |

All 169 pairs have a physical-mask routing path. In 81 pairs both forms can
contribute to the geometric diagonal perimeter. The other 88 pairs fall
outside that combination. Actual joins still require visible contact,
matching rules and, for cubes and stairs, a nearby eligible slope.

For plain Bronze and Silver Trim, the steep lower side occupies half the
block width. The upper side combines a rectangular strip and a diagonal
strip into a single outline. `SynapheiaDiagonalTrimTest` checks the model
emitter offline in four rotations, upright and inverted. A cube under the
lower piece keeps its exposed half of the border. The upper piece covers
the full edge below and half the edge above. Inclined faces retain their
original fold masks.

The 64 ordered pairs mixing any slope profile with stairs or multiface layers
are explicitly flagged. Thirty admit the standard, shallow or steep ramp
and standard or shallow stair side union in either order. `trimNeighbours` includes
each convex exterior patch and preserves the notch of an L-shaped stair. The other 34 mixed pairs involve
vertical ramps or multiface layers and remain outside this extension.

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
occlusion at their real boundaries. These original contact checks remain
separate from the mixed-side extension below.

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
checks the `HEAD` rendering classes against the same current immutable stair
fixtures. Against the pre-extension commit, actual side emission fails with
`Connected stair component did not enter mixed perimeter`. Temporary comparison
sources are removed after compilation; no mod JAR or installed pack is created.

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
`2.0.2-005`. In-game texture-phase,
shader and final visual checks remain separate from these source probes.

## Mixed ramp/stair sides and all-face regression

Matching Trim ramps and stairs now compose one exposed side perimeter on both
front and back faces. Standard, shallow-lower and shallow-upper ramps can join
standard or shallow stairs in all horizontal rotations and both ramp halves.
Same-owner convex stair patches cancel their internal decomposition seams;
point-only contacts keep independent corners. Foreground cover polygons are
subtracted before composition rather than treating a partly covering stair as
a complete cube.

Stable targets are split at signed world texture-cell boundaries. Each cached
perimeter is clipped back to the actual source fragment at emission, keeping
its lighting, tag, normal and cell-specific substrate record. Composition,
visibility and source-clip caches each retain at most 4,096 plans and clear on
resource reload. A selected physical cell target also avoids repeating stair
activation for subsequent fragments in the same render call.

A leaning clipped corner formerly drove the generic POM decomposition to
3,079 primitives. The Trim-specific parameterisation now takes 11 for that
case without dropping geometry or changing its V distance. Every row of both
native metals' tile-14 albedo, normal and specular channels is uniform along U;
the source probe pins that contract before permitting this affine U alignment.
The positive U scale/shear preserves the tangent direction at constant V.

`SynapheiaMixedTrimLaunchChecks` passed the following Java 17 source/mesh checks:

| Check | Coverage |
| --- | ---: |
| Mixed side compositions across all 80 stair states and three ramp profiles | 3,138 |
| Samples of the opaque native Trim stripe | 97,920 |
| Exposed-edge stripe samples | 8,402 |
| Physical connection-mask cases, including joins in all six directions for every ramp profile | 18,816 |
| Actual source emissions / ribbon quads | 12 / 124 |
| Isolated stair-face fallback emissions, spanning all six directions | 10 |
| Signed cell patches / canonical source-target checks | 1,159 / 575 |
| Adjacent negative/zero cell-phase pairs | 34 |

All existing source-probe regressions above and all 13 existing diagonal Trim
unit tests also passed. The pre-extension rendering classes fail the mixed-side
emission check, while the changed classes pass it. Top and underside faces,
ramp-to-tread folds and stair backs used their established physical
connection and ordinary 47-tile paths; the new geometric perimeter is limited
to the approved coplanar side union. In particular, this does not add blanket
connections across every differently oriented face.

The earlier six-direction diagram is a geometric schematic. Orange frames on
its top, underside and end views illustrate the earlier join contract, not
sampled pixels from Minecraft. It predates the bare-riser correction below and
must not be used as a riser appearance reference. Cell projection and ribbon UV bounds are tested, while
the headless emission probe uses the sentinel substrate transport path. Final
Iris/PBR transport, texture phase and appearance still need an in-game check.
No chunk-rebuild benchmark is claimed.

## Patterned shallow stair follow-up

The 18 November gameplay report identified three cases outside the earlier
plain-Trim side proof: restarting borders on 2 by 2 shallow flights, invisible
motif relief on bare internal risers, and missing back-to-hypotenuse joins.
The physical stair adapter now admits Guilloche, Quatrefoil and Rosette as well
as Trim. This does not admit the detailed motifs to Trim's separate tile-14
diagonal ribbon renderer; their existing 47-tile artwork remains authoritative.
The native and active Collection-pack inventory covers all 192 inlay overlay
rules and 2,496 canonical targets (624 per motif). The selected 64x pack has no
inlay-overlay artwork or stair-template override; it inherits those native
assets. No pack textures or installed resources are changed by this follow-up.

Source overlay selection now receives the same signed world texture cell used
by its UV and substrate transport. A shallow stair's extension below its owner
can therefore continue into the next cell of its own mesh or a matching
neighbour. Block ownership and texture-cell coordinates are kept separate.
East/west cell subdivision also retains the correct physical Y/Z axes. Covers
are subtracted as actual face area, including a covering stair owned one level
below and opaque neighbouring materials that cannot continue the inlay.
Matching tread continuations through a solid stair riser use the projected
flight perimeter; detached shapes and unmatched materials retain their border.
Folded joins still require the real exposed shared edge, including a stair
back meeting a 45-degree hypotenuse normal to its texture projection.

Internal vertical step faces are bare stone. They are rejected before source
overlay capture and again at defensive emission, so they carry neither motif
albedo nor the inlay shader's synthesized recess/normal/specular surface.
Their normal repeat-stone rendering is retained. Exterior backs and sides,
treads and undersides retain inlay rendering. The native 0.001-pixel exterior
safety caps remain exterior faces rather than being mistaken for risers.

The source-only runner includes two additional mesh probes:
`SynapheiaInlayShallowJoinLaunchChecks` derives visible source patches from the
authored volume fixtures and inspects the selected sprites on emitted quads;
`SynapheiaInlayRiserLaunchChecks` exercises source capture, stock-stone replay,
and defensive emission with disabled and enabled substrate transport.
These checks cover all four motifs, both metals and all four facings. The
riser probe also covers all 80 canonical stair profiles, corners and halves.
The complete Java 17 source-only runner passed on 18 November 2026:

| Follow-up check | Coverage |
| --- | ---: |
| Same-profile/complementary flights, real gaps, foreign material and floating layouts | 224 |
| Actual flight source calls / emitted quads | 10,240 / 10,240 |
| World-cell borders / joined borders / retained boundaries | 23,712 / 8,640 / 15,072 |
| Same-owner negative-cell continuations / projected tread steps | 1,920 / 1,152 |
| Floating-gap boundaries retained | 256 |
| Reciprocal stair-back/hypotenuse checks, cube references and controls | 1,536 |
| Riser-probe stair states / capture and stock-stone replays | 640 / 9,272 |
| Suppressed internal-riser emissions / preserved exterior emissions | 3,264 / 15,280 |
| Draws with enabled PBR substrate payload | 9,920 |

Every direction is represented in both new probes. The earlier cube, slope,
multiface and mixed-perimeter probes also pass; the isolated stair now has nine
decorated fallback faces and one bare riser, and the corrected axis subdivision
checks 70 adjacent negative/zero cell pairs. An independent XYZ-bounds invariant
requires each cell patch to remain inside its original physical face.

Evidence is `build/reports/trim-connectivity/current-checks.log`. These probes
do not prove shader appearance in a running world. The existing dev client and
installed resources were left untouched; no JAR was built. A later client
relaunch is needed to display the source changes. This remains partial
gameplay improvement followed by source fixes, not visual approval.

## Colour-coded course follow-up

The 21 November course screenshots exposed four separate joins. The full
boundary rectangles on a regular stair use ordinary cube-face selection,
including when the baked back arrives as two quads. The canonical rectangle
is cached with the existing stair geometry. Partial faces keep their own
coverage tests, and a partial cube/tread join uses the outline of the actual
coplanar union for the native Trim pattern.

A connected front strip between two straight complementary shallow stairs is
now bare, including when it falls on the owning block's boundary. The solid
stone and its ordinary texture remain visible. Native Trim follows the
outside contour on the joined long sides. Gaps, different material or metal
rules, and standalone fronts keep their separate borders.

For the reported same-height lower shallow stair and standard ramp, the
exposed ramp back and high tread share a physical hinge. Only that span is
removed from each border. The horizontal perimeter uses the same polygon
solver as ramp sides, with a rigid rotation into its plane and back. UVs,
lighting and the substrate record remain tied to the source fragment.

The 203-station disposable course keeps the compact grid and colour key.
`MX1`, `FL3` and `ST2` reproduce the reported layouts. `FB1`–`FB5`
exercise complete backs, undersides and inverted tops with cubes. Wider
flights, separate metal and gap controls, and `CE-B` extend the review.
The test pack and world are generated outside the production source sets.

The Java 17 source runner passed the previous suite and these additions:

| Check | Coverage |
| --- | ---: |
| Regular stair states, including split full faces, corners and inverted halves | 320 |
| Production split-face selections and emitted overlays compared with cube masks | 5,120 |
| Newly bare boundary risers in actual source emission | 160 |
| Native-alpha samples on the short quarter-step side edges | 480 |
| Adjacent ramp-back/tread hinge cases and gapped/material/profile controls | 20 / 32 |

The native and active 64x Collection audit covers all 624 registered Trim
targets. The renderer does not require a texture or rule replacement in these
packs. Source probes and the diagnostic colour pack are separate evidence from
the final shader appearance in a normal world.

## Half-block face perimeters

A face can carry a complete Trim frame when both spans in its plane reach
4/8 of a block. The renderer measures the merged physical face before
splitting it for world texture cells. A leading lower shallow front is one
half-block band even though Minecraft draws two quarter-height pieces in
different cells. The quarter-height risers within a shallow stair and between
joined treads stay bare, including their relief. Regular half-block risers can
carry inlay.

Trim follows the exposed outline where a full block and a qualifying stair or
layer share part of an edge on the same plane. The same rule applies to front,
side, top and underside joins. Broad thin-layer faces keep their usual frame,
and the narrower rims keep their existing texture treatment. The exact outline
uses the shared native Bronze and Silver Trim tiles. Guilloche, Quatrefoil and
Rosette retain their own artwork and world texture phase.

## Treads and folds

Each shallow tread carries a closed perimeter across its width. Same-height
treads join across block boundaries. The short vertical risers stay free of
inlay and relief.

On a straight regular stair run, Trim can follow the treads and half-height
riser around their shared creases. Stair corners and matching stair-and-block
groups use a closed border on each exposed plane. Coplanar regions share one
outline, even when a stair covers part of the adjoining block face. Full stair
backs and bases retain their full-block joins, and lower shallow treads can
still connect to the matching ramp back.

Each triangular Trim ribbon keeps the same stripe width on either mesh
diagonal. This preserves the Iris texture bounds when the renderer rotates a
quad for lighting and prevents small spikes at the tread seam and corners.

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
