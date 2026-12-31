# Compiled stone surfaces

The renderer can replace groups of overlapping faces with a single continuous surface at resource reload. The editable sources, public IDs, block states and collisions stay in place. Material variants share the same geometry. The new path does no polygon union during chunk building or rendering.

| Selected components | Geometry masters | Source faces replaced | Generated panels |
| --- | ---: | ---: | ---: |
| [Windows](WINDOW_MESHES.md) | 9 | 749 | 736 |
| Georgian and Romanesque arches | 47 | 926 | 674 |
| Georgian alcoves | 18 | 242 | 133 |
| Round and square columns | 3 | 1,806 | 1,620 |
| Cornices | 6 | 42 | 17 |
| Surrounds | 26 | 98 | 51 |
| Modern arches | 1 | 2 | 1 |
| Coffered ceilings | 12 | 77 | 26 |
| Round chimneys | 3 | 336 | 232 |
| **Total** | **125** | **4,278** | **3,490** |

The counts cover changed regions once per master, before UV splitting, corner cuts and material binding. They exclude untouched faces, inventory icons and the three window corner checks. Frame time depends on placement, culling, shader and renderer. Some individual heads need extra faces to keep their openings clear.

## Choosing surfaces

- Sweep the union of the stone cross sections for the circular shaft and base, square shaft and large upper chimney. The compiler folds the documented height staggers into their common levels and derives new exposed sidewalls and caps. It preserves the chimney opening and culls at cell boundaries.
- For planar components, group connected regions by facing, projection, texture and culling. Use the union of the projected polygons, preserve holes and winding, then partition into convex quads or triangles. Keep a face budget per model. Validate coverage after converting the output to floats.
- Nine shipped surround cap joins are frozen. Their master and complete plan fingerprints must match, including the incident edges and original UV bindings. For changed caps, review the shared outline and fit its adjacent faces. Never infer a repair from the distance between layers.
- Remove surfaces strictly inside closed opaque boxes when culling allows it. For Georgian alcoves, the shared back owns any coincident north-facing stone that it covers completely. Reload checks the back and the assembly overrides. The generator also tests whole alcoves to protect joins between independently selected parts.
- Leave independent materials, explicit texture layouts, glazing, lamps, open decorative volumes and incompatible surfaces on their original paths. Leave unresolved legacy geometry unchanged and report any conflict. Never add or reapply an offset. Single boxes and existing specialist renderers such as large columns, slopes, coping, pilasters and shallow stairs retain their own geometry.

## Loading and fallback

The files in `assets/erydon/meshes/surfaces` describe replacements by source file and face address. An address is six times the element index plus the direction index in down, up, north, south, west, east order. Each group contains a list of addresses followed by a list of output polygons. An empty polygon list removes covered faces. A move contains an element index, axis, old coordinate and new coordinate.

The bundled plans carry UTF-8 source hashes with normalized line endings. A changed master bypasses its plan. Material children must inherit the master elements. Standard plans run in Fabric's override phase before the shared geometry cache. Raw plans preserve group indices and pass their transformed vertices through the existing world-UV pipeline. Texture packs keep control of their sprites. The Synapheia rule migration is described in [the pack guide](synapheia/ARCHITECTURE.md#migrating-a-pack).

For a comparison run, set `-Derydon.shared_geometry.mode=baseline` and restart. This bypasses the new ERYDON surface and window plans and also switches off the prior geometry pool. A matched previous build is preferable for performance measurements.

## Rebuild and verify

Install the pinned authoring dependencies in `requirements.txt`. Run each generator without `--check` to update the tracked plans after reviewing a master change.

The Georgian and Romanesque arch and Georgian alcove bindings are frozen together with their fallback masters. The direct compiler rejects a changed source digest, changed plan or missing binding before writing either file. Review the icon and assembled family before updating the paired geometry.

The compiler keeps the existing panel order when the oriented polygons match exactly in the same source group. It compares every vertex without rounding and retains duplicate counts. Reversed winding, changed coordinates and different material or culling groups remain distinct.

Two circular column sweeps are frozen. On Windows the same Shapely version can give a different cap partition and a different outer profile on the base. The compiler reports the difference and keeps the shipped groups only for the exact recorded master, alternative output and approved mesh hashes. Any other mismatch blocks both plan writes. Inspect the profile and cap joins together before changing these locks. The approved groups must be present when using this platform variant.

```sh
python -B tools/generate_surface_meshes.py --check
python -B tools/generate_window_meshes.py --check
python -B tools/tests/test_model_surface_mesh_safety.py
python -B tools/tests/test_model_window_mesh_safety.py
./gradlew check
```

The assembly tests exercise Georgian and Romanesque arches up to six blocks wide, both Romanesque styles and Georgian alcoves one to three blocks wide. The launch probe uses Minecraft's quad factory at 16×, 32× and 64×. Check the resulting buildings from both sides in a disposable world, particularly the edge of a shadow, the two window corner directions, the underside of each cap and close oblique views. Compare a fixed camera and the same flight path with and without shaders. Record median and 99th-percentile frame times for the old, new and repeated old runs.
