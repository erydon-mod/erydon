package com.oliver.erydon.client.texturealias;

import org.junit.jupiter.api.AfterAll;
import org.junit.jupiter.api.BeforeAll;

/** Compare the indexed default in the base suite with the linear fallback here. */
class TextureAliasIndexedResourcePackTest extends TextureAliasResourcePackTest {
    private static String previous;

    @BeforeAll
    static void disableIndex() {
        previous = System.getProperty("erydon.perf.alias_index");
        System.setProperty("erydon.perf.alias_index", "false");
    }

    @AfterAll
    static void restoreIndexFlag() {
        if (previous == null) System.clearProperty("erydon.perf.alias_index");
        else System.setProperty("erydon.perf.alias_index", previous);
    }
}
