# Synapheia CTM architecture

Synapheia is ERYDON's built-in connected-texture engine. Continuity is not
required or bundled.

## Rule discovery

At reload, ERYDON asks Minecraft for the winning `.properties` files under
`assets/minecraft/synapheia/erydon/`. Themelios has its own sibling directory.
Neither engine discovers rules in `optifine/ctm` or `mcpatcher/ctm`. The
terrain loader, shader fallback and diagnostics all use the same ERYDON
filter. Only rules with explicit ERYDON targets in `matchBlocks` apply.
Use a space-separated list of full block IDs such as `erydon:aganite_block`.
Matching applies to the whole block. A suffix such as `[facing=north]` is
ignored, so it cannot limit a rule to one state. The ID migration map still
links published legacy IDs to canonical blocks.

- A repeat uses `method=repeat`, `width=6`, `height=6` and exactly 36 tiles.
- A connected overlay uses `method=overlay_ctm` and exactly 47 tiles. The
  default layer is `cutout_mipped`. ERYDON maps legacy `translucent` to that
  layer and also accepts `cutout`.
- Matching supports `connect=block`, `faces`, `matchTiles`, `innerSeams` and
  `priority`. The namespace and folder opt into the Synapheia dialect.
  Unsupported methods targeting ERYDON remain errors.

## Migrating a pack

Move the ERYDON rule file, preserving the subdirectory and filename.
For example, move
`assets/minecraft/optifine/ctm/aganite/a_aganite_base.properties` to
`assets/minecraft/synapheia/erydon/aganite/a_aganite_base.properties`.
For Themelios, replace `optifine/ctm/themelios/` with `synapheia/themelios/`.
Split mixed rules by owner. Keep other mods' rules in their original locations.
Remove old copies of family rules from the distributed pack so another CTM
reader cannot discover them.

Keep the image files, atlas entries, model sprite IDs and shader sidecars
where they are. For the example above, `0`, `./0.png` and
`textures/optifine/ctm/aganite/0` all select the same sprite at
`minecraft:optifine/ctm/aganite/0`. Bare numbers and relative paths use the
corresponding sprite directory for both `tiles` and `matchTiles`.

Minecraft pack priority chooses a replacement at the same rule path. A
different filename adds a candidate. Higher numeric priority wins, followed
by an explicit tile filter and then path order. First matching repeat wins.
Multiple matching overlays can apply. Reload with F3+T after changing packs.

Use a compat3 Collection pack with compat3 builds of all installed family mods.
The compatibility marker distinguishes official Collection generations.
Third-party packs can independently target the same blocks and models, so
the Continuity ownership and shared-model safeguards remain necessary.

## Rendering

The final Synapheia wrapper runs after ERYDON's specialised slope, spiral-stair,
Gothic-arch, and Modern-arch model phases. It captures the quads emitted by the
wrapped Fabric model, so both ordinary JSON models and runtime-assembled custom
models use the same path.

Repeat faces are split on signed world-cell boundaries and mapped to their 6x6
tile. This preserves automatic UV assignment and geometry extending below zero
or beyond the normal 0..16 model bounds without changing texture phase.

Connected overlays use the standard 47-tile edge-and-corner mask. Neighbours
connect by canonical block identity, with `innerSeams` and face orientation
applied before the overlay quad is emitted.
