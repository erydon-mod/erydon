# High polish and glazing shader compatibility

ERYDON identifies the Complementary shader family from its properties and checks
the actual shader code. An unfamiliar release fingerprint does not disable the
adapters. Each dimension must pass a complete terrain/deferred/glass source
preflight before its reflection programs are changed. The CTM-POM and metal
adapters retain their separate source checks. Reserved block/tag material IDs
are checked before Iris reads programs.

## Choosing settings

Both Unbound and Reimagined r5.10.1 support the tested material features.
Choose LabPBR in the shader's resource pack settings for ERYDON finishes,
glazing, metals and recessed inlays. The default integrated materials keep
the pack's own surface response. Enable world-space reflections for stationary
glass smoothing on compatible releases. Coloured lighting and column
reflections also depend on the corresponding shader options.

## Audited profiles

| Release | Unbound polish/glazing/POM | Reimagined polish/glazing/POM | Enhanced metals in inspected ZIPs |
| --- | --- | --- | --- |
| r5.5, r5.5.1 | CTM-POM only | CTM-POM only | Native |
| r5.6, r5.6.1 | Supported source profile | Supported source profile | Supported |
| r5.7, r5.7.1 | Supported source profile | Supported source profile | Supported |
| r5.8, r5.8.1 | Supported source profile | Supported source profile | Supported |
| r5.9_dev2 | Supported source profile | No reference ZIP inspected | Native at previous audit |
| r5.9_dev5 | Supported source profile | No reference ZIP inspected | Supported |
| r5.9, r5.9.1, r5.9.2, r5.9.3 | Supported source profile | Supported source profile | Supported |
| r5.9.4_dev1 | Supported; shares r5.9.3 properties | No reference ZIP inspected | Supported |
| r5.10_dev2 | Supported source profile | No reference ZIP inspected | Supported |
| r5.10_dev3 | No reference ZIP inspected | Supported source profile | Supported |
| r5.10_dev6 | Supported source profile | No reference ZIP inspected | Supported |
| r5.10 | Supported source profile | Supported source profile | Supported |
| r5.10.1 | Supported source profile | Supported source profile | Supported |
| r5.11_dev1 | Supported source profile | No reference ZIP inspected | Supported |

This table records inspected reference releases. Newer Complementary releases
and modified properties are attempted automatically when the shader-family and
program-source checks pass. Audited fingerprints remain diagnostic information;
they are not a release whitelist. Style defaults are kept intact. Incompatible
or incomplete shader code and material-ID collisions retain native rendering.
r5.5.1 has incompatible deferred/glass and metal contracts. The log distinguishes
audited releases, structurally recognised profiles and failed source preflights.
The enhanced metal pipeline checks all eight required programs together.
The earlier reflection filter in r5.6.1 and r5.8.1 can reuse its reconstructed
view position. These releases retain native glass reflection timing. The
r5.11_dev1 filter checks the normal and colour contributions together and
retains the centre sample if all neighbouring samples are rejected.

When present, the separate cutout terrain program is checked independently
and retains its own name and alpha test. It cannot certify the solid terrain
program. Packed coloured-light writes require both matching lighting stages
and the expected packing helpers. Unknown layouts keep the native path for
the affected feature.

## Optional terrain optimisation

For local performance testing with Iris 1.7.6 and Sodium 0.5.13, set
`experimentalTerrain=true` in the instance's
`config/erydon-complementary.properties` and restart. Set it to false to
restore the existing measured profiles. The Java argument
`-Derydon.experimental.complementaryTerrain=true` or `false` takes priority.
Daedalon reads the same setting for its independent compact triangle checks.
Each mod can use the switch on its own.

With LabPBR, ERYDON can skip metal and inlay calculations for sections of
solid terrain where every vertex has an empty material lookup. This requires
the current atlas, the packed midpoint format and the checked lookup and
material code. The original and specialised programs must still match their
prepared sources exactly after linking. The r5.11 camera history buffer is
accepted only with matching read-only declarations, layout and bindings.
Metal, uncertain ranges and unsupported passes keep the stock program.

On 2026-12-17 the two LabPBR configurations passed source selection in all
three dimensions on Unbound and Reimagined r5.6 through r5.10.1, and Unbound
r5.10_dev6 and r5.11_dev1. Integrated materials and older releases without
the enhanced metal program skip this optimisation. Changes to the shader
settings or other mods can also cause fallback. Check the client log for
“Ordinary stone is using the verified terrain shader” to confirm a real draw.
An eligibility message alone only confirms the first check.

The program check accepts Complementary's listed POM distances from 16 to
1024. It compares the fade calculation with a common distance for the source
check only. Both compiled programs retain the selected value.

All 156 eligible source pairs passed the driver link and state checks.
Unbound r5.10.1 and r5.11_dev1 also used this path in a disposable 1.20.1
world with the 64× pack. The short combined test with Daedalon does not
establish a separate speed gain for either mod.

For regression tests, `ERYDON_CU_TERRAIN_DIR` can point at directories of
post-Iris SOLID `gbuffers_terrain.vsh` and `gbuffers_terrain.fsh` pairs. Include
the expected `ordinary.fsh` alongside each positive pair. Leave it absent for
negative cases. Run `OrdinaryTerrainRouteTest` and set
`ERYDON_CU_GL_VALIDATE=true` for `LinkedTerrainStateTest`. Keep all captured
third-party shader sources outside the repository.

## Retained controls and rendering

Use labPBR/custom resource-pack materials. High polish remains restart-bound;
stone finishes, glazing and two-way controls remain independent. Glazing keeps
its tint and 50% reflection floor independently of pane alpha; the metallic
two-way coating keeps its 90% floor. Frame finishes, Gloss covers, grout,
authored metal channels and height maps retain their existing handling.

Daedalon's published form-first Spartan statue IDs use the same per-stone
Honed, Polished or Ganosis preference as its other fresh stone sculptures.
Their registry IDs stay unchanged; aged, bronze, silver and white finishes
remain outside the configurable stone-finish selection.

The adapters change shader strings in memory only. They add no reflection pass,
pane geometry or glass texture samples. Native CTM resources and Collection
textures are unchanged. Circular-column reflections still depend on the pack
providing its optional world-space voxelizer; older profiles may only provide
screen-space reflections.

## Stationary glass reflections

On supported Complementary world-space reflection profiles, ERYDON smooths
reflected scenery on glazing and the outward two-way coating while the camera
is still. The view through the window, the reflection strength and the pane
tint keep their existing calculations. A moving object in the reflection can
take a moment to settle. Camera translation, turning or zooming immediately
uses the current reflection.

The adapter checks both shader stages after the shared metal pipeline passes
preflight. The glass pass marks ordinary panes and coatings separately with
material values 246 and 247. The composite pass checks the previous surface
normal and a depth-dependent tag in the existing signed normal buffer.
It averages reflected colour weighted by hit confidence, including misses,
with a 150 ms half-life. This uses up to two history reads for matching
stationary glass pixels and adds no reflection ray, render pass or buffer.
Screen-space-only profiles and unmatched shader layouts keep their previous
behaviour.

For a visual check, face a row of Gothic Windows with reflected columns in
front of a brightly lit room. Hold still, then walk, turn and zoom. Repeat
with clear, tinted and two-way glass on both sides. Check for flashes, trails
and changes to the visible room or the leading. Confirm the log reports
“Stationary glass reflection smoothing enabled” for the active dimension.
Driver tests do not establish in-world appearance or frame times.

Source preflight is separate from driver compilation. If adapted source passes
the structural checks but later fails to compile or link, normal Iris shader
error handling applies; ERYDON does not retry the native program automatically.

## Recessed inlays and reflection filtering

For the verified inlay helper, the terrain shader selects the final UV and
gradients before reading the specular map once. Coverage above 0.999 uses the
metal floor. Partial coverage and groove walls retain the stone sample. The
stone normal still supplies the original shadow height in every case.

The ordinary terrain renderer checks exact compiled shader hashes. ERYDON keeps
the original include for `ComplementaryUnbound_r5.10_dev6.zip` and when Iris
cannot identify the selected pack. This decision is shared by source preflight
and program construction. An unrecognised inlay helper also keeps the original
implementation. Recheck the numerical fixtures and both terrain sources before
updating the helper fingerprint.

In the spatial reflection filter, the pack's existing surface-normal test can
reject a tap before ERYDON reads the nearest material tag. This reordering
requires the exact adjacent rejection test. Other supported layouts keep the
original order. The low-sampler path, reflection weights, history checks and
centre fallback stay unchanged.

## Reproduce source validation

Set `ERYDON_CU_TEST_SHADER` to one reference ZIP, `ERYDON_CU_TEST_SHADER_DIR` to
a directory of reference ZIPs, or `ERYDON_CU_TEST_SHADER_LIST` to a list separated
by the host's path separator (`;` on Windows, `:` on Linux). Archives are read
only and are not redistributed by the tests. Set `ERYDON_CU_GL_VALIDATE=true`
to enable the separate invisible OpenGL driver compiler.

```powershell
.\gradlew.bat --no-daemon test --tests '*ComplementaryCompatibilityMatrixTest' --tests '*HighPolishShaderAdapterTest' --tests '*GlazingReflection*' verifyHighPolishMixinLaunch
```

To exercise both inlay sources and the spatial filter, select a single
metal-compatible reference ZIP such as Unbound r5.9.3. Leave the directory and
list variables unset for these focused tests. The numerical tests require an
OpenGL context.

```powershell
.\gradlew.bat --no-daemon test --tests '*MetallicShaderAdapterTest' --tests '*MetallicShaderPackTest' --tests '*MetalShaderNumericalTest' --tests '*MetalReflectionFilterTest' --tests '*OrdinaryTerrainRouteTest'
```

The matrix covers all three dimensions, combined CTM-POM/polish/metal programs,
POM on/off, filtering and normal-strength variants, glazing and two-way
response, optional column voxelization, unknown edits and the r5.5.1 fallback.
The matrix also checks the installed reflection preset and the capture preset
with world-space reflections disabled, alongside the original POM/filter variants.
Unit tests also cover missing/ambiguous programs, material-ID collisions and
shader reloads. The Fabric pre-launch probe verifies the actual woven Iris
constructor order without starting Minecraft or producing a JAR.

On 2026-12-17, Iris pre-launch checks covered 126 program sets across three
dimensions, three settings and 14 archives. These included both styles of
r5.5.1, r5.6.1, r5.8.1, r5.9.3, r5.10 and r5.10.1, plus Unbound r5.10_dev6
and r5.11_dev1. With the reflection preset, the ten public archives from
r5.6.1 onwards passed driver compilation and linking across all three
dimensions. The two r5.5.1 archives passed 42 driver links with native
finishes and metals, CTM-POM and the available Collection integrations.
They lack the separate composite1 stage required for enhanced metals.
The two development archives also passed 255 program pairs across five
settings, including the additional cutout program where present. These
checks cover shader construction and linking. The two terrain comparisons
above leave the full material review and repeat timing in a representative
world open.

On 2026-11-17 the installed Unbound r5.10_dev6 archive passed 120 combined
program pairs through Iris parsing and NVIDIA driver compilation/linking across
all three dimensions and five settings combinations. The matrix deliberately
used an unfamiliar properties fingerprint and derived admission through the
same family and source checks as runtime. The focused run completed 212 tests
with no failures and one optional Bliss-archive check skipped. These are source
and compiler checks; the updated client has not received in-world visual
acceptance.

On 2026-10-09 the twelve reference ZIPs passed 480 vertex/fragment program pairs
through Iris preprocessing, AST parsing, Iris's renderer transformation and
NVIDIA driver compilation/linking. The two r5.5.1 ZIPs were rejected without
runtime shader changes. The production adapters still repeat their source
checks for the player's actual shader settings; this matrix does not certify
every optional shader feature or third-party modification.

On 2026-10-10 the four environment reference ZIPs (Reimagined r5.10_dev3 and
Unbound r5.10_dev2, r5.9_dev5 and r5.9.4_dev1) passed 384 combined program pairs
through the same NVIDIA compiler/linker, including both installed and
screen-space-only capture presets. All eight metal programs passed source
preflight in each case. The focused suite passed 40 tests without skips or
failures, and the Fabric/Iris pre-launch probe verified Gloss/Matte cover
classification and native light transport. These checks confirm source
compatibility; live user acceptance is recorded separately below.

## Live visual acceptance

On 2026-10-12, the user confirmed bronze inlays, Bronze Gloss covers and glazing
were checked and approved in the current client. Their appearance is accepted
for the performance changes. This approval does not certify every shader release,
optional setting or third-party modification.

Compiler and pre-launch checks do not prove the appearance in a world. For future
shader profiles or rendering changes, compare
Honed/Polished/Ganosis, tinted/clear glazing, frame finishes, two-way glass, Gloss
covers and patterned CTM-POM joins in a separately authorized client. Inspect
reflection opacity and world texture phase across joins and all four facings.
No active capture profile, protected instance, save or player configuration is
changed by this source validation.

The earlier horizontal striation in stacked glazing was investigated separately;
its cause was not established. The current glazing appearance was approved on
2026-10-12. The capture subject uses ordinary `PaneBlock` connection flags,
vanilla pane templates, a uniform tinted surface texture and fully transparent
edge texture. The inspected Collection pack does not replace those textures;
the built-in glazing override supplies specular maps only. The compatibility
gate explains missing enhanced reflections but does not establish the source
of periodic bands. No pane geometry, texture, culling or shader response
coefficient was changed to address them.

## Cover and two-way mirror environment comparison

The 2026-10-10 comparison found an unrecognized Reimagined r5.10_dev3
properties fingerprint in the affected client. That gate disabled the shared
polish/glazing classification, including all Gloss covers and two-way windows.
Its exact fingerprint is now recognized; program-source preflight remains required.

The installed shader adapters, cover/glazing assets and enabled client controls
matched the working development environment. Supported Unbound capture runs
passed program preflight and classified block states, so the fingerprint gate
does not explain their reported appearance. Capture settings disabled world-space
reflections while the development settings enabled them. Screen-space-only
reflections can miss geometry outside the camera view, but this difference does
not disable the mirror coating and has not been established as the cause by a
matched in-world comparison. No client settings or worlds were changed.
