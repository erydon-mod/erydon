package com.oliver.erydon.client.texturealias;

/** Cached raw marker status; querying it never loads aliased textures. */
public interface CollectionPackProfile {
    CollectionResourcePackCompatibility.Report erydon$collectionStatus();
}
