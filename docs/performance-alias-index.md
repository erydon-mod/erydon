# Texture-alias index

Each texture-alias wrapper builds an immutable prefix index. It narrows
the aliases considered by `findResources`. Opening files, physical-file priority,
resource-pack priority, namespaces and blob/hash validation are unchanged.
No streams or resource-manager results are cached. Closing/reopening a pack
creates a fresh wrapper and index.

The default is **on** as of 2.1.8 for Minecraft 1.20.1. To compare with the
linear scan, set `-Derydon.perf.alias_index=false` on the Minecraft JVM before
opening the pack. Restart between runs. When using a measurement runner, check
the value it passes to the child JVM, since an explicit flag overrides the default.

Run the resource-manager suite with both the default and the linear fallback.

```text
gradlew test --tests '*TextureAlias*'
gradlew test check
```

The first pass checks empty/exact/directory/missing prefixes, encounter order,
namespace boundaries, physical and higher-pack overrides, metadata, missing or
corrupt blobs, unique-blob validation and repeated close/reopen. A separate helper
probe checks the current generated native-mod alias catalogue and estimates index
construction/retained-memory costs. Helper timings are not Minecraft loading or
FPS measurements, and do not establish a player-visible gain.

In a full-profile comparison using the same 64× pack, JFR attributed about 71 GB
of temporary allocations to `TextureAliasResourcePack.findResources` before the
change and about 12 GB afterward. These are weighted sample estimates over the
entire startup. Peak heap use is a separate measurement. Other loading changes
were active in the second run, so the overall speedup cannot be assigned to this
index alone. The texture files and connected-texture rules are unchanged.
