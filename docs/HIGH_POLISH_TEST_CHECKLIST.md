# High polish and architectural fixes: test checklist

Current visual acceptance (2026-10-12): the user checked and approved bronze
inlays, Bronze Gloss covers and glazing in the current client. The checklist
below remains available for future rendering changes and shader profiles.

Use a separately authorized development client with a profile from the
[audited shader matrix](HIGH_POLISH_SHADER_COMPATIBILITY.md), labPBR and your usual Collection pack. Full
Minecraft restarts are required after saving finish or glass settings. No test
JAR was produced.

## Current follow-up checks (25 September)

- Circular ERYDON columns: with Complementary's world-space reflections enabled,
  check that a circular column appears in a nearby Ganosis-finish stone surface.
  Its reflected silhouette is deliberately a square-block approximation; the
  visible column, collision and voxel-light behaviour remain unchanged.
- Medium alcoves: Georgian and Gothic two-wide side walls are 30% thicker
  inward. Check the roof joins, all four facings and collision; one- and
  three-wide alcoves should retain their existing dimensions.
- Axiom: rotate Romanesque, Modern and Gothic arches and Arch Windows through
  90/180/270 degrees, then mirror along each horizontal axis. Include in-place
  overlapping edits, mixed arch materials, open windows and two-way glass.
  Check left/right pieces, undo/redo, further placement and recalc.
- On ordinary and overlay multiface layers, sneak-right-click a face, edge or
  centre handle with the same item to thicken all covered faces by one eighth.
  At thicknesses one through eight, right-click normally to add a missing face.
  Repeat with a copied Axiom stack and a waterlogged layer.
- Hold a matching horizontal slice, vertical slice or post and sneak-right-click
  the placed piece from each side, including its edges. Each click should add one
  eighth up to a full block and preserve its orientation and waterlogging.
  With an ordinary click, slices should thicken from the top or bottom and posts
  from any side.
- Inlay slopes: join standard, shallow, steep and vertical hypotenuses where
  their physical edges meet, including a continuation one block up/down.
  Check straight/corner and inverted variants; separate edges must keep a border.
- Bliss/Noble: retest POM with the corrected maps supplied by the project.
  An obsolete overlay test pack was overriding the IDEA maps and has been
  deselected. No replacement resource pack is needed for this check.
- Shared stone finishes: compare Themelios plain Imperium, ERYDON plain
  Imperium and ERYDON bronze-trim Imperium with Inlays set to Inherit. The
  original mismatch was a Themelios block excluded from the finish controls.
  Repeat Honed, Polished and Ganosis, plus the master-off setting, after restarts.
  Themelios shapes and Daedalon stone decor now follow the same 27 material
  choices; include a Daedalon statue/capital and another shared stone family.
  Check pattern overrides on Themelios herringbone/weave/inlays and all three
  texture resolutions. Aged/rough stone and bronze sculptures remain unchanged.

The new 27 September metal revision awaits user visual testing.
Earlier visual approvals include the Gothic arch sliver repair, slices,
Mod Menu, stronger metal treatment, both Complementary styles, two-way glass
and the latest high-polish performance trial. The items above are new checks.

## 1. Three stone finishes

Cover enum review (2026-10-09): with supported Complementary, compare Matte and
Gloss on White, Black, Bronze and Silver covers, both sizes and all six attachment
faces. White/Black Gloss should match Ganosis stone's sharp reflections; Bronze
Gloss should retain strong coloured metallic reflections and authored smoothness,
with dark marble detail visible in the matched diagnostic scene. Silver + Gloss should
match the outward two-way mirror coating, including a dark reflected scene.
Check Off/Dim/Bright light states, clustered extensions and waterlogging. Turn
the stone/glazing/two-way preferences off and restart: cover Gloss should still
work. Toggle the shader's reflection blur and check that Silver stays reflective.
Compare Bronze Gloss against the earlier metal response with WSR both off and on;
check reflected-pattern sharpness while still and moving. Check Gloss coffered-ceiling
insets too. Matte Silver/Bronze should retain their
soft sheen without a dark square at the central owner block, with WSR and player
reflections enabled. Walk sideways to distinguish any real scene reflection from
fixed false geometry. Test isolated 3x3 covers and joined panels on all six faces;
White/Black matte and non-Complementary rendering retain their previous appearance. Automated shader/material checks do not replace this
restarted-client visual review.

- In Mods > ERYDON > Configure > High polish, enable the master. Compare the
  same Glacium wall and Gothic/Georgian alcove view at Honed, Polished and Ganosis,
  restarting each time and keeping the camera, time, weather and shader settings
  fixed. Honed should soften reflections, Polished should sharpen them, and
  Ganosis should make them stronger. Ganosis uses a 50% floor; Polished adds no
  reflection boost. These coefficients do not specify final screen brightness.
- Test the All: Honed / All: Polished / All: Ganosis presets. They reset pattern
  overrides to Inherit and preserve glass preferences. Small windows may omit
  the presets while retaining per-stone controls and paging.
- Set different finishes on Glacium and Portorium; only the chosen material
  should change. Compare full blocks, slabs, stairs, slopes, arches, columns,
  walls and window frames at matching angles.
- Test Herringbone, Weave and Inlays at Inherit, Honed, Polished and Ganosis.
  Inherit follows the main stone choice. Weaves follow their first named stone
  (Glacium-Nerium follows Glacium). The stone grid should show Mixed when needed.
- Repeat Kelastrion, Latmion and Psamatheon at all three levels with native 16x,
  Collection 32x and Collection 64x. They use their original specular maps now;
  CU selects smoothness directly. Polished and Ganosis should no longer depend
  on a separate replacement map. Grout and normal/height detail must remain.
- Check aged, ashlar, hewn, rusticated, rock and Diaphanes controls alongside
  the samples. These stone finishes should remain unchanged.
- Turn the master off and restart: eligible stone should use Honed in CU and
  glass enhancements should turn off. Re-enabling restores saved stone choices.
- Existing true/on preferences should load as Ganosis; false/off as Honed.
  Swap suggestions and success messages should use the active plain finish.
  Honed, Polished, Ganosis and the old plain material names must all remain
  accepted command aliases without changing block IDs.

## 2. Metallic details, connected textures and depth

- Compare bronze and silver Trim, Guilloche, Quatrefoil and Rosette on walls,
  floors, slabs, stairs and slopes. Include the one-pixel 64x Rosette and
  Striatus/Nerium bronze weave. The shared conductor response replaces the old
  85% reflection floor and 20% texture-preservation boost. Expect broader glints,
  continuous fine detail and less abrupt dark/bright contrast; judge the result
  in sunlight, an interior lit mainly by blocks, and a mixed-light doorway.
- Include glossy and matte metal covers, light frames/brackets (lights both on
  and off) and Daedalon bronze decoration. Matte covers must remain rougher;
  emitted light, tinted glazing and the approved two-way coating must keep
  their existing behavior. Compare native 16x, Collection 32x and 64x.
- Approach and move away slowly, then view at grazing angles. Check thin lines
  while still and moving: watch for shimmering, crawling coverage, reflection
  smearing onto adjacent stone, lost joins or excessive flattening of detail.
  Normal-map strength zero disables the additional bevel; compare the normal
  settings you use, including 120 and 200, without treating global strength as
  the fix. Embedded patterns and solid metal should retain their authored relief.
- With POM enabled, view the shared inlay at a shallow angle from both sides.
  The metal should sit in a clearly recessed groove, with stone sidewalls and
  the original narrow aperture. Look for black holes, clipped metal floors,
  raised lettering, floating edges, or the wrong stone tile inside a groove.
  Repeat across CTM joins, on slopes, and with POM or normal mapping disabled to
  check the flush fallback. Restart IDEA's client for the vertex-transport change
  before testing.
- Check all six faces while moving the camera. Look for flicker, disappearing
  overlays, sorting through stone or detached edges. Include triangular slope
  sides, rotated/inverted slopes and a resource reload.
- Compare stone under inlays with the matching plain stone under the same light.
  Their selected finish should match. Metal should remain visible at every
  stone finish, including Honed and master Off.
- Check herringbone and weave depth at shallow angles with Collection 32x/64x,
  especially grout at CTM seams. Native 16x patterned height maps are flat;
  the metal adapter recovers only the verified native bronze/grout pair mask;
  it does not add height.
- Check alcove recessed backs and the narrow strip above the Gothic apex
  against adjacent blocks, in all facings and before/after F3+T. Marble texture
  phase must remain continuous across seams.

## 3. Glass and the approved two-way mirror

- Keep the master on and compare ordinary Crystal, Silver, Bronze and Tinted
  glazing with its switch on/off after restart. Include panes, full blocks,
  vertical layers, framed slopes and both window families, open and closed.
  Transparency and glass colour should remain correct.
- On Arch and French Georgian Windows, select two_way with the debug stick.
  The approved CU exterior mirror keeps its 90% target. Test all facings, wide
  windows, both Georgian hinges and opened wings; the inside should stay glass.
- Change the surrounding stone between Honed, Polished and Ganosis while leaving
  Two-way glass enabled. The exterior mirror should remain equally strong.
- Toggle Two-way glass independently of ordinary glazing, then restart. Off
  restores the ordinary coating response without deleting the two_way mode.
  Extend/recalculate the window and verify its mode and exterior side survive.

## 4. Opaque stone, lighting and water

- Place two stone walls facing each other. Each should appear in the other's
  CU reflection where the shader can see it. Put light behind full overlay
  blocks and compare with plain blocks: both must block light normally.
- Submerge plain Glacium plus overlay slabs/slopes. Include waterlogged shapes,
  flowing water, the waterline, chunk boundaries, and water touching only an
  edge or corner. Check for missing-looking faces or a mixed finish at the pool
  perimeter. Wet and dry stone use the same opaque path.

## 5. Menu and persistence

- Inspect usual and smaller GUI scales: four stone buttons per row where space
  permits, readable finish labels, well-spaced logo, and room below Save/Cancel.
  Stone buttons should show their gallery texture at the correct proportions.
- Master Off should dim saved stone/glass choices without erasing them. Selected
  Stones/Glass and gallery tabs retain the metal frame; unselected tabs do not.
- Check page arrows, wheel scrolling and keyboard navigation. Visit a stone,
  return to the grid and switch tabs without losing unsaved choices.
- Cancel must discard edits; Save must retain them on restart. Saving tooltip
  options must not reset polish. Saving in-world, F3+T or rejoining must not
  apply new finish choices before a full restart.

## 6. Architectural regressions

- Inspect one-, two- and three-wide Gothic and Georgian alcoves from above and
  below. Check side-to-dome joins, crown holes, small triangles above the arch,
  top-surface artefacts and all facings.
- Inspect both Arch Window corner roofs for the formerly see-through stripe.
- Check both Gothic arch lighting slivers in daylight and a dark room lit by
  blocks, from both sides, with shaders on/off. Check for gaps or overlapping faces.
  In particular, check a three-wide opening at least two blocks tall: its long
  corner gap filler now belongs to the upper row, with its exposed world position
  unchanged. The removed lower overlap is covered on both sides by an existing
  curved panel; this correction was visually approved and remains a regression check.
- With Axiom, rotate a Georgian wall by 90/180/270 degrees and mirror it along
  each horizontal axis. Include straight, corner and diagonal sections. Compare
  joins and piers with a normally placed wall; check undo, further edits and recalc.
- With Axiom, yaw-rotate horizontal and vertical slices by 90/180/270 degrees,
  then mirror along X and Z. Include all eight thicknesses, each corner, top/bottom
  horizontal slices and waterlogged examples. Vertical slices should reflect into
  the matching corner. Flip horizontal slices upside down along Y and check that
  top/bottom swaps; flipping twice and undo/redo should restore the original state.
  Slice families, materials and thicknesses must stay unchanged.

## 7. Performance and shader switching

- Compare the same small sample, then a large facade at Honed/Polished/Ganosis.
  Keep camera, render distance, weather, time and shader settings fixed. Compare
  standing still, turning, walking past it and loading its chunks.
- Repeat with shaders off. Check sustained FPS, frame-time spikes, chunk-loading
  delays and visible sorting errors. The metal lookup adds bounded texture
  reads, recessed overlays add bounded local height/shadow traces, and the
  material buffer now uses RGBA16 for independent roughness. It adds no draw
  pass, environment reflection ray, face or fluid-neighbour scan. Measure scene
  performance and memory; see the costs in `METAL_RENDERING.md`.
- Reload/switch shaders and visit all three dimensions. Check CTM, large spiral
  stairs, patterned depth, inlays, glazing and two-way mirrors afterward.
- Compare both Complementary r5.9.3 styles with labPBR enabled. Their default
  visual styles differ, but both should receive the same material treatment.
  The macOS/Distant Horizons low-sampler profile retains CU's ordinary texture
  preservation so the patch does not add a sampler on that constrained path.
- Bliss/Noble finish adapters remain deferred; their native materials should
  remain. With POM enabled, check bronze and silver in all four overlay motifs
  on full blocks, slabs and slope sides. The surface-height correction should
  keep metal visible at close and grazing angles without removing its bevel
  lighting. Compare Complementary Unbound/Reimagined for retained shine and no
  flicker, with high polish both on and off. Underlying patterned/rough stone
  should retain its height effect. Include native, Collection 32x and 64x.
- The previously inspected CurseForge world also had incompatible saved
  heightmaps for its taller-world datapack. Separate server loading from client
  meshing when profiling; preserve the world and datapack.

For reports, include the material/shape, facing, saved finish, restart status,
shader/pack selection and screenshot. See POLISH_MATERIAL_AND_SHADER_REVIEW.md
for the implementation and HIGH_POLISH_REFLECTION_INVESTIGATION.md for history.

Stone catalogue names use the active finish as a suffix: `(Honed)`, `(Polished)`
or `(Ganosis)`. Ganosis is the mirror finish; saved `mirror` configuration values
and old Mirror command spellings remain compatible. Check plain stone,
Herringbone, Weave and Inlays separately, including material-specific overrides,
two-material weaves and master Off. Fixed aged/ashlar/hewn/rusticated/Rock finishes,
metal descriptions and two-way glass names must remain unchanged.
