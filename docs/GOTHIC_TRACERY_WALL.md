# Gothic tracery wall

Use a Gothic Wall from the same stone palette as the casement windows. Right-click the side of a run to change pier spacing. The six settings place piers every two, three, four (default) or five blocks, at joints only, or nowhere. Each stone comes in the standard, Aged and Ashlar finishes.

## Placement

Both railings register as `DiagonalWallBlock`. They use the same component rebuild, support checks, rotation, diagonal clearance, manual locks, saved interval and block properties. A Gothic wall has its own identifier and a fixed constructor flag. Neither adds a blockstate property. The 81 wall blocks use 5,184 existing property combinations each.

`GothicWallLayout` reads the resolved state, junction arms, stair or slab support, pier footing, columns and obliques once for a section. The generated shapes and the renderer both consume that layout. The block uses a thin collision envelope around the occupied run and a stepped outline up to the lantern finial. The outline does not follow each tiny opening. The pierced wall does not occlude neighbouring block faces.

* A bay between two piers uses two outer arms and two inner arms. A seam at the little rose lies 0.59 blocks from a pier and 0.41 blocks from the next centre. Corresponding seams have the same vertices.
* The large lantern pier has four faces. A connected face has an opening for the actual rail profile. A free face retains its recessed arch. A plain end without a pier only closes the rail.
* Oblique runs use two bays per half. Each socket turns to the projected end of its arm. Closed ends use a complete spring instead of showing half a pierced light.
* Flights use the 1:1 and 1:2 grades. The foundations extend eight pixels below flight sills, with a seven-pixel return at a shallow landing. All branches use the same central bed. A straight shallow exit can continue on grade to the adjoining cell. At a pier the shallow arm starts four pixels higher or lower at the centreline. Each opening is cut at its own height so the level deck, the inclined rail and any lateral branch can share a single pier.

## Geometry

The model is drawn from profiles, with flat faces between openings and more samples at the cusps and the rolled lips. Blender exports indexed positions and split corner normals. No source scene, texture or material variant is embedded in the mesh. There is one geometry resource, 16 socket masks per centre type, six level arm sections and 24 inclined sections. The placed model and item use each finish's stone sprite. Synapheia handles world-space phase selection on the placed model.

A steep flight has six upright openings across a two-block bay. Each has level imposts, a cusped arch, a circular quatrefoil setting and its own pointed hood. Only the hood clearances and the height of the opening change with the pitch. The sloping coping and base connect them. Each of the two grades has climbing and descending halves for a pier, a plain post and a through run, with open or closed ends. The shallow landing has a separate level return that keeps the entire mullion. Its 44 edge points match the adjoining inclined section. Each owner reads at most two blocks away.

A two-block steep section with both end piers has 6,530 source triangles. A two-block straight section with two end piers has 6,580 source triangles. Each end uses 1,110 pier triangles and 1,014 rail triangles. The middle uses two arms of 1,166 triangles. The count is before world texture cell clipping. A junction can have more arms. A bounded per-reload cache shares prepared geometry across all 81 finishes, with no positions or world objects retained. A separate cache holds up to 32,768 vanilla preview quads per resource reload. Positionless requests use the saved connection flags. World-dependent inclines require a world view.

## Reproduction

Run the material generator with no arguments to update the material bindings. Regenerate the mesh with Blender 5.2 if the profiles change. The mesh generator checks the triangle ceiling and paired seam vertices.

```text
blender -b --factory-startup --disable-autoexec --python-exit-code 1 --python tools/generate_gothic_wall.py
python -B tools/gothic_wall_materials.py --check
./gradlew test --tests '*GothicWallMeshTest'
./gradlew verifyGeorgianWallGallery
```

The dedicated server exercises actual spacing changes in the four horizontal directions and compares the 23,120 landing combinations for each wall style. For a visual check, inspect the little roses at a block boundary, mixed-height landings, a column return, a 2:1 run and the edge of a smooth slope from both sides.
