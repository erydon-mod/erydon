# ERYDON repository instructions

## Model surfaces

For ERYDON-family modelling, give each visible area one intended surface. Never add, increase, reapply or automatically “fix” z-fighting with tiny coordinate changes, face-normal offsets, staggered depths, recesses or render-time depth bias. This applies to new models, edits, imports and regeneration. Prefer shared meshes, polygon unions, clipping, removal of covered faces and fitted joins. Keep simple boxes where appropriate. Preserve intentional design depth, openings, glazing, material boundaries, UVs and lighting. Overlap checks must be read-only. If a safe geometric fix is unclear, report the exact conflict and leave the source unchanged.


## Repository

- Canonical remote: `https://github.com/erydon-mod/erydon`
- Default branch: `main`
- This repository is the authoritative ERYDON source.
- Derive exact build and validation commands from the current README and CI workflow rather than guessing.
- Use the authenticated `erydon-mod` GitHub identity and a GitHub-provided noreply commit address.

## Packaging

- Do not create a test JAR unless the user explicitly asks for one.
- Routine validation and testing must stop at compilation, tests, and non-JAR audits. Do not run packaging tasks such as `jar`, `remapJar`, `build`, or `auditErydonJar` merely to prepare a test artifact.
- A specifically requested release, publication, or other named deliverable may still be built according to that request.

## Mod versions and test JARs

Use exactly three numeric parts (`n.n.x`) for all mod versions, including tests. Never add a fourth number. Normally increment only the third (patch) number for a new version. Bump the patch once per push of new mod commits unless the owner specifies otherwise. A bump already included in that work counts.

For requested builds on the owner’s PC, use the local Collection guide for paths and checks. Routine validation and CI leave the live profile alone.

1. Check the remapped JAR’s ID, version, Minecraft target and dependencies. Archive every verified new JAR in `Erydon Files/JARs/erydon jars`. Preserve the outgoing JAR there before replacement. Verify each copy by SHA-256 and never overwrite a different build.
2. Install compatible test builds in CurseForge `1.20.1 v3/mods` by default with Minecraft closed, unless the owner requests a build only or another destination. Preserve other mods, worlds, settings and packs.
3. For installs, confirm exactly one active copy. Verify the archive and any installed copy against the build’s SHA-256. Then remove this task’s staging files and duplicate JARs in `build/libs`. Keep dependencies and unrelated outputs.

## Meaning of "commit"

When the user explicitly says `commit` or `commit these changes` after reviewing a completed task, Codex is authorised to:

1. Confirm the repository, remote, branch, and GitHub account.
2. Fetch the remote and check for divergence.
3. Inspect the complete working-tree diff.
4. Run relevant validation.
5. Stage only files belonging to the reviewed task, using explicit paths.
6. Review the staged diff for secrets, private files, generated noise, and unrelated changes.
7. Create a focused commit with a clear message.
8. Push normally to the intended branch.
9. Verify the local and remote commit hashes match.
10. Monitor GitHub Actions and report the result.

The instruction `commit` means commit and push unless the user explicitly says `commit locally only`.

It does not authorise force-pushing, rewriting history, deleting branches or tags, deleting the repository, merging pull requests, publishing releases, changing repository visibility, or modifying GitHub security or settings. Those actions require separate explicit approval.

Stop before committing or pushing if:

- Tests fail.
- The remote unexpectedly diverged.
- Authentication or repository identity is wrong.
- Sensitive or excluded material is found.
- Unrelated changes cannot be safely separated.

## Repository hygiene

- When adding or editing blocks, verify Synapheia CTM coverage for every material and finish, native resources and the active Collection pack, and the final placed model chain. Check texture phase across joins and all facings. Older packs may override material rules without new block IDs; dedicated native family rules can reuse their tiles. Report separately any in-game visual check still required.

Codex is responsible for routine Git and GitHub maintenance for this repository:

- Keep commits focused.
- Never discard unrelated user changes.
- Keep `.gitignore`, `.gitattributes`, CI, licences, and third-party notices accurate.
- Exclude build output, caches, IDE files, worlds, logs, temporary archives, and local configuration.
- Preserve intentional tracked runtime resources and generated Minecraft assets.
- Never add local absolute paths, personal email addresses, credentials, private locations, or other machine-specific information to public files.
- Diagnose failed GitHub Actions, but require a new `commit` instruction before pushing a corrective change.
- Never force-push.
- Help maintain issues, pull requests, dependencies, and releases when requested.

## Performance protocol for new blocks and features

1. Design for reuse before generating variants. Count the added block states, distinct baked models, and geometry in representative placements. Reuse shared shapes, model components, rotation and CTM helpers wherever the behavior matches. Preserve published IDs and saved states.
2. Keep repeated work out of rendering, chunk builds, and ticks. Share immutable state-only results. Give world-dependent caches an explicit invalidation rule for relevant state, neighbor, or resource changes. Cull geometry only when it cannot contribute to any supported view or render pass.
3. Run `./gradlew check` and the affected family checks in `docs/VALIDATION.md`. Verify the placed model and native and Collection CTM coverage. Compare matched in-game screenshots wherever geometry, shading, or materials could change. Include relevant facings, joins, inlays, Gloss, and glazing.
4. Benchmark changes that can affect rendering, chunk builds, or loading in a disposable instance. Use the same scene, route, resolution, time, weather, resource packs, shader preset, and JVM settings for before / after / repeat-before captures. Record typical and 99th-percentile frame times while stationary and flying. For new state or model families, also compare world-entry time, peak heap, and chunk rebuilds at 12 GiB without FerriteCore.
5. Record the measured result and any remaining visual or compatibility checks in the handoff. Enable an optimization by default only after equivalence and a repeatable lack of regression are demonstrated. Keep shader- or renderer-specific shortcuts guarded, with the ordinary path for unverified inputs.

## Changelog dates

- Whenever a live changelog row is added or amended, fill the `Date of change` column with the actual date of the work. Never use `Not Recorded` for newly added or amended work.
- Keep `Date of change` separate from `Launch date`; leave the launch date blank until the release date is known.

## Related projects

Daedalon's public source is `https://github.com/erydon-mod/daedalon-fabric-mc1.20.1`.
Themelios's public source is `https://github.com/erydon-mod/themelios`, with
`main` for Fabric/Minecraft 1.20.1 and `codex/fabric-1.21.1` for 1.21.1. Its
public history starts from reviewed source snapshots; retain the older private
branches and repositories separately and never push that private ancestry.

The reviewed public Collection pack source is
`https://github.com/erydon-mod/erydon-resource-packs`. Keep the working pack
repository's private history separate. Any new public export still requires
a clean-export review and explicit publication approval. Preserve the
licensing review, README, ignore rules and CI boundary.

## Collection block options

For every new or revised adjustable block, follow the existing Collection controls in this mod's `options` package. Check the owning block's established interactions first.

- In Creative, aim and press **J** for the target's settings. Use the one shared, remappable Block options binding and show its actual bound key in the item tooltip. Register through `OptionsClient` and the local `OptionPolicy`. Keep each mod usable alone. Avoid a second key registration or a dependency on another Collection mod.
- J on an adjustable Oikos light edits that fitting. **Shift + J** opens the Oikos switch designer. Oikos may also open the designer on plain J if there is no editable target. Give the target's owner first refusal, including when several mods are loaded.
- Preserve normal right-click use with an empty hand or a non-matching item. Where a block grows, place a matching piece on a valid face to extend or thicken it. Shift + right-click with a block normally places separately. Respect existing exceptions such as multi-face panelling, and keep buckets, tools and off-hand actions available.
- Debug Stick left-click selects a setting, right-click changes it and Shift reverses the cycle. Offer only valid, player-controlled choices. Derive connections, joins and other automatic properties from the world. Check placement, removal and Axiom bulk edits for connected blocks.
- Use the live, rotatable model preview. Edit a draft only. Reset previews defaults, Cancel or Escape discards, and Apply sends the change. Resolve the owner of multi-block builds. Recheck Creative access, reach, loaded target, original state and valid choices on the server before updating the owner and affected neighbours. Preserve existing survival interactions.
- Use `FamilyUi` and the mod's bundled Cinzel font throughout the options UI, including headings, values, buttons, tooltips and editable fields. Measure styled text. Match ERYDON's Glacium panel, Portorium controls, Nerium preview and owner branding. Keep keyboard focus, glyph fallback and readable compact layouts independent of resource packs.
- Test key remapping, solo and combined routing, valid choices, cancel/reset/apply and stale edits. Check compact and large GUI scales with a font and widget override such as Conquest. Update player help and tests with any new option.
