# Collection settings

Mod Menu is optional. It opens ERYDON's settings and the smaller companion pages
for Themelios and Daedalon. The pages can be opened from the title screen.

## Client and server preferences

- Tooltips and their delay apply immediately on this client.
- Recalc and lighting values belong to the server. An operator can change them
  while connected; other players can view the server's values.
- High polish keeps a startup snapshot. Save and restart the client to apply
  stone, pattern and glass preferences. Status distinguishes unsaved choices,
  saved choices, this session's choices and shader readiness.
- Daedalon's fountain droplets and sound apply immediately on this client.
  Minecraft's particle setting still limits droplets, and fountain sound uses
  the Blocks volume category. Commands and Mod Menu use the same preferences.

Themelios and Daedalon can open ERYDON's shared finish page when a compatible
ERYDON release is installed. A standalone companion installation explains that
ownership instead of offering controls without a renderer. Minecraft 1.21.1
Themelios cannot use the current Minecraft 1.20.1 ERYDON release.

## Lighting

The light sliders update existing block states. A staged server refresh applies
changes to loaded chunks; loading another chunk also checks its configured
lights. Large builds may take time to finish refreshing.

**Ceilings & covers** uses the existing coffered-ceiling configuration key. It
also covers surface covers and covers sharing a block with a cornice. Bright
uses the chosen maximum; Low uses 13/15 of it, rounded. The default maximum of
15 therefore preserves Low 13 and Bright 15. None and Off remain dark, and
pendant rods and upper attachment pieces do not become light sources.

## Shader and pack status

High polish Off uses the Honed stone baseline and disables the glass
enhancements. It is not a switch for every ERYDON shader adaptation. Pattern
choices change the stone portion; bronze and silver keep their material
response. Cover Matte/Gloss choices are independent block-state choices.

The supported shader adapter applies glazing smoothness without installing a
global glazing texture override. Unsupported shaders retain their normal
glazing resources and two-way coating path. The status page reports dependency
and source-check results; it does not claim to verify rendered appearance.

Collection pack status lists enabled official packs and the release,
resolution, asset generation and family generation from their embedded marker.
The pack picker and asset loader use that same decision. A filename cannot
make a mismatched pack compatible. Small third-party override packs are not
required to carry a Collection marker.

## Notices and help

Collection preferences include the resource-pack join notice, enabled by
default. It is shared by the family mods in this instance through
`config/erydon-family-client.properties` (`show_resource_pack_notice`). Opening
a page does not create or rewrite the file; Save applies the choice. Only the
elected family leader posts the notice.

The old server advert keys `erydon.loading_message.social.discord` and
`erydon.loading_message.suggestions.recalc`, and diagnostic `erydon.debug.ctm`,
are retired. Saving removes them from the current files. The server wire format
retains its old advert fields for protocol compatibility; they do not control
the current notice.

Help links to the current website guides, support, Axiom tools, stone atlas,
individual pack pages and companion products. Ask Glaux opens the public page
only after the player chooses it and confirms the link. It sends no game
conversation or automatic question. The showcase invitation promises reviewed,
credited submissions; all Collection mods and packs are free.

Generated finish names overriding external naming packs are under separate
investigation. These settings changes do not change registry IDs, saved
block-state values, mod versions or the family compatibility generation.

## Source verification

The non-JAR checks for this area are:

```text
./gradlew test auditErydonModMenuSources verifyTranslations
./gradlew verifyDynamicLighting verifyCollectionPackProfiles verifyHighPolishMixinLaunch
```

The prelaunch probes use isolated test directories and stop before opening a
game window or a world. Rendered menu layout, world lighting propagation and
shader appearance still require a development-client scene check.
