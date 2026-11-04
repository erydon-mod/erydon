Wall lights attach to the actual horizontal face of solid and translucent vertical layers at every thickness from one to eight eighths. Broad faces use their recessed surface plane; narrow exposed edges also centre the fixture across that edge. Ordinary full-block walls keep their existing placement.

`WallLightMount` contains the finite cached translations. `WallLightSupport` selects the current translation from the adjacent layer, so changing the layer thickness moves the fixture without rewriting its block state. `WallLightBlock` shares that translation with outline, selection and collision geometry. Its published `facing`, `frame`, `style` and `lit` properties still produce exactly 32 states; IDs, save compatibility, model resources, textures and language entries are unchanged.

The placed-model wrapper delegates through the existing Fabric child model, preserving Synapheia/Continuity processing, authored UVs, normals, material and lighting metadata. A translated quad loses only its obsolete owner-boundary cull flag. Ray selection checks touching horizontal owner cells and accepts only hits inside the current ray-traversal cell, including diagonal shade overhangs. Dynamic bounds and narrowly scoped collision-corner admission keep those overhangs physical.

Multiface layers can have several separate patches on one side. They retain their existing full-square support behaviour; this change specifically handles the unambiguous single-cuboid vertical layer families.

Run the geometry tests and the real Fabric placement/render probe with:

```powershell
.\gradlew.bat test --tests com.oliver.erydon.block.WallLightMountTest
.\gradlew.bat verifyWallLightLayerPlacement
```

The Fabric probe exits during prelaunch. It creates its fixture metadata, configuration and logs only beneath `build/wall-light-layer-placement`, without opening a window, saving a world or packaging a test mod JAR. It checks paid placement, owner selection, support removal/resizing, saved-state decoding, actual world rays, actual collision iteration and Fabric quad transport.

The resource audit covers all 31 registered wall-light materials, both frames, both styles and all facings. Existing dedicated native repeat rules remain available when an older Collection pack does not supply those rule paths; their tiles resolve through that pack's virtual texture aliases. The checked native, 32x and 64x stacks are recorded in `docs/evidence/wall-light-layer-ctm.json`. Recheck another pack without changing it:

```powershell
python tools/audit_wall_light_ctm.py --pack /path/to/pack.zip --output build/reports/wall-light-layer-ctm.json
```

The automated checks prove placement, physical geometry, preserved quad metadata and resource coverage. A live world check of shader appearance and texture phase across placed joins remains separate.
