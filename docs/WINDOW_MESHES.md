# Window stone meshes

The curved heads of the Gothic, French Georgian and arched windows use nine shared templates. Each serves all 81 finishes. The templates replace 749 stone faces with 736 panels containing 1,352 nondegenerate triangles before corner cuts, rails or connected texture processing. This comparison counts each master once. It does not measure frame rate.

| Placed master | Source stone faces replaced | Mesh panels |
| --- | ---: | ---: |
| Gothic head | 98 | 90 |
| French Georgian closed fanlight | 86 | 90 |
| French Georgian open centre | 88 | 78 |
| French Georgian open left and right | 186 | 198 |
| French Georgian open left and right edges | 188 | 186 |
| Arched window single upper | 63 | 58 |
| Arched window multi upper | 40 | 36 |

The Gothic head uses the two-depth compact profile. Its frame extends from 0 to 4 model units and the tracery from 0.57 to 3.43. The two faces of the glass and 16 faces of the leading retain their original geometry. The French Georgian head also spans 0 to 4, with its internal arch from 0.77 to 2.23. The open sash rail joins the rear of the fanlight through a matching cut. The arched window keeps its raised band aligned with the middle component. It retains its independent columns, flutes and sill.

The generator groups the reviewed volumes by depth, unions their rotated outlines, and cuts contacts out of adjoining sidewalls. It extends the straight edges of the tracery to meet at the joints. This slightly changes tiny corners in the source outlines. The checks measure coverage, winding, signed volume and paired edges after conversion to single precision. The source audit includes the remaining authored surfaces in each component and rejects same-facing overlap.

## Loading and overrides

Meshes are on by default. For a baseline run, launch with `-Derydon.shared_geometry.mode=baseline`. This bypasses window shell replacement and the new French corner cuts together with the other shared geometry optimizations.

At resource reload, `WindowMeshBaker` checks each active master against its recorded digest and requires material children to inherit the same elements. Changes to the master geometry, replacement child geometry and unsupported loaders retain their authored path. A texture-only pack can still supply the resolved stone sprite. New panels use flat normals and a continuous planar projection in local coordinates. Synapheia selects the world texture phase after rotation. Glazing, leading and unselected parts retain their baked quads.

The Gothic family prepares its usual corner cuts after replacement. The French Georgian family prepares reciprocal mitres on closed heads and lower rows, including their no-sill variants. Open fanlights stop at their shared four-unit corner post. Projecting sills meet at a diagonal on both inward and outward turns. When the sill is disabled, the existing continuous lower rail covers the corner instead. Three additional master digests guard the lower component, post and sill. No clipping or polygon union runs every frame. The existing block IDs, states, inventory icons, collision shapes and glass settings remain in use.

## Regeneration and validation

Install the authoring dependencies from `requirements.txt` to regenerate with `python tools/generate_window_meshes.py`. Review the selected element ranges and profile dimensions before updating a master digest. The ordinary source safety tests require only the Python standard library.

Different geometry library builds may start a panel on different corners. When the master digest and selected elements match, the compiler preserves the existing panel order only for exactly equal oriented polygons, including their multiplicity. Reversing the winding or moving a vertex fails this comparison.

```sh
python tools/generate_window_meshes.py --check
python -m unittest discover -s tools/tests -p 'test_model_window_mesh_safety.py'
bash gradlew verifyGothicWindows verifyWideArches
```

The launch probe checks the real baked components, retained material quads, 16, 32 and 64 pixel atlas bounds, prepared arm limits and Gothic renderer/editor parity. For visual review, compare the native and Collection textures in each facing, from both sides of corners, with both open and closed sashes. Inspect the arch from below with shaders off and on. Record frame times, chunk rebuilds and resource reloads separately from geometry counts.
