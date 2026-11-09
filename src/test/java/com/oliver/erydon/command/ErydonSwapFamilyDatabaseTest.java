package com.oliver.erydon.command;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.ParseResults;
import com.oliver.erydon.Erydon;
import com.oliver.erydon.migration.ErydonIdMigration;
import com.oliver.erydon.util.ErydonIdNaming;
import net.minecraft.block.Block;
import net.minecraft.server.command.ServerCommandSource;
import net.minecraft.util.Identifier;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.NavigableSet;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.Collectors;
import java.util.stream.Stream;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.assertThrows;

class ErydonSwapFamilyDatabaseTest {
    @Test
    void glaciumHewnToRusticatedHasARealMultifaceDestination() throws IOException {
        assertCommandParses("swap box \"Glacium Hewn\" \"Glacium Rusticated\" 8304 68 3201 8239 99 3153");
        Set<String> paths = blockstatePaths();
        // A syntactically valid mapping is insufficient: both blocks must exist.
        for (String hewn : paths.stream().filter(p -> p.endsWith("_hewn_layer_multiface")).toList()) {
            String material = hewn.substring(0, hewn.length() - "_hewn_layer_multiface".length());
            String rusticated = material + "_rusticated_layer_multiface";
            assertTrue(paths.contains(rusticated), "Missing swap destination: " + rusticated);
            assertMapping("erydon", hewn, material + "_hewn", material + "_rusticated", rusticated);
            assertMapping("erydon", rusticated, material + "_rusticated", material + "_hewn", hewn);
        }
        assertTrue(paths.contains("glacium_rusticated_layer_multiface"));
        assertEquals(27, paths.stream().filter(p -> p.endsWith("_rusticated_layer_multiface")).count());
    }

    private static final Set<String> EXPECTED_MATERIAL_GROUPS = Set.of(
            "aganite_family",
            "aterzon_family",
            "borealis_family",
            "brectite_family",
            "calacattum_family",
            "chalstrom_family",
            "chrysonyx_family",
            "etruscus_family",
            "gelastrum_family",
            "glacium_family",
            "hesperion_family",
            "imperium_family",
            "kelastrion_family",
            "kylorion_family",
            "latmion_family",
            "laurentium_family",
            "mielonyx_family",
            "nerium_family",
            "noxoplis_family",
            "porphyros_family",
            "portorium_family",
            "psamatheon_family",
            "rosinium_family",
            "sanguenite_family",
            "selenephos_family",
            "solistra_family",
            "striatus_family"
    );

    @Test
    void catalogsEveryMaterialGroupIncludingChalstrom() {
        Set<String> materialGroups = ErydonSwapFamilyDatabase.canonicalKeys().stream()
                .filter(key -> key.endsWith("_family"))
                .collect(Collectors.toSet());

        assertEquals(EXPECTED_MATERIAL_GROUPS.size() + 1, materialGroups.size());
        assertTrue(materialGroups.containsAll(EXPECTED_MATERIAL_GROUPS));
        assertTrue(materialGroups.contains("bronze_family"));
        assertTrue(ErydonSwapFamilyDatabase.findFamily("chalstrom_family").isPresent());
    }

    @Test
    void everyMaterialGroupIsBackedByCurrentCanonicalBlockstates() throws IOException {
        Set<String> blockPaths = blockstatePaths();
        NavigableSet<String> availableSources = ErydonSwapFamilyDatabase.sourceKeys(blockPaths);

        assertTrue(availableSources.containsAll(EXPECTED_MATERIAL_GROUPS));
        assertTrue(availableSources.contains("chalstrom_family"));
    }

    @Test
    void targetsOfferPartialCataloguesAndAllowChangingFinish() throws IOException {
        Set<String> blockPaths = blockstatePaths();
        for (String source : EXPECTED_MATERIAL_GROUPS) {
            NavigableSet<String> targets = ErydonSwapFamilyDatabase.targetKeysForSource(source, blockPaths);
            assertFalse(targets.isEmpty(), source);
            assertFalse(targets.contains(source), source);
            for (String destination : EXPECTED_MATERIAL_GROUPS) {
                if (!source.equals(destination)) {
                    assertTrue(targets.contains(destination), source + " -> " + destination);
                }
            }
            assertTrue(targets.contains("aganite_aged"), source);
            assertTrue(targets.contains("psamatheon"), source);
        }
        assertTrue(ErydonSwapFamilyDatabase.targetKeysForSource("aganite", blockPaths).contains("aganite_aged"));
        assertTrue(ErydonSwapFamilyDatabase.targetKeysForSource("aganite_aged", blockPaths).contains("aganite"));
        assertTrue(ErydonSwapFamilyDatabase.targetKeysForSource("aganite_aged", blockPaths).contains("psamatheon_family"));
    }

    @Test
    void sourceOverlayShapesSwapAcrossCompleteMaterialFamilies() {
        ErydonSwapFamilyDatabase.FamilySpec target =
                ErydonSwapFamilyDatabase.findFamily("aganite_family").orElseThrow();
        for (String path : Set.of(
                "nerium_trim_bronze_layer_multiface",
                "nerium_trim_silver_slope_vertical_shallow_narrow",
                "nerium_guilloche_bronze_stairs_shallow_top",
                "nerium_quatrefoil_silver_slope_steep_lower",
                "nerium_rosette_bronze_stairs")) {
            ErydonSwapFamilyDatabase.FamilyMatch match = ErydonSwapFamilyDatabase
                    .match(new Identifier(Erydon.MOD_ID, path))
                    .orElseThrow(() -> new AssertionError("Overlay shape was not matched: " + path));
            assertEquals(path.replaceFirst("^nerium_", "aganite_"), match.targetPath(target), path);
        }
    }

    @Test
    void agedFamiliesRoundTripEveryCanonicalAgedBlockstate() throws IOException {
        Set<String> agedPaths = blockstatePaths().stream()
                .filter(ErydonIdNaming::isAged)
                .collect(Collectors.toCollection(TreeSet::new));

        assertTrue(agedPaths.size() > 1_000);
        for (String path : agedPaths) {
            ErydonSwapFamilyDatabase.FamilyMatch match = ErydonSwapFamilyDatabase
                    .match(new Identifier(Erydon.MOD_ID, path))
                    .orElseThrow(() -> new AssertionError("Aged block was not matched: " + path));
            assertTrue(ErydonIdNaming.isAged(match.family().canonicalKey()), path);
            assertEquals(path, match.targetPath(match.family()), path);
            assertFalse(path.endsWith("_aged"), path);
        }
    }

    @Test
    void tiledSwapsKeepTheFormAcrossMaterialsAndFinishes() {
        assertMapping("erydon", "calacattum_tiled_slope_steep_lower", "calacattum_tiled",
                "gelastrum_aged_tiled", "gelastrum_aged_tiled_slope_steep_lower");
        assertMapping("erydon", "gelastrum_aged_tiled_slice_vertical", "gelastrum_family",
                "portorium_family", "portorium_aged_tiled_slice_vertical");
    }

    @Test
    void publishedSuffixAgedAliasesResolveToCanonicalTargetIds() {
        ErydonSwapFamilyDatabase.FamilySpec source =
                ErydonSwapFamilyDatabase.findFamily("aganite_aged").orElseThrow();
        ErydonSwapFamilyDatabase.FamilySpec target =
                ErydonSwapFamilyDatabase.findFamily("chalstrom_aged").orElseThrow();

        String oldBlockPath = "aganite_block_aged";
        assertEquals("aganite_aged_block", ErydonIdMigration.canonicalPath(oldBlockPath));
        assertEquals("chalstrom_aged_block", ErydonSwapFamilyDatabase
                .match(new Identifier(Erydon.MOD_ID, oldBlockPath), source)
                .orElseThrow()
                .targetPath(target));

        String oldByzantinePath = "aganite_cornice_guilloche_aged";
        assertEquals("aganite_aged_cornice_byzantine", ErydonIdMigration.canonicalPath(oldByzantinePath));
        assertEquals("chalstrom_aged_cornice_byzantine", ErydonSwapFamilyDatabase
                .match(new Identifier(Erydon.MOD_ID, oldByzantinePath), source)
                .orElseThrow()
                .targetPath(target));
    }

    @Test
    void friendlyCommandNamesRoundTripWithoutUnderscores() throws Exception {
        assertEquals("Chalstrom Family", ErydonSwapFamilyDatabase.displayName("chalstrom_family"));
        assertEquals("\"Chalstrom Family\"", ErydonSwapFamilyDatabase.commandSuggestion("chalstrom_family"));
        assertEquals("chalstrom_family", ErydonSwapCommand.normalizeFamilyKey("Chalstrom Family"));
        assertEquals("chalstrom_family", ErydonSwapCommand.normalizeFamilyKey("\"Chalstrom Family\""));
        assertEquals("chalstrom_family", ErydonSwapCommand.normalizeFamilyKey("chalstrom-family"));
        assertEquals("chalstrom_family", ErydonSwapCommand.normalizeFamilyKey("erydon:chalstrom_family"));

        assertCommandParses("swap chunk \"Chalstrom Family\" \"Aganite Family\"");
        assertCommandParses("swap chunk chalstrom_family aganite_family");
    }

    @Test
    void materialSwapKeepsForcedArchitecturalStatesInsteadOfRebuildingThem() {
        ErydonSwapFamilyDatabase.FamilySpec source =
                ErydonSwapFamilyDatabase.findFamily("aganite_family").orElseThrow();
        ErydonSwapFamilyDatabase.FamilySpec target =
                ErydonSwapFamilyDatabase.findFamily("etruscus_family").orElseThrow();

        assertEquals("etruscus_cornice_georgian", ErydonSwapFamilyDatabase
                .match(new Identifier(Erydon.MOD_ID, "aganite_cornice_georgian"), source, target)
                .orElseThrow()
                .targetPath(target));
        assertEquals("etruscus_ceiling_coffered_georgian_black_small", ErydonSwapFamilyDatabase
                .match(new Identifier(Erydon.MOD_ID, "aganite_ceiling_coffered_georgian_black_small"), source, target)
                .orElseThrow()
                .targetPath(target));
        assertEquals(Block.NOTIFY_LISTENERS | Block.FORCE_STATE, ErydonSwapCommand.materialSwapFlags());
    }

    @Test
    void materialFamiliesSwapCompanionBlocksInsideTheirOwnNamespaces() {
        ErydonSwapFamilyDatabase.FamilySpec source =
                ErydonSwapFamilyDatabase.findFamily("aganite_family").orElseThrow();
        ErydonSwapFamilyDatabase.FamilySpec target =
                ErydonSwapFamilyDatabase.findFamily("etruscus_family").orElseThrow();

        assertEquals(
                new Identifier(ErydonSwapFamilyDatabase.DAEDALON_MOD_ID, "etruscus_athena_statue"),
                ErydonSwapFamilyDatabase.match(
                                new Identifier(ErydonSwapFamilyDatabase.DAEDALON_MOD_ID, "aganite_athena_statue"),
                                source,
                                target)
                        .orElseThrow()
                        .targetId(target));
        assertEquals(
                new Identifier(ErydonSwapFamilyDatabase.THEMELIOS_MOD_ID, "etruscus_stairs"),
                ErydonSwapFamilyDatabase.match(
                                new Identifier(ErydonSwapFamilyDatabase.THEMELIOS_MOD_ID, "aganite_stairs"),
                                source,
                                target)
                        .orElseThrow()
                        .targetId(target));
    }

    @Test
    void companionAgedIdsAndDaedalonSpartanOrderingRoundTrip() {
        ErydonSwapFamilyDatabase.FamilySpec source =
                ErydonSwapFamilyDatabase.findFamily("aganite_aged").orElseThrow();
        ErydonSwapFamilyDatabase.FamilySpec target =
                ErydonSwapFamilyDatabase.findFamily("etruscus_aged").orElseThrow();

        assertEquals(
                new Identifier(ErydonSwapFamilyDatabase.THEMELIOS_MOD_ID, "etruscus_aged_cylinder_small"),
                ErydonSwapFamilyDatabase.match(
                                new Identifier(
                                        ErydonSwapFamilyDatabase.THEMELIOS_MOD_ID,
                                        "aganite_aged_cylinder_small"),
                                source,
                                target)
                        .orElseThrow()
                        .targetId(target));
        assertEquals(
                new Identifier(
                        ErydonSwapFamilyDatabase.DAEDALON_MOD_ID,
                        "statue_spartan_promachos_etruscus_aged"),
                ErydonSwapFamilyDatabase.match(
                                new Identifier(
                                        ErydonSwapFamilyDatabase.DAEDALON_MOD_ID,
                                        "statue_spartan_promachos_aganite_aged"),
                                source,
                                target)
                        .orElseThrow()
                        .targetId(target));

        ErydonSwapFamilyDatabase.FamilySpec allErydon = ErydonSwapFamilyDatabase
                .findFamily(ErydonSwapFamilyDatabase.ALL_ERYDON_BLOCKS_KEY)
                .orElseThrow();
        assertTrue(ErydonSwapFamilyDatabase.match(
                new Identifier(ErydonSwapFamilyDatabase.DAEDALON_MOD_ID, "aganite_aged_athena_statue"),
                allErydon,
                target).isEmpty());
    }

    @Test
    void missingCompanionCounterpartsDoNotHideValidConversions() {
        Set<Identifier> completeRegistry = Set.of(
                new Identifier(Erydon.MOD_ID, "aganite_block"),
                new Identifier(Erydon.MOD_ID, "etruscus_block"),
                new Identifier(ErydonSwapFamilyDatabase.DAEDALON_MOD_ID, "aganite_athena_statue"),
                new Identifier(ErydonSwapFamilyDatabase.DAEDALON_MOD_ID, "etruscus_athena_statue"),
                new Identifier(
                        ErydonSwapFamilyDatabase.DAEDALON_MOD_ID,
                        "statue_spartan_promachos_aganite_aged"),
                new Identifier(
                        ErydonSwapFamilyDatabase.DAEDALON_MOD_ID,
                        "statue_spartan_promachos_etruscus_aged"),
                new Identifier(ErydonSwapFamilyDatabase.THEMELIOS_MOD_ID, "aganite_aged_cylinder_small"),
                new Identifier(ErydonSwapFamilyDatabase.THEMELIOS_MOD_ID, "etruscus_aged_cylinder_small"),
                new Identifier("minecraft", "stone")
        );

        assertTrue(ErydonSwapFamilyDatabase.targetKeysForSourceIds("aganite_family", completeRegistry)
                .contains("etruscus_family"));

        Set<Identifier> incompleteRegistry = new TreeSet<>(completeRegistry);
        incompleteRegistry.remove(new Identifier(
                ErydonSwapFamilyDatabase.DAEDALON_MOD_ID,
                "statue_spartan_promachos_etruscus_aged"));
        assertTrue(ErydonSwapFamilyDatabase
                .targetKeysForSourceIds("aganite_family", incompleteRegistry)
                .contains("etruscus_family"));
    }

    @Test
    void plainFinishNamesAreExplicitAndLegacyNamesRemainAliases() throws Exception {
        assertEquals("Aganite Polished", ErydonSwapFamilyDatabase.displayName("aganite"));
        for (String material : Set.of("kelastrion", "latmion", "psamatheon")) {
            assertTrue(ErydonSwapFamilyDatabase.displayName(material).endsWith(" Honed"));
            assertEquals(ErydonSwapFamilyDatabase.findFamily(material),
                    ErydonSwapFamilyDatabase.findFamily(material + "_honed"));
        }
        assertEquals(ErydonSwapFamilyDatabase.findFamily("aganite"),
                ErydonSwapFamilyDatabase.findFamily("aganite_polished"));
        for (String material : com.oliver.erydon.HighPolishSettings.MATERIALS) {
            for (String suffix : Set.of("honed", "polished", "ganosis", "mirror")) {
                assertEquals(ErydonSwapFamilyDatabase.findFamily(material),
                        ErydonSwapFamilyDatabase.findFamily(material + "_" + suffix));
            }
        }
        assertCommandParses("swap chunk \"Aganite Polished\" \"Psamatheon Honed\"");
        assertCommandParses("swap chunk \"Glacium Mirror\" \"Kelastrion Polished\"");
        assertMapping("erydon", "glacium_block", "glacium_mirror", "kelastrion_polished", "kelastrion_block");
        assertCommandParses("swap chunk \"Glacium Ganosis\" \"Kelastrion Polished\"");
        assertMapping("erydon", "glacium_block", "glacium_ganosis", "kelastrion_polished", "kelastrion_block");
        assertCommandParses("swap radius \"Aganite Family\" \"Aganite Aged\" 8");
        assertCommandParses("swap box all_family_blocks bronze ~ ~ ~ ~2 ~2 ~2");
    }

    @Test
    void groupsAndFinishesHaveConsistentMappingInBothDirections() {
        assertMapping("erydon", "aganite_aged_arch_gothic", "aganite_family", "aganite_polished", "aganite_arch_gothic");
        assertMapping("erydon", "aganite_arch_gothic", "aganite_family", "aganite_aged", "aganite_aged_arch_gothic");
        assertMapping("erydon", "aganite_aged_arch_gothic", "aganite_aged", "psamatheon_family", "psamatheon_aged_arch_gothic");
        assertMapping("erydon", "aganite_ashlar_slab", "aganite_family", "psamatheon_honed", "psamatheon_slab");
        assertMapping("erydon", "aganite_trim_bronze_stairs", "aganite_family", "aganite_aged", "aganite_aged_stairs");
        assertMapping("erydon", "chalstrom_calacattum_weave_bronze_block", "chalstrom_family", "aganite_polished", "aganite_block");
        assertMapping("erydon", "chalstrom_calacattum_weave_bronze_block", "chalstrom_family", "aganite_family", "aganite_calacattum_weave_bronze_block");
    }

    @Test
    void commandValidationAcceptsMixedScopesAndRejectsAliasesOfTheSameFinish() throws Exception {
        var pair = ErydonSwapCommand.resolveFamilies("Aganite Family", "Aganite Aged");
        assertEquals("aganite_family", pair.fromFamily().canonicalKey());
        assertEquals("aganite_aged", pair.toFamily().canonicalKey());
        ErydonSwapCommand.resolveFamilies("Aganite Aged", "Psamatheon Family");
        ErydonSwapCommand.resolveFamilies("All Family Blocks", "Bronze");
        assertThrows(com.mojang.brigadier.exceptions.CommandSyntaxException.class,
                () -> ErydonSwapCommand.resolveFamilies("aganite", "Aganite Polished"));
        assertThrows(com.mojang.brigadier.exceptions.CommandSyntaxException.class,
                () -> ErydonSwapCommand.resolveFamilies("Aganite Family", "All Daedalon Blocks"));
    }

    @Test
    void polishedSourcesExcludeAgedAndDecoratedFinishes() {
        var polished = ErydonSwapFamilyDatabase.findFamily("aganite_polished").orElseThrow();
        for (String suffix : Set.of("aged_block", "ashlar_block", "trim_bronze_block", "guilloche_silver_stairs")) {
            assertTrue(ErydonSwapFamilyDatabase.match(new Identifier("erydon", "aganite_" + suffix), polished).isEmpty());
        }
    }

    @Test
    void bronzeAndAllSourcesCoverCompanionsWithoutCrossingNamespaces() {
        assertMapping("daedalon", "bronze_athena_statue", "bronze", "aganite_aged", "aganite_aged_athena_statue");
        assertMapping("daedalon", "statue_spartan_promachos_aganite_aged", "aganite_aged", "bronze", "bronze_spartan_promachos_statue");
        assertMapping("daedalon", "bronze_spartan_promachos_statue", "bronze", "aganite", "statue_spartan_promachos_aganite");
        assertMapping("daedalon", "aganite_aged_gothic_frieze", "all_family_blocks", "psamatheon_honed", "psamatheon_gothic_frieze");
        assertMapping("themelios", "aganite_aged_cylinder_small", "all_family_blocks", "latmion_family", "latmion_aged_cylinder_small");
        assertMapping("themelios", "aganite_aged_cylinder_small", "all_themelios_blocks", "latmion_honed", "latmion_cylinder_small");
        assertTrue(ErydonSwapFamilyDatabase.match(new Identifier("daedalon", "aganite_athena_statue"),
                ErydonSwapFamilyDatabase.findFamily("all_themelios_blocks").orElseThrow()).isEmpty());
        assertTrue(ErydonSwapFamilyDatabase.match(new Identifier("minecraft", "stone")).isEmpty());
    }

    @Test
    void suggestionsRequireAnActualDifferentCounterpartInTheSameNamespace() {
        Set<Identifier> ids = Set.of(new Identifier("daedalon", "aganite_athena_statue"),
                new Identifier("themelios", "etruscus_athena_statue"),
                new Identifier("daedalon", "bronze_athena_statue"));
        var targets = ErydonSwapFamilyDatabase.targetKeysForSourceIds("aganite_polished", ids);
        assertTrue(targets.contains("bronze"));
        assertFalse(targets.contains("etruscus"));
        assertFalse(targets.contains("aganite_family"));
        assertTrue(ErydonSwapFamilyDatabase.targetKeysForSourceIds("all_erydon_blocks", ids).isEmpty());
        assertTrue(ErydonSwapFamilyDatabase.targetKeysForSourceIds("all_family_blocks", ids).contains("bronze"));
    }

    private static void assertMapping(String namespace, String id, String source, String target, String expected) {
        var from = ErydonSwapFamilyDatabase.findFamily(source).orElseThrow();
        var to = ErydonSwapFamilyDatabase.findFamily(target).orElseThrow();
        var match = ErydonSwapFamilyDatabase.match(new Identifier(namespace, id), from, to).orElseThrow();
        assertEquals(new Identifier(namespace, expected), match.targetId(to));
    }

    private static void assertCommandParses(String command) {
        CommandDispatcher<ServerCommandSource> dispatcher = new CommandDispatcher<>();
        dispatcher.register(ErydonSwapCommand.createCommand());
        ParseResults<ServerCommandSource> parsed = dispatcher.parse(command, null);
        assertFalse(parsed.getReader().canRead(), command + " left unread input: " + parsed.getReader().getRemaining());
        assertTrue(parsed.getExceptions().isEmpty(), command + " failed: " + parsed.getExceptions());
    }

    private static Set<String> blockstatePaths() throws IOException {
        Path root = Path.of("src", "main", "resources", "assets", Erydon.MOD_ID, "blockstates");
        try (Stream<Path> files = Files.list(root)) {
            return files
                    .filter(path -> path.getFileName().toString().endsWith(".json"))
                    .map(path -> path.getFileName().toString())
                    .map(name -> name.substring(0, name.length() - ".json".length()))
                    .collect(Collectors.toUnmodifiableSet());
        }
    }
}
