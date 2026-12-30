package com.oliver.erydon.client.model;

import com.oliver.erydon.migration.ErydonIdMigration;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;
import java.util.TreeSet;
import java.util.regex.Pattern;

import static org.junit.jupiter.api.Assertions.*;

/** Uses production rule parsing and selection against older material-rule overrides. */
class LayerPlacementCtmCoverageTest {
    private static final Path ASSETS = Path.of("src/main/resources/assets");
    private static final Path CTM = ASSETS.resolve("minecraft/synapheia/erydon");
    private static final String PREFIX = "z_layer_placement_";
    private static final Pattern FORMS = Pattern.compile(".+_(slice_horizontal|slice_vertical|post|layer|layer_vertical|layer_multiface)");
    private static final Pattern ROUGH_STONE = Pattern.compile(".+_(hewn|rusticated)_(stairs|wall)");
    private static final Comparator<SynapheiaManifest.Rule> ORDER = Comparator
            .comparingInt(SynapheiaManifest.Rule::priority).reversed()
            .thenComparing((SynapheiaManifest.Rule rule) -> rule.matchTiles().isEmpty())
            .thenComparing(rule -> rule.resourceId().toString());

    @Test
    void stoneShapesKeepTheirTextureContractWhenAPackDropsItsMaterialMatch() throws Exception {
        Set<Identifier> required = new HashSet<>();
        try (var paths = Files.list(ASSETS.resolve("erydon/blockstates"))) {
            for (Path path : paths.filter(p -> p.getFileName().toString().endsWith(".json")).toList()) {
                String block = path.getFileName().toString().replaceFirst("\\.json$", "");
                if (!block.startsWith("glazing_") && !ErydonSlopeModelClassifier.isVerticalLayerPath(block)
                        && (FORMS.matcher(block).matches() || ROUGH_STONE.matcher(block).matches()))
                    required.add(new Identifier("erydon", block));
            }
        }
        long stairsAndWalls = required.stream().filter(id -> ROUGH_STONE.matcher(id.getPath()).matches()).count();
        assertEquals(27 * 2 * 2, stairsAndWalls, "Hewn and Rusticated stairs and walls for every stone");
        assertTrue(required.size() - stairsAndWalls >= 1964, "The complete layered stone catalogue must be covered");
        Map<Identifier, SynapheiaManifest.Rule> sourceByBlock = new HashMap<>();
        List<SynapheiaManifest.Rule> original = new ArrayList<>();
        List<SynapheiaManifest.Rule> supplements = new ArrayList<>();
        List<SynapheiaManifest.Rule> olderPack = new ArrayList<>();
        Set<Path> generated = new HashSet<>();
        try (var paths = Files.walk(CTM)) {
            for (Path source : paths.filter(p -> p.toString().endsWith(".properties")
                    && !p.getFileName().toString().startsWith(PREFIX)).toList()) {
                Properties props = read(source);
                Set<Identifier> all = canonical(SynapheiaManifest.parseBlocks(props.getProperty("matchBlocks")));
                Set<Identifier> selected = new HashSet<>(all);
                selected.retainAll(required);
                if (selected.isEmpty()) continue;
                var sourceRule = rule(source, props, all, "native");
                original.add(sourceRule);
                if (sourceRule.method() != SynapheiaManifest.Method.REPEAT) {
                    olderPack.add(sourceRule); // This change must not replace or duplicate overlays.
                    continue;
                }
                for (Identifier id : selected) assertNull(sourceByBlock.put(id, sourceRule), "Multiple source repeats: " + id);
                Path supplement = source.resolveSibling(PREFIX + source.getFileName());
                Properties retained = read(supplement);
                assertEquals(selected, SynapheiaManifest.parseBlocks(retained.getProperty("matchBlocks")));
                Properties sourceContract = new Properties(); sourceContract.putAll(props); sourceContract.remove("matchBlocks");
                Properties retainedContract = new Properties(); retainedContract.putAll(retained); retainedContract.remove("matchBlocks");
                assertEquals(sourceContract, retainedContract,
                        "Tile paths, priority, faces, repeat selection or grout material changed: " + supplement);
                var added = rule(supplement, retained, selected, "native-family");
                assertEquals(SynapheiaManifest.Method.REPEAT, added.method());
                assertTrue(ORDER.compare(sourceRule, added) < 0, "Existing material rule must keep precedence");
                supplements.add(added);
                generated.add(supplement);
                Set<Identifier> olderTargets = new HashSet<>(all);
                olderTargets.removeAll(required);
                if (!olderTargets.isEmpty()) olderPack.add(rule(source, props, olderTargets, "older-pack"));
            }
        }
        assertEquals(required, sourceByBlock.keySet());
        try (var paths = Files.walk(CTM)) {
            assertEquals(generated, new HashSet<>(paths.filter(p -> p.getFileName().toString().startsWith(PREFIX)
                    && p.toString().endsWith(".properties")).toList()), "Stale or unowned family rules");
        }
        var baseline = publish(original);
        List<SynapheiaManifest.Rule> nativeRules = new ArrayList<>(original); nativeRules.addAll(supplements);
        var nativeWithFamilies = publish(nativeRules);
        olderPack.addAll(supplements);
        var activeOlder = publish(olderPack);
        Identifier authoredSprite = new Identifier("erydon", "block/layer_ctm_unselected_source");
        int faceChecks = 0;
        for (Identifier block : required) {
            var source = sourceByBlock.get(block);
            assertEquals(2, nativeWithFamilies.rulesFor(block).stream()
                    .filter(rule -> rule.method() == SynapheiaManifest.Method.REPEAT).count());
            assertEquals(1, activeOlder.rulesFor(block).stream()
                    .filter(rule -> rule.method() == SynapheiaManifest.Method.REPEAT).count());
            var originalPlan = baseline.planFor(block);
            var nativePlan = nativeWithFamilies.planFor(block);
            var activePlan = activeOlder.planFor(block);
            assertNotNull(activePlan);
            for (Direction face : Direction.values()) {
                var selectedNative = nativePlan.repeatRule(face, authoredSprite);
                var selectedActive = activePlan.repeatRule(face, authoredSprite);
                assertSame(source, selectedNative, "The existing material rule lost precedence");
                assertNotNull(selectedActive);
                assertEquals(source.tiles(), selectedActive.tiles());
                assertSame(source.repeatSelection(), selectedActive.repeatSelection());
                assertSame(source.grout(), selectedActive.grout());
                assertEquals(originalPlan.overlayRules(face, authoredSprite), activePlan.overlayRules(face, authoredSprite),
                        "Connected overlays changed or were duplicated");
                for (var overlay : baseline.rulesFor(block)) {
                    if (overlay.method() != SynapheiaManifest.Method.OVERLAY_CTM) continue;
                    Set<Identifier> sprites = overlay.matchTiles().isEmpty() ? Set.of(authoredSprite) : overlay.matchTiles();
                    for (Identifier sprite : sprites)
                        assertEquals(originalPlan.overlayRules(face, sprite), activePlan.overlayRules(face, sprite),
                                "A material's connected overlay changed");
                }
                for (int coordinate : new int[]{-17, -1, 0, 15, 16, 31}) {
                    int expected = source.repeatSelection().tileIndex(coordinate, coordinate + 1, -coordinate, face);
                    assertEquals(expected, selectedActive.repeatSelection().tileIndex(coordinate, coordinate + 1, -coordinate, face));
                }
                // One selected repeat transforms a source surface once. It does not
                // add an overlay or cause another repeat pass over the selected tile.
                assertNull(activePlan.repeatRule(face, selectedActive.tiles().get(0)));
                faceChecks++;
            }
            assertTrue(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(block, "")));
            assertFalse(SynapheiaModelLoadingPlugin.ownsCtmModel(new ModelIdentifier(block, "inventory")));
        }
        System.out.println("LAYER_CTM_COVERAGE_OK ids=" + required.size() + " contracts=" + supplements.size()
                + " faceChecks=" + faceChecks + " additionalRepeatCandidates=1 existingRuleFirst=true"
                + " tilePaths+grout+worldPhase=unchanged overlays=unchanged repeatPasses=1 BOMs=0");
    }

    private static Set<Identifier> canonical(Set<Identifier> identifiers) {
        Set<Identifier> result = new TreeSet<>(Comparator.comparing(Identifier::toString));
        for (Identifier id : identifiers)
            result.add(new Identifier(id.getNamespace(), ErydonIdMigration.canonicalPath(id.getPath())));
        return result;
    }

    private static Properties read(Path path) throws Exception {
        byte[] bytes = Files.readAllBytes(path);
        assertFalse(bytes.length >= 3 && (bytes[0] & 255) == 239 && (bytes[1] & 255) == 187 && (bytes[2] & 255) == 191,
                "CTM properties must not have a UTF-8 BOM: " + path);
        Properties props = new Properties();
        try (var stream = new java.io.ByteArrayInputStream(bytes)) { props.load(stream); }
        return props;
    }

    private static SynapheiaManifest.Rule rule(Path path, Properties props, Set<Identifier> blocks, String pack) {
        Identifier resource = new Identifier("minecraft", "synapheia/erydon/" + CTM.relativize(path).toString().replace('\\', '/'));
        return SynapheiaManifest.parseRule(resource, pack, props, blocks);
    }

    private static SynapheiaService.Snapshot publish(List<SynapheiaManifest.Rule> rules) {
        List<SynapheiaManifest.Rule> ordered = rules.stream().sorted(ORDER).toList();
        int repeats = (int) ordered.stream().filter(rule -> rule.method() == SynapheiaManifest.Method.REPEAT).count();
        return SynapheiaService.publish(new SynapheiaManifest.Prepared(ordered, "native, older-pack", 0,
                repeats, ordered.size() - repeats, 0));
    }
}
