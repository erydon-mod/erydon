package com.oliver.erydon.client.pom;

import java.io.IOException;
import java.io.StringReader;
import java.util.HashSet;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/** Complementary-family identification, followed by independent program-source preflights.
 * Audited fingerprints improve diagnostics; new revisions are decided by their actual shader sources.
 */
public final class ComplementaryShaderProfiles {
    private static final Map<String, String> AUDITED = Map.ofEntries(
            Map.entry("333abb61f909a06f997fe76aba8e68b79ad967c0a4933ae97d5a5f4b3c09e5ac", "r5.6"),
            Map.entry("509707559658f5e833e800cac78905ad2d9ab5ddd9b4d0cd5d613bb99de98f6b", "r5.6.1"),
            Map.entry("ccedd8e8dfd1eee676ef8d3ac81f66365b13c151f4f334694470131e5abe98d8", "r5.7 / r5.7.1"),
            Map.entry("253aa50ba3e61fed9a608f3746e2f1f6743cce1bab7221d24949c5ed97ebc89b", "r5.8.1 / r5.8"),
            Map.entry("35f1e5db99ba5815fdd15cdf3cf9bd4942c6fb57d531155064ab5148fce10835", "r5.9_dev2"),
            Map.entry("a4c4e2156ad5aeb66c0ad495a2721ea092952f2cdebfaaf89a20dfa3409ef2e8", "r5.9_dev5 / r5.9 / r5.9.1"),
            Map.entry("b29be050d6296bc5df769a66e351adbaaa9108eec801eb0442137a7a81266ab7", "r5.9.3 / r5.9.4_dev1 / r5.9.2"),
            Map.entry("d44f78b1bc01ec483fdbe70f812ee6752e57d4d203123950a1fbd398c57c73a2", "r5.10_dev2"),
            Map.entry("96a0cc7b19d08cde82665295bcc2078087963cb2a8e3dea36dc0415010da9615", "Reimagined r5.10_dev3"),
            Map.entry("c7f2c6be3bb48a7aa757600ec7c6e44e7b03a9625bf061d03139546237b780f2", "r5.10_dev5"),
            Map.entry("4e7c03de5e768ed506ac2bb50aa8cae3dcb958765ebb6cc9ff7244a187b43ab1", "r5.10_dev6"),
            Map.entry("558cdf00f1e17df1238524c2862d55cb415570ae40dee1087148bd8f58a7358d", "r5.10"),
            Map.entry("6dfc96841aa2776aa8b76af34470bbf67469ea02cac8619ac167ef051a938a1f", "r5.10.1"),
            Map.entry("f921193423dde7444c8c533588f461068945bd5e5c752c9daddae55bd5d7b9b9", "r5.11_dev1"));
    private static final String OLD_PROPERTIES =
            "4ab67e840f6daeb5d34260acea26f41fa64370c7da23a1efbb5eb8ca443e8f75";

    /** Candidate identification only; the program-source preflight decides actual support. */
    public static boolean supported(String properties) {
        if (properties == null) return false;
        String hash = ComplementaryUnboundDev5SourceTransformer.sha256(properties);
        if (AUDITED.containsKey(hash) || OLD_PROPERTIES.equals(hash)) return true;
        // Identify the family from active properties, not filenames or comments.
        // Option values and screen layout can change without changing shader contracts.
        Properties parsed = new Properties();
        try {
            parsed.load(new StringReader(properties));
        } catch (IOException | IllegalArgumentException malformedProperties) {
            return false;
        }
        if (parsed.getProperty("profile.COMPLEMENTARY", "").isBlank()) return false;
        Set<String> controls = new HashSet<>();
        for (String key : parsed.stringPropertyNames()) {
            if (key.equals("screen") || key.startsWith("screen.")) {
                java.util.Collections.addAll(controls, parsed.getProperty(key).strip().split("\\s+"));
            }
        }
        return controls.containsAll(Set.of("RP_MODE", "POM", "NORMAL_MAP_STRENGTH"));
    }

    public static String diagnostic(String properties) {
        if (properties == null) return "UNSUPPORTED_PROPERTIES: missing shaders.properties";
        String hash = ComplementaryUnboundDev5SourceTransformer.sha256(properties);
        String release = AUDITED.get(hash);
        if (release != null) return "AUDITED_COMPLEMENTARY " + release + "; program preflight required";
        if (supported(properties)) return "CANDIDATE_COMPLEMENTARY"
                + (OLD_PROPERTIES.equals(hash) ? " r5.5.1" : " sha256=" + hash)
                + "; program preflight required";
        return "UNSUPPORTED_PROPERTIES sha256=" + hash + "; native shader rendering retained";
    }

    private ComplementaryShaderProfiles() { }
}
