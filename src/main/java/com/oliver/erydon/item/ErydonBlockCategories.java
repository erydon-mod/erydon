package com.oliver.erydon.item;

import com.oliver.erydon.util.ErydonIdNaming;
import com.oliver.erydon.migration.ErydonIdMigration;
import net.minecraft.text.Text;

import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;

public final class ErydonBlockCategories {
    private static final Set<String> MATERIAL_PREFIXES = Set.copyOf(ErydonMaterialSources.materialPrefixes());
    private static final Set<String> NON_STANDARD_FINISH_TOKENS = Set.of(
            "aged", "ashlar", "hewn", "rusticated", "rock", "weave", "herringbone", "tiled",
            "trim", "guilloche", "quatrefoil", "rosette", "rose", "diaphanes");

    private ErydonBlockCategories() {
    }

    public static boolean belongsToMaterial(String path, String material) {
        return path.equals(material)
                || path.startsWith(material + "_");
    }

    public static boolean isSlab(String path) {
        return matchesSuffix(path, "_slab");
    }

    public static boolean isFullBlock(String path) {
        return ErydonIdNaming.withoutAged(ErydonIdMigration.canonicalPath(path)).endsWith("_block");
    }

    /** Plain stone forms share the requested polished, honed and mirror search vocabulary. */
    public static boolean isStandardFinish(String path) {
        String[] tokens = ErydonIdMigration.canonicalPath(path).split("_");
        if (tokens.length < 2 || !MATERIAL_PREFIXES.contains(tokens[0])) {
            return false;
        }
        for (int index = 1; index < tokens.length; index++) {
            if (NON_STANDARD_FINISH_TOKENS.contains(tokens[index])) {
                return false;
            }
        }
        return true;
    }

    public static boolean isStairs(String path) {
        return matchesSuffix(path, "_stairs")
                || matchesSuffix(path, "_stairs_shallow_bottom")
                || matchesSuffix(path, "_stairs_shallow_top")
                || matchesSuffix(path, "_stairs_spiral_large");
    }

    public static boolean isWall(String path) {
        return (matchesSuffix(path, "_wall") || matchesSuffix(path, "_wall_georgian") || matchesSuffix(path, "_wall_gothic")) && !isLight(path);
    }

    public static boolean isLayer(String path) {
        return path.contains("_arch_layer_")
                || matchesSuffix(path, "_layer")
                || matchesSuffix(path, "_layer_multiface")
                || matchesSuffix(path, "_layer_vertical");
    }

    public static boolean isSliceOrPost(String path) {
        return matchesSuffix(path, "_vertical_slice")
                || matchesSuffix(path, "_horizontal_slice")
                || matchesSuffix(path, "_slice_vertical")
                || matchesSuffix(path, "_slice_horizontal")
                || matchesSuffix(path, "_post");
    }

    public static boolean isSlope(String path) {
        return ErydonIdMigration.legacyResourcePath(ErydonIdMigration.canonicalPath(path)).contains("_slope");
    }

    public static boolean isWindow(String path) {
        return path.contains("_window_");
    }

    public static boolean isLight(String path) {
        return matchesSuffix(path, "_light_modern")
                || matchesSuffix(path, "_light_wall")
                || matchesSuffix(path, "_light_pendant");
    }

    public static boolean isColumn(String path) {
        return path.contains("_column_");
    }

    public static boolean isEktabron(String path) {
        return matchesSuffix(path, "_ektabron");
    }

    public static boolean isArch(String path) {
        return path.contains("_arch_") && !isWindow(path);
    }

    public static boolean isAlcove(String path) {
        return path.contains("_alcove_");
    }

    public static boolean isCornice(String path) {
        return path.contains("_cornice_");
    }

    public static boolean isChimney(String path) {
        return path.contains("_chimney_");
    }

    public static boolean isSurround(String path) {
        return path.contains("_surround_");
    }

    public static boolean isCover(String path) {
        return path.startsWith("cover_");
    }

    public static boolean isCeiling(String path) {
        return path.contains("ceiling_coffered");
    }

    public static boolean isGlass(String path) {
        return path.startsWith("glazing_") || path.contains("_diaphanes");
    }

    public static boolean isWeave(String path) {
        return path.contains("_weave_");
    }

    public static boolean isDecoratedBlock(String path) {
        String legacyPath = ErydonIdMigration.legacyResourcePath(path);
        return legacyPath.contains("_block_bronzetrim")
                || legacyPath.contains("_block_silvertrim")
                || legacyPath.contains("_block_bronzeguilloche")
                || legacyPath.contains("_block_silverguilloche")
                || legacyPath.contains("_block_bronzequatrefoil")
                || legacyPath.contains("_block_silverquatrefoil")
                || legacyPath.contains("_block_bronzerose")
                || legacyPath.contains("_block_silverrose")
                || isCanonicalDecoratedShape(path);
    }

    private static boolean isCanonicalDecoratedShape(String path) {
        return path.contains("_trim_bronze_")
                || path.contains("_trim_silver_")
                || path.contains("_guilloche_bronze_")
                || path.contains("_guilloche_silver_")
                || path.contains("_quatrefoil_bronze_")
                || path.contains("_quatrefoil_silver_")
                || path.contains("_rosette_bronze_")
                || path.contains("_rosette_silver_");
    }

    public static boolean isAged(String path) {
        return ErydonIdNaming.isAged(path);
    }

    public static boolean isArchitecture(String path) {
        return isArch(path)
                || isAlcove(path)
                || isColumn(path)
                || isEktabron(path)
                || isChimney(path)
                || isCornice(path)
                || isSurround(path)
                || isWindow(path);
    }

    public static List<String> searchTerms(String path) {
        LinkedHashSet<String> terms = new LinkedHashSet<>(ErydonMaterialSources.findSearchTerms(path));
        terms.add("erydon");
        terms.addAll(ErydonIdMigration.searchTermsForCanonicalPath(path));

        if (isStandardFinish(path)) {
            addAll(terms, "polished", "honed", "ganosis", "mirror");
            terms.add(Text.translatable("search.erydon.standard_finish").getString());
        }

        if (isFullBlock(path)) {
            addAll(terms, "block", "blocks", "full block", "full cube");
            terms.add(Text.translatable("search.erydon.full_block").getString());
        }

        if (isStairs(path)) {
            addAll(terms, "steps", "staircase");
            if (path.contains("shallow")) {
                terms.add("shallow steps");
            }
            if (path.contains("spiral")) {
                terms.add("spiral staircase");
            }
        }
        if (path.endsWith("_coping_georgian") || path.endsWith("_coping_georgian_grand")) {
            addAll(terms, "coping", "wall cap", "capping", "wall top", "capstone", "georgian");
            if (path.endsWith("_coping_georgian_grand")) addAll(terms, "grand coping", "large coping", "large wall cap");
        }
        if (isLayer(path)) {
            addAll(terms, "thin", "cladding", "panel");
        }
        if (path.endsWith("_slope_vertical_layer")) {
            addAll(terms, "vertical slope layer", "diagonal layer", "diagonal wall", "diagonal cladding", "eighth");
            terms.add(Text.translatable("search.erydon.slope_vertical_layer").getString());
        }
        if (isSliceOrPost(path)) {
            addAll(terms, "thin", "slice", "eighth");
            if (ErydonIdNaming.withoutAged(path).endsWith("_post")) {
                addAll(terms, "beam", "rod");
            }
        }
        if (isSlope(path)) {
            addAll(terms, "ramp", "wedge", "roof");
        }
        if (isWall(path)) {
            addAll(terms, "fence", "barrier");
            if (path.endsWith("_wall_gothic")) addAll(terms, "balustrade", "tracery", "quatrefoil", "pier");
        }
        if (isGlass(path)) {
            addAll(terms, "glass", "pane", "transparent");
        }
        if (path.startsWith("glazing_framed_") && path.endsWith("_vertical_diagonal")) {
            addAll(terms, "vertical diagonal", "diagonal glazing", "upright diagonal", "vertical slope", "slope vertical");
            terms.add(Text.translatable("search.erydon." + path).getString());
        }
        if (isWindow(path)) {
            addAll(terms, "window", "frame");
            if (path.endsWith("_window_modern")) addAll(terms, "casement", "faceted", "crystal");
            if (path.endsWith("_window_romanesque")) addAll(terms, "casement", "oculus", "paired arch", "crystal");
            if (path.endsWith("_window_byzantine")) addAll(terms, "casement", "sun fan", "fanlight", "crystal");
            if (path.endsWith("_window_gothic")) {
                addAll(terms, "gothic window", "pointed arch", "lancet", "tracery", "leaded glass", "diamond panes");
                terms.add(Text.translatable("search.erydon.window_gothic").getString());
            }
        }
        if (isLight(path)) {
            addAll(terms, "lamp", "glow");
        }
        if (path.endsWith("_column_circular_pilaster")) {
            addAll(terms, "pilaster", "circular pilaster", "half-round column", "attached column", "engaged column");
            terms.add(Text.translatable("search.erydon.column_circular_pilaster").getString());
        }
        if (isColumn(path)) {
            addAll(terms, "pillar", "support", "capital", "column capital",
                    "guilloche", "guilloche capital", "byzantine", "byzantine capital");
        }
        if (isEktabron(path)) {
            addAll(terms, "ektabron", "expandable plinth", "expanding plinth", "circular plinth",
                    "round plinth", "plinth", "pedestal", "round base", "circular base",
                    "reeded", "fluted", "carved", "stackable", "resizable", "architecture");
            terms.add(Text.translatable("search.erydon.ektabron").getString());
        }
        if (isAlcove(path)) {
            addAll(terms, "alcove", "niche");
            if (path.endsWith("_alcove_byzantine")) addAll(terms, "shell", "guilloche");
        }
        if (isArch(path)) {
            addAll(terms, "archway", "doorway");
            if (isLayer(path)) {
                addAll(terms, "arch layer", "arch layers", "vertical layer", "thin arch", "profiled arch", "eighth");
                terms.add(Text.translatable("search.erydon.arch_layer").getString());
            }
        }
        if (isCornice(path) || isSurround(path) || isDecoratedBlock(path)) {
            addAll(terms, "trim", "decorative");
        }
        if (isCover(path)) {
            addAll(terms, "cover", "panel");
        }
        if (isCeiling(path)) {
            addAll(terms, "ceiling", "coffered");
        }
        if (isWeave(path)) {
            addAll(terms, "mixed", "stone weave");
        }
        if (isAged(path)) {
            addAll(terms, "aged", "weathered");
        }
        if (path.contains("_ashlar")) {
            terms.add("masonry");
        }
        if (path.contains("_herringbone_")) {
            terms.add("zigzag");
        }
        if (path.contains("_tiled_")) {
            addAll(terms, "tiled", "square tile", "stone tile", "grout", "paving");
            terms.add(Text.translatable("search.erydon.tiled").getString());
        }

        return List.copyOf(terms);
    }

    private static boolean matchesSuffix(String path, String suffix) {
        return ErydonIdNaming.matchesForm(ErydonIdMigration.legacyResourcePath(path), suffix);
    }

    private static void addAll(LinkedHashSet<String> terms, String... values) {
        terms.addAll(List.of(values));
    }
}
