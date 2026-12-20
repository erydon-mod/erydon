Wall Lights and Modern Lights attach to the exposed sides of solid and translucent Vertical Layers and Multiface Layers with a single vertical face. All eight thicknesses are supported. Broad faces use the layer's surface plane and narrow edges centre the fixture across the edge. Other Multiface Layer configurations follow the full-square support rule.

`WallLightMount` holds the shared translations. `WallLightSupport` reads the immediately adjacent support, so changing the layer thickness moves the fixture without storing an offset in its block state. The model, outline and collision use the same translation. Offset shapes are shared across materials and lit states. Modern Lights form a continuous vertical fixture where the parts share a mounting position, and resize into separate fixtures where the layer surfaces step.

The placed-model wrapper delegates through the existing Fabric child model, preserving Synapheia/Continuity processing, authored UVs, normals, material and lighting metadata. A translated quad loses only its obsolete owner-boundary cull flag. Ray selection checks touching horizontal owner cells and accepts only hits inside the current ray-traversal cell, including diagonal shade overhangs. Dynamic bounds and narrowly scoped collision-corner admission keep those overhangs physical.

The Multiface Layer editing post stays selectable. When it overlaps a light, a ray can reach the visible light until it hits the actual layer surface.

Axiom Builder Tools checks the visible parts of lights, coping, oil burners and other projecting shapes along the crosshair. The nearest exposed part selects its owning block. The editor's masks and selection tools are unchanged.

Run the geometry tests and the real Fabric placement/render probe with:

```powershell
.\gradlew.bat test --tests com.oliver.erydon.block.WallLightMountTest
.\gradlew.bat verifyWallLightLayerPlacement
```

The Fabric probe exits during prelaunch. It creates its fixture metadata, configuration and logs under `build/wall-light-layer-placement`. It checks paid placement, owner selection, support removal and resizing, saved-state decoding, world rays, collision iteration, Modern Light stacks and Fabric quad transport.

The same probe passes simulated Builder Tools hits and misses through the targeting code. It covers every layer thickness and mounting direction, both coping designs and oil burner offsets. A live Axiom session is a separate check.

The resource audit covers all 31 registered wall-light materials, both frames, both styles and all facings. Existing dedicated native repeat rules remain available when an older Collection pack does not supply those rule paths; their tiles resolve through that pack's virtual texture aliases. The checked native, 32x and 64x stacks are recorded in `docs/evidence/wall-light-layer-ctm.json`. Recheck another pack without changing it:

```powershell
python tools/audit_wall_light_ctm.py --pack /path/to/pack.zip --output build/reports/wall-light-layer-ctm.json
```

The automated checks prove placement, physical geometry, preserved quad metadata and resource coverage. A live world check of shader appearance and texture phase across placed joins remains separate.
