# Large circular column repair

Large columns use one material block with a 2×2 footprint. A base or capital is a
two-layer section; each shaft layer is a separate section. Breaking and Axiom
selection use the same section-membership function, including the stored
horizontal offsets, so adjoining columns are not merged.

Placement, removal and vertical neighbour changes schedule repair for nearby
layers on the next server tick. Resolving a layer reads at most three layers above
and below it. Repair changes only the section property of existing members: it
does not fill holes, replace other blocks, or reset base/capital styles. Components
at least four layers tall receive both ends. Short components retain complete
base/capital pairs and shafts; an unmatched decorative half becomes a shaft.

A command that removes one cell leaves a deliberately incomplete layer. Its
remaining quarters become shafts, and that layer does not join the intact runs
above and below it for base/capital classification. Every surviving member still
belongs to the same recalc discovery, so a scan counts it once, including across
chunk boundaries. Removing the entire 2×2 layer instead leaves two separate
components, which settle automatically. Neither path restores removed cells or
overwrites a replacement block. The command's processed-cell count describes
existing members inspected, not missing cells rebuilt.

Large columns also participate in `/erydon recalc`. Discovery and planning finish
before changes are applied. An unloaded edge or a component exceeding the
existing 512-cell recalc limit is left unchanged.
When part of the footprint is unloaded, the scan reports the known loaded pieces
as skipped once instead of silently dropping the column; it neither loads the
missing chunks nor applies a partial repair.

Axiom keeps its original corners and magic-selection cells. Completion is refreshed
after selection edits, restoration, and immediately before creating an operation
buffer, so removed cells do not remain in temporary section completion.

## Automated validation

Run without packaging a JAR:

```powershell
.\gradlew.bat --no-daemon --max-workers=1 --project-cache-dir .gradle/large-column-validation/project-cache -I gradle/erydon-large-column-validation.init.gradle verifyLargeColumnRepair test
```

The init script isolates build output under `.gradle/large-column-validation/build`
so another task's ordinary `clean` cannot remove it. The separate project cache
also isolates Gradle's incremental cleanup history; without it, one build can
delete another build's classes even when their output directories differ.
The required cache flag is checked before compilation. Use
`'-Perydon.largeColumnProbeHeap=768M'` to cap the headless probe while other work is
running; serialize runtime validation with other active tasks.
The Fabric launch probe invokes actual block callbacks against an in-memory world
and exits before opening a game window or save. It covers breaking every corner
of each section, deferred repair,
detached decorative sections, missing anchors, adjoining offsets, unloaded edges,
oversized recalculation, and horizontal transforms.
Listener-only single-cell and whole-layer command writes are checked at every
corner of bases, shafts and capitals, with both deferred callbacks and the staged
recalc dispatcher. Damaged columns are also checked for repeat-scan stability.

To additionally exercise actual Axiom selection classes, pass
`-Perydon.largeColumnTestMods=<paths>` with named/remapped Axiom and client-API
archives separated by the platform path separator. These optional classes are
copied into the isolated probe fixture; external mods are not initialised.

## Remaining runtime check

In a restarted development client, check base/capital and shaft breaking; Axiom
corner expansion and shrinking; and move, clone, rotate, mirror, delete and undo
for detached sections and whole columns. Include adjoining columns and an edit
across a chunk boundary. Automated in-memory checks do not establish tool/network
timing or the rendered result in a live world.

### Repeatable command check

After installing a build containing the repair, use a disposable test area and
extend an Aganite Large Circular Column to ten layers. For this example its base's
north-west corner is `(15,64,15)`, crossing four chunks. Keep the surrounding
chunks loaded and stand beside the column.

1. Run `/setblock 15 68 15 minecraft:air`.
   Exactly one quarter should remain empty. The three remaining quarters at that
   height become shafts; the four complete layers below form a new base and
   capital, and the five above do the same.
2. Stand beside the column and run `/erydon recalc radius 16`. Wait for completion.
   It should process one column with 39 existing cells and retain the hole.
   Running it again should leave the same arrangement.
3. On a fresh ten-layer column at those coordinates, run
   `/fill 15 68 15 16 68 16 minecraft:air`. The whole layer stays empty and both
   intact runs should settle without recalc. A later recalc processes two
   components containing 36 existing cells in total.
4. Also remove one base or capital quarter:
   its damaged layer and any unmatched decorative half should become shafts.

These are later live checks; no running game or save is opened by validation.
