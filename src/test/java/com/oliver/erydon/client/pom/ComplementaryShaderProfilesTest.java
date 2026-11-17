package com.oliver.erydon.client.pom;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class ComplementaryShaderProfilesTest {
    static final String NEW_REVISION = """
            profile.COMPLEMENTARY=SHADOW_QUALITY=7
            screen=SHADER_STYLE RP_MODE [SURFACES] <empty> <empty>
            screen.SURFACES=POM NORMAL_MAP_STRENGTH
            """;

    @Test
    void unfamiliarComplementaryRevisionsAttemptTheSharedSourceAdapters() {
        assertTrue(ComplementaryShaderProfiles.supported(NEW_REVISION));
        assertTrue(ComplementaryShaderProfiles.diagnostic(NEW_REVISION).startsWith("CANDIDATE_COMPLEMENTARY"));
        assertEquals(HighPolishShaderAdapter.Profile.COMPLEMENTARY,
                HighPolishShaderAdapter.profileForProperties(NEW_REVISION));
        var pom = ComplementaryUnboundDev5SourceTransformer.adaptProperties(NEW_REVISION,
                ComplementaryUnboundDev5SourceTransformer.Mode.AUTO);
        assertTrue(pom.eligible());
        assertTrue(pom.changed());
        assertEquals(1, pom.counts().get("properties_profile_match"));
    }

    @Test
    void commentsLayoutAndUnrelatedOptionValuesDoNotVetoSourceCompatibility() {
        for (String properties : new String[]{NEW_REVISION + "\n# future release\nnew.option=changed\n",
                NEW_REVISION.replace("SHADOW_QUALITY=7", "FUTURE_OPTION=42"),
                "screen.PBR=POM\nprofile.COMPLEMENTARY=FUTURE_OPTION=1\n"
                        + "screen=RP_MODE\nscreen.EXTRA=NORMAL_MAP_STRENGTH\n"}) {
            assertTrue(ComplementaryShaderProfiles.supported(properties), properties);
            assertTrue(ComplementaryUnboundDev5SourceTransformer.adaptProperties(properties,
                    ComplementaryUnboundDev5SourceTransformer.Mode.AUTO).eligible());
        }
    }

    @Test
    void namesCommentsAndGenericPbrControlsDoNotIdentifyForeignShaders() {
        for (String properties : new String[]{"# Complementary Unbound r99\n",
                "profile.HIGH=QUALITY=3\nscreen=RP_MODE POM NORMAL_MAP_STRENGTH\n",
                "profile.COMPLEMENTARY=QUALITY=3\nscreen=POM\n",
                NEW_REVISION.lines().map(line -> "# " + line).reduce("", (a, b) -> a + b + "\n"),
                NEW_REVISION + "\nbroken=\\uNOTHEX\n"}) {
            assertFalse(ComplementaryShaderProfiles.supported(properties), properties);
            assertEquals(HighPolishShaderAdapter.Profile.UNSUPPORTED,
                    HighPolishShaderAdapter.profileForProperties(properties));
            var result = ComplementaryUnboundDev5SourceTransformer.adaptProperties(properties,
                    ComplementaryUnboundDev5SourceTransformer.Mode.AUTO);
            assertFalse(result.eligible());
            assertSame(properties, result.text());
        }
    }
}
