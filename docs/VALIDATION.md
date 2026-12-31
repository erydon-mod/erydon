# Validation boundary

## Everyday builds

Run `./gradlew build` for a local build or `./gradlew check` for verification.
Gradle reuses a check's last successful result when its declared inputs and
outputs still match. For example, changing an existing CTM tile's pixels
does not rerun the tile-path check, but changing a rule or removing the tile
does. Editing a standalone JUnit test reruns the unit suite without restarting
the headless Fabric probes. Shared runtime classes, resources and dependencies
are inputs to those probes, so edits there can rerun several families.
Checks that use explicitly selected external mods, packs or a live shader
driver rerun while those options are active.

On a recognised failure, Gradle also runs related fixtures. A translation
failure runs the language regression tests. A Sodium probe failure can run
its allocation and diagnostics unit tests. The build still reports the
original failure. Use `./gradlew check --rerun-tasks` for a fresh run of
every standard check. CI uses `clean build` and runs the model geometry audit.

## Compiled geometry

Run `./gradlew verifyErydonAuthoringSurfaces` for the read-only arch, alcove,
window and surface checks. Both `check` and `auditErydonModelGeometrySafety`
include this task. The latter also checks UVs and writes diagnostic reports
under the build directory. `auditErydonModelZFighting` reports potential
contacts in individual source models. Inspect the assembled mesh, materials,
culling and neighbours before deciding which faces compete. Near contacts
and opposite faces alone do not establish a conflict.

The former repair and plan commands are retired. A changed legacy master
must have a reviewed replacement for its placed mesh, icon, derived parts
and fallback before regeneration is enabled. Keep edits out of the renderer.


See [compiled stone surfaces](SURFACE_MESHES.md) and [window meshes](WINDOW_MESHES.md) for regeneration, fallback and comparison checks.

## Coverage

`python tools/sync_catalogue_tags.py` fills missing catalogue/material/finish,
geology, form and colour members, and synchronises searchable item tags with
the block tags, including the material/style/colour namespace bridges.
`verifyCatalogueTags`, included in `check`, rejects new coverage gaps. Internal
blocks without player items are excluded from item tags; legacy aliases are
preserved. Full-block tags contain all full cubes and exclude partial shapes.
Gothic and Gothic Ornate have separate tags; Byzantine and Guilloche share
search vocabulary. Geology follows each material's plain block classification,
including its contribution to mixed weaves.

`verifyTranslations`, included in `check`, validates English, German, Spanish,
French and Japanese key coverage, format arguments, formatting codes and line
breaks. After running an older block-family generator, run
`python -B tools/sync_extra_languages.py` to synchronise French and Japanese block
names. New UI text must be translated in both locale files; the tool stops if a
new prose key or unknown block-name pattern needs attention. Use `--check` for a
read-only audit. Material names and product names keep their original spelling.

Japanese checks also reject invisible controls and non-normalized kana. The
decorative Cinzel font retains Minecraft's Unifont fallback for Japanese glyphs.
These source checks do not verify rendered glyphs, line wrapping, clipping or
readability at a particular GUI scale; Japanese still needs a separate in-game
capture. Capture the settings and help pages, the longest Gallery/finish choices,
and a mixed-material item tooltip at normal and compact GUI sizes, checking for
missing-glyph squares, truncated controls and overflowing paragraphs.

`verifyReiCatalogue` is an opt-in headless check of the complete registered
catalogue, including all 20 framed-glazing entries and setting-dependent finish
names in all five languages. It uses a 24 GB heap by default, overridable with
`-Perydon.catalogueHeap=24G`, and is separate from the standard `check` and CI
graphs because full block-state registration needs substantially more memory
than the small fixtures.

`./gradlew verifyInteractionCatalogue -Perydon.catalogueHeap=12G` exercises outline,
collision and ray shapes across every registered ERYDON state. The [interaction
review](interaction-shapes.md) describes the family-specific tests and the
disposable dedicated-server test for saved chunks and cross-border selection.

The public `build` task retains the production checks that operate only on the
current source, generated build output, or small redistributable fixtures.
These include Java tests, ID migration, CTM path and isolation checks,
texture-alias validation, Mod Menu checks, model performance checks, block showcase
structure checks, and the final JAR audit.

Stone face culling is enabled for solid stone layers, vertical layers, posts
and slices. Only faces fully covered by another supported cuboid are skipped.
Use `-Derydon.perf.stoneFaceCulling=false` on the client JVM for comparison
or with a resource pack that changes the shape of these blocks. In a Loom
client use `-Perydon.perf.stoneFaceCulling=false`. Check both halves, all
axes, wet and dry variants, and joins of unequal sizes with Themelios loaded.

`./gradlew benchmarkSynapheiaProjection` compares CTM face selection and UV
projection on the same Indigo quad buffers. It checks the output checksum and
reports median CPU time per quad. Whole-frame performance needs a client run.
Enable prepared projection with `-Perydon.perf.synapheia_projection=true` on
`runClient` or `-Derydon.perf.synapheia_projection=true` on the client JVM.
The default is off. Compare off/on/off runs in a disposable world with the same
packs, shaders and camera route. Check repeat phase and inlay alignment on
slopes, columns, coping, cornices and large spiral stairs, including joins
across chunk boundaries. Record stationary and flying frame times separately.

`./gradlew verifyShowcaseStructures` checks the Georgian and Gothic structure
files, their command footprints, assembled forms, translated signs and clear
central aisles. The older `verifyGeorgianShowcaseStructure` task runs this
same check.

To edit the architecture, change `ShowcaseLayouts`, then run the opt-in
`./gradlew generateShowcaseStructures` task. It uses the registered blocks
in a disposable local server and checks a second placement of each build.
Inspect the results in `build/showcase-gallery` before replacing the two
templates in `src/main/resources/data/erydon/structures/showcase/blocktypes`.
The server task does not overwrite source files.

The [Gothic wall checks](GOTHIC_TRACERY_WALL.md) share the gallery’s spacing controls
and landing matrix. See also [crystal casements](CASEMENT_WINDOWS.md),
[carved stone](CARVED_STONE.md) and [Gothic relief](GOTHIC_RELIEF.md) for
the corresponding model and placement checks.

`./gradlew verifyGeorgianWallGallery` builds the Georgian wall railing gallery
with registered wall items on a local dedicated server. It checks level walls,
shallow and steep flights, straight and diagonal landings, mid-flight branches,
corner stair supports, shared landings and direct junctions, nearby masonry,
and recovery of stale waterlogged states. Place a Georgian Wall above each
section of a 45° or shallow ramp just as you would on stairs. Solid ramps,
sloped framed glazing and stair sections can share a flight. The gallery also
checks these placements in all four directions and compares 23,120 pairs of
lower and upper landings in memory.

Run `./gradlew test --tests '*GeorgianWall*'` for the Bath Terrace mesh,
interaction shapes, material coverage and authored-model compatibility.
`GeorgianWallMeshTest` checks the sixteen horizontal bearings, the 34 distinct
masks at each end of a flight and all 608 assignments of two or more incoming
or outgoing flights. It measures rail coverage at bends, tees and crosses and
checks for gaps under a branch. The source face budget for a four-block bay
with both end piers and seven balusters is 1,158 before texture subdivision.
The existing pier controls determine spacing. Two immediately adjacent
cardinal piers share a shorter six-sided turning. Its two halves are tested
in all 65 combinations with at least one such neighbour. No new block states
are needed.

The placed native wall builds geometry once per local layout per resource
reload and shares it across finishes. Resource packs overriding a wall master
use the authored model path. When reviewing textures, check both directions of
a diagonal under grazing light, the sill beneath a stair landing and the top
of each crossing. Compare the native pack and Collection at the same position.

For a shallow diagonal on level ground, place the next Georgian Wall two blocks
along and one across. Leave both intervening cells clear. The gallery checks
all eight directions across chunk boundaries, including mixed finishes,
obstruction and removal, picking the rail through the gap, movement and
recalculation.

The gallery cycles all six pier settings at both ends of stairs, solid and
glazed ramps, and slab flights. It checks that a level rail meets one pier
at the joint, including straight, turned and diagonal landings, and that
switching piers off restores the ordinary post.
The playable world is in `build/georgian-wall-gallery/world`. The adjacent
`gallery-key.txt` gives teleport coordinates and `gallery-report.txt` records
the check results. Rerunning the task rebuilds these fixtures.

The restored-family geometry task no longer reads the private
`tools/main 050326` snapshot. It compares representative current components
against six small legacy blockstate fixtures under
`src/test/resources/restored-family-geometry/`.

The old cross-repository Collection-pack pilot tasks were not imported. The
Collection 32x and 64x source and deterministic packaging workflow are managed
separately, and those tasks were never part of the standard mod `build` or
`check` graph. Current native resources continue to be validated by the mod's
texture-deduplication and JAR audits.

The spiral-stair CTM source test always requires complete coverage in the
bundled core resources. It also validates any optional Collection pack roots
when those separately managed roots are present, without making them a public
source-build prerequisite.

Circular Pilasters use one native repeat rule per round-column finish. The
rule matches only the placed stone sprite; replacing the older material rule
does not replace the pilaster rule. The optional fixtures are rule trees, not
images: the stack test proves rule selection and ordered sprite IDs, not the
appearance of 32x/64x pixels.

From the repo root, export `ERYDON_CTM32` and `ERYDON_CTM64` as absolute paths
to the respective `assets/minecraft/synapheia/erydon` trees. After registration and
models land, run:

```sh
python -B tools/pilaster_metadata.py --check --integrated --packs
./gradlew verifyCatalogueTags verifyTranslations auditErydonIdMigration verifyCtmIsolation
./gradlew test --rerun-tasks --tests com.oliver.erydon.client.model.CircularPilasterCtmTest --tests com.oliver.erydon.migration.FullBlockSearchTest --tests com.oliver.erydon.client.PolishedStoneMaterialsTest
./gradlew verifyReiCatalogue -Perydon.catalogueHeap=24G
```

`CircularPilasterCtmTest` mounts each supplied rule tree above native separately.
`verifyReiCatalogue` checks the exact pilaster block/item/locale sets after real
registration. In a client, check a fresh and an aged wall run in each pack for
repeat alignment; inventory icons should retain the authored item model.

Additional model geometry tooling remains available through:

```text
./gradlew auditErydonModelGeometrySafety
```

In-game visual and lighting validation remains a release test; it is not
represented as a clean-clone CI assertion.

`verifySodiumArenaUploads`, included in `check`, exercises the actual Sodium
0.5.13 allocator through Fabric/Mixin with CPU arrays replacing graphics
commands. It verifies 20/40-byte vertex formats, multiple uploads, fragmented
arena compaction, exact storage sizes, unchanged payload bytes and the disabled
control. Unit tests cover byte-sum overflow without allocating large buffers,
misaligned inputs and rejection of changed or already-fixed renderer code.
The optional backport applies only to Sodium `0.5.13+mc1.20.1` with the original
bytecode contract; it converts pending bytes to vertices before summing them,
following [Sodium PR #3139](https://github.com/CaffeineMC/sodium/pull/3139).
This CPU check does not establish live scene FPS, driver memory consumption or
long-term stability; those require the separate restarted-client comparison.

`verifyCopingPlacement` also runs the shared-cell cornice checks. They exercise a
closed eight-edge room with multiple wall attachments and a ceiling cover in one
cell, placement-order independence, paid item consumption, partial removal,
save/load and horizontal transforms. Rendering checks retain each source part's
CTM/model state and material/AO policy, including lit covers and global AO off.
See [cornice-assemblies.md](cornice-assemblies.md) for the storage and live-preview
boundary. The fixture timing report is CPU evidence; it does not measure FPS or
prove the appearance of a CurseForge scene.

`verifyWideArches` exercises the Romanesque, Georgian, Modern and Gothic cluster
callbacks with widths one to six, mixed materials, placement inheritance,
removal and recalc. It checks taller crowns, column transitions, selectable
empty cells, all horizontal facings and reversible mirrors, plus clipped mesh
area and rotated normals. Larger arches reuse the existing registered IDs and
child models; their geometry is cached and split between owning block cells.
Automatic growth supports widths up to six; the debug stick can select a
smaller maximum for a cluster.
The probe also checks every canonical state transition and requires the compact
arch transition lookup to be active under Fabric. For a complete registration
and collision-cache startup regression check, run
`./gradlew verifyWideArches -Perydon.arch.fullStartup=true` (8 GiB heap, no window
or JAR). This exercises all 648 registered arch variants instead of only one
block per style.
The compact lookup intercepts only vanilla's dense-table allocation, allowing
FerriteCore and other replacement state initializers to retain their own lookups.
Pass `-Perydon.arch.testMods=<existing optimizer JAR>` to test a production
optimizer without installing it or packaging ERYDON. The same exhaustive state
transitions must pass, with FerriteCore's lookup initialized when it is present.
`-Perydon.arch.foreignInitializer=true` tests a separate probe-only optimizer
with a redirected lookup and a later-priority initializer, without relying on
a known mod ID. These options also work with the full startup check.
Passing an existing Continuity 3.0 JAR through `erydon.arch.testMods` exercises
its actual reload-time model map. Shared arch models retain one entry per block,
while every other registered state retains its original entry. The probe also
checks real Continuity CTM wrappers for ordinary blocks and excludes inventories;
it can run with FerriteCore too, separating JAR paths with the platform separator.
Emissive rendering still requires a live client check.
Arch model identifiers are shared per registered material, since the family
wrapper renders the supplied state at runtime. Immutable Minecraft shape caches
are shared within an exact block class when collision, sides, outline, fluid,
opacity, offset and any cached culling faces match. The probe compares every
cached field against a fresh vanilla cache across its layout cases. It compares
batched collision geometry with the original per-piece unions, including
reflections and every facing. The full startup check reports unique model and
shape counts. Romanesque and Georgian arches now have 10,272 states per finish.
Their mirror operation already selects a paired part. Only Modern and Gothic
arches need the additional reflection flag and retain 20,544 states per finish.
The probe loads both legacy flag values through the block state codec and NBT
reader for every arrangement. Authored geometry is unchanged. Commands that set
`reflected` explicitly must omit it on Romanesque and Georgian arches.

The default `verifyWideArches` run also rebuilds every state of paired Georgian
walls, Ektabrons, alcoves, coffered ceilings, arch windows, columns and circular
pilasters. It verifies owner identity and checks shared property maps when the
vanilla initializer is active. It compares Georgian alcove crests and all
82 saved layouts of a decorated Georgian ceiling against fresh vanilla caches.
It checks reuse across materials, light levels and finishes, and keeps
waterlogged states separate. This check also runs with `erydon.arch.testMods`.
Texture phase, lighting, shader relief and Axiom's live preview still require
the restarted-client visual check.

`verifyAlcoveTransforms` checks Gothic and Georgian alcoves through Minecraft's
actual block-state transform entry points under Fabric. It covers widths one to
three, both flip/rotation orders, and the resulting whole-cluster shape bounds,
without opening a game window or world. The task runs as part of `check`.
An optional `erydon.alcoveTestMods` Gradle property accepts locally remapped Axiom
and dependency JAR paths, separated by the platform path separator, to exercise
the Move Builder Tool's actual region transformations instead.

`verifyCopingPlacement` checks 135 registered coping variants, 148 reciprocal
joins across profiles/facings/offset owners, and 63 placement/transform/water/raycast
cases without a game window. It also compares 200 standard, shallow and steep
slope states with their rendered surfaces at 1,024 points per state, accepting
only the existing voxel-step precision of the outline/collision approximations.
The coping unit tests additionally compare the shared mitre cross sections and
CTM coverage when an older Collection pack replaces the base material rules.
The same probe exercises REI's actual mixed-in text cache for the complete player
catalogue, including standard-finish synonyms and their alternate-finish exclusions.
It checks unsupported coping retention and single-box particle bounds, and replays
coping geometry through Fabric's real mesh encoder/decoder to verify that authored
CTM planes survive cached lighting normals and all four facings.

`verifyLargeColumnMeshes` checks the prepared large-column meshes, actual Fabric emission,
cached Axiom views, texture phase, source-profile bounds and section repair without
opening a game window. It also exercises the real Indium/Iris normal handoff while
preserving inlay and cornice material payloads. This probe runs as part of `check`.

`verifyColumnMeshNormals` runs the woven normal/tangent renderer-hook checks independently.
The full mesh probe also checks actual Iris tangent frames across both vertex
orders, native and Synapheia atlas scales, and chunk-edge positions. Raw encoder
negative controls reproduce the missing and inconsistent frames, while uniform
sky and real-gradient controls exercise the selected lighting policy. The actual
woven lighting path must also match independent closed-form world-light fields,
with continuous shared vertices at positive and negative chunk boundaries.
Darkness, full sky, roofed torchlight, authored light and emissive controls guard
against hiding seams with full-bright rendering; untagged draws retain native
lighting. The light-sample count is bounded per mesh emission.
The deterministic asset check is `python -B tools/generate_large_column_meshes.py --check`;
install the pinned tooling dependencies from `requirements.txt` first. These checks
do not establish in-game lighting, shader appearance or FPS; those remain live checks.

The standalone large-column probe runs with
`-I gradle/erydon-large-column-validation.init.gradle verifyLargeColumnRepair`.
The optional `erydon.largeColumnTestMods` property accepts named/remapped Axiom
and client API JAR paths. With Axiom 5.4.2, it checks the actual selection, corner,
shrink, restore, reset and operation entry points, including every cell of each
capital style before deferred section repair. No game window or mod JAR is created.

The framed-glazing probes run with
`-I gradle/erydon-glazing-validation.init.gradle verifyGlazingSlopes verifyGlazingSlopesServer`.
They check smooth triangular meshes, automatic inner/outer corners, placement,
collision and selection shapes, and the permanent Vertical Diagonal aliases under
Fabric on both client and server. Outputs stay in the isolated Gradle validation
directory; no game window, world or mod JAR is created.

### Shallow stairs

Run `./gradlew verifyShallowStairShapes test --tests '*ShallowStair*'` for
placement, mirroring, selection, collision, material coverage and the baked
geometry. Set `ERYDON_SHALLOW_STAIR_PACK` to a Collection ZIP to exercise its
active resource stack alongside the native assets. Use `--rerun` on the
`test` task when changing the pack alone.

For Trim and patterned inlay on Windows, run `./gradlew verifyCopingPlacement`
to prepare the launcher classpath, then `python -B tools/audit_trim_connectivity.py`
and `python -B tools/run_trim_connectivity_checks.py`. The audit accepts
`--pack <zip>`. The Fabric checks exercise the actual stair faces, including
the joins across block heights and the ends of partially touching side walls.

The JSON templates still identify each material and rotation. The placed and
inventory models use the exterior in `ShallowStairGeometry`. Counting cuboids
in the templates alone will measure the old shape. The bottom section runs
from −8 to 0 sixteenths and the top from 0 to 8. The next bottom begins one
block higher, at 8. Both uphill ends must match a half slab exactly.
The straight underside must be one quad. A corner uses
two triangles with a shared inlay pattern across the diagonal.

For a visual check, build a three-wide flight at least four blocks long.
Alternate bottom and top sections, rising one block after each pair. Look
up from both ends at plain, Trim and patterned metal finishes. Check both
joins for missing faces and interior borders. Repeat with left and right
inner and outer corners, then compare the placed and inventory models.

For a FerriteCore compatibility check, load the stairs with `modelSides`
enabled and check the log for `Unable to bake model` on `_stairs_shallow_`
IDs. FerriteCore 6.0.1 replaces all six entries in the face map when
`BasicBakedModel` is constructed. Each model needs a writable map of its
own. The underlying quad lists can stay shared and immutable.

### Gothic Windows with FerriteCore and chunk saves with Lithium

Run `./gradlew test --tests '*WindowGothicBakedModelTest' --tests '*LithiumSavePaletteTest' verifyGothicWindows verifySavePaletteCap`.
Set `ERYDON_LITHIUM_TEST_JAR` to Lithium 0.11.4 for Fabric 1.20.1 to include
the check against its serializer bytecode. That variable only supplies the
JUnit fixture. The Gradle probes exercise the ordinary Minecraft path.

For integration checks, repeat the window and palette probes in disposable
Fabric directories with FerriteCore 6.0.1 and Lithium 0.11.4. Put the probe
metadata directory on the Java classpath. Pass only the two mod JARs in
`fabric.addMods` when using Loom's `fabric.remapClasspathFile`. Set
`java.awt.headless=true` for these pre-launch probes.

Keep FerriteCore's `modelSides` enabled. Expect 768 Gothic render cases
and 192 editor cases, with both glass styles. Compare `palette-report.txt`
with `erydon.perf.save_palette_cap` off and on, then with the cap on and
`mixin.chunk.serialization=false` in the test's `config/lithium.properties`.
All seven hashes must match the ordinary path. The repeated 20-bit IDs
check the order of the compacted values. The 24-bit case must allocate
less than 32 MiB with the cap on, including Lithium's lookup storage.

### Axiom copy, rotate, paste and undo for ERYDON and Daedalon

The launcher runs from the ERYDON checkout and requires a Java 17 JDK, Python
with `nbtlib`, the matching Daedalon 1.20.1 checkout and a local Axiom JAR.

```console
python -B tools/verify_axiom_registry.py --axiom "/path/to/Axiom-6.1.5-for-MC1.20.1.jar" --daedalon "../daedalon-fabric-mc1.20.1" --pass undo
python -B tools/verify_axiom_registry.py --axiom "/path/to/Axiom-6.2.0-for-MC1.20.1.jar" --daedalon "../daedalon-fabric-mc1.20.1" --pass undo
```

The launcher builds both projects' classes and opens the disposable creative
world `Axiom Catalogue Audit` under `build/axiom-registry-audit`. The `undo` pass
runs the installed editor's fill and undo operations in a separate world. Both
permission cases restore the blocks at all eight positions. Authored controls
return only when the audit client can request block data.

Use `--pass audit` for the full selection, clipboard, placement and history
checks. Omit `--pass` to also compare the stored cells with the pre-close snapshot
and reopen the save in a second client to verify the cells and authored settings
after the mods' chunk-load repairs. Clients close automatically. The command
returns a nonzero exit code on failure. Allow sufficient memory for both complete
mod catalogues. `--heap` adjusts the 21 GiB maximum.

The per-version results directory contains `registrations.tsv`, the state
manifest and the audit and reload failure lists. Every live registration in
both namespaces receives a default and an asymmetric sample where distinct.
Every property value is exercised separately for each implementation and state
schema. The quarter-turn oracle checks individual directions, connection slots
and footprint offsets independently of the four-turn identity. Complete
multi-block structures, helper ownership, block-entity data, overwritten
editing settings and chunk boundaries have additional placed-world checks.
Wet and dry large Louterions keep all thirteen owned helper cells. Four
intentionally ownerless Louterion helpers in the isolated registry samples
must release their water or air during normal chunk loading. The raw region
check still requires those four original states to have been saved exactly.
Use `--pass reload` to repeat the reopen check on the same world.
