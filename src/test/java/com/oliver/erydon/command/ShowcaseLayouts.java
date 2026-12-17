package com.oliver.erydon.command;

import com.oliver.erydon.block.CeilingBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SignBlock;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.LinkedHashMap;
import java.util.Map;

import static net.minecraft.util.math.Direction.*;

/** Local coordinates. Visitors enter from the north at floor level y=1. */
final class ShowcaseLayouts {
    private static final BlockState STONE = state("glacium_block");
    private static final BlockState ASHLAR = state("glacium_ashlar_block");
    private static final BlockState RUSTIC = state("glacium_rusticated_block");
    private static final BlockState DARK = state("nerium_block");
    private static final BlockState TRIM = state("nerium_trim_bronze_block");
    private static final BlockState BRONZE = state("glacium_rosette_bronze_block");
    private static final BlockState LIGHT = state("mielonyx_diaphanes_light_wall");
    private static final BlockState FIRE = state("glacium_brazier");

    final Map<BlockPos, BlockState> cells = new LinkedHashMap<>();
    final Map<BlockPos, String> labels = new LinkedHashMap<>();

    static ShowcaseLayouts design(ErydonBlockTypeShowcase.Style style) {
        var layout = new ShowcaseLayouts();
        layout.pavement(style.width, style.depth, style == ErydonBlockTypeShowcase.Style.GOTHIC);
        switch (style) {
            case GEORGIAN -> layout.georgian();
            case GOTHIC -> layout.gothic();
        }
        return layout;
    }

    private static BlockState state(String path) {
        return Registries.BLOCK.getOrEmpty(new Identifier("erydon", path))
                .orElseThrow(() -> new IllegalArgumentException("Missing block " + path)).getDefaultState();
    }

    private static BlockState facing(String path, Direction face) {
        return state(path).with(Properties.HORIZONTAL_FACING, face);
    }

    private void put(int x, int y, int z, BlockState state) {
        cells.put(new BlockPos(x, y, z), state);
    }

    private void fill(int x1, int y1, int z1, int x2, int y2, int z2, BlockState state) {
        for (int y = y1; y <= y2; y++) for (int z = z1; z <= z2; z++) {
            for (int x = x1; x <= x2; x++) put(x, y, z, state);
        }
    }

    private void sign(int x, int z, String key) {
        var pos = new BlockPos(x, 1, z);
        if (cells.containsKey(pos)) throw new IllegalStateException("Obstructed sign " + key);
        put(x, 1, z, Blocks.DARK_OAK_SIGN.getDefaultState().with(SignBlock.ROTATION, 8));
        labels.put(pos, key);
    }

    private void pavement(int width, int depth, boolean gothic) {
        int centre = width / 2;
        var field = state("glacium_herringbone_grout_block");
        var runner = state(gothic ? "sanguenite_block" : "glacium_nerium_weave_bronze_block");
        var medallion = state(gothic ? "sanguenite_quatrefoil_bronze_block" : "glacium_rosette_bronze_block");
        for (int z = 0; z < depth; z++) for (int x = 0; x < width; x++) {
            int dx = Math.abs(x - centre);
            int edge = Math.min(centre - dx, Math.min(z, depth - 1 - z));
            var tile = edge == 0 ? ASHLAR : edge == 1 ? TRIM : field;
            if (z < depth - 2) {
                if (dx == 2) tile = TRIM;
                if (dx < 2) tile = dx == 0 && z % 3 == 2 ? medallion : runner;
            }
            if (z == 0 && dx <= 2) tile = facing("glacium_stairs", SOUTH);
            put(x, 0, z, tile);
        }
    }

    // Frame a recessed, illuminated firebox. Keep real air inside the frame.
    private void hearth(int centre, int z, String family) {
        var frame = facing("glacium_surround_" + family, SOUTH);
        for (int x = centre - 2; x <= centre + 2; x++) {
            put(x, 1, z, frame);
            put(x, 4, z, frame);
            if (Math.abs(x - centre) == 2) fill(x, 2, z, x, 3, z, frame);
            else fill(x, 1, z + 1, x, 4, z + 1, DARK);
        }
        put(centre, 2, z + 1, FIRE);
        cells.remove(new BlockPos(centre, 3, z + 1));
        fill(centre - 1, 1, z + 2, centre + 1, 4, z + 2, RUSTIC);
        for (int x : new int[]{centre - 3, centre + 3}) put(x, 3, z, LIGHT.with(Properties.HORIZONTAL_FACING, SOUTH));
    }

    private void georgian() {
        // Balustrade with splayed returns, then two low walls for comparing coping profiles.
        for (int side : new int[]{-1, 1}) {
            for (int i = 0; i <= 6; i++) {
                int x = 14 + (6 + i) * side;
                put(x, 1, 2, state("glacium_wall_georgian"));
                put(x, 1, 6, RUSTIC);
                put(x, 2, 6, state(side < 0 ? "glacium_coping_georgian" : "glacium_coping_georgian_grand"));
            }
            for (int i : new int[]{5, 13}) {
                int x = 14 + i * side;
                put(x, 1, 3, state("glacium_wall_georgian"));
                fill(x, 1, 6, x, 2, 6, STONE);
                put(x, 3, 6, state("glacium_oil_burner"));
            }
        }

        // The two window ranges flank a projecting entrance with a five-block arch.
        fill(2, 1, 18, 26, 6, 18, ASHLAR);
        fill(2, 6, 9, 26, 6, 9, STONE);
        for (int side : new int[]{-1, 1}) {
            int end = 14 + 12 * side;
            fill(end, 1, 9, end, 6, 18, ASHLAR);
            for (int z : new int[]{10, 14}) {
                fill(end, 1, z, end, 4, z + 2, facing("glacium_window_french_georgian", side < 0 ? WEST : EAST));
            }
            for (int i = 4; i <= 12; i++) {
                int x = 14 + i * side;
                fill(x, 1, 9, x, 5, 9, i % 4 == 0 ? RUSTIC : ASHLAR);
                if (i % 4 != 0) fill(x, 1, 9, x, 4, 9, facing("glacium_window_french_georgian", NORTH));
                else put(x, 3, 8, LIGHT.with(Properties.HORIZONTAL_FACING, SOUTH));
            }
            int pier = 14 + 3 * side;
            fill(pier, 1, 7, pier, 6, 7, RUSTIC);
            fill(pier, 6, 8, pier, 6, 9, STONE);
            fill(14 + 4 * side, 1, 7, 14 + 4 * side, 5, 7, state("glacium_column_circular"));
            fill(14 + 2 * side, 1, 7, 14 + 2 * side, 3, 7, facing("glacium_arch_georgian", NORTH));
            // Single, paired and triple alcoves, with space between the runs.
            for (int i : new int[]{4, 5, 6, 8, 9, 11}) {
                int x = 14 + i * side;
                fill(x, 1, 17, x, 4, 17, facing("glacium_alcove_georgian", NORTH));
            }
        }
        fill(12, 4, 7, 16, 5, 7, facing("glacium_arch_georgian", NORTH));
        fill(10, 6, 7, 18, 6, 7, STONE);
        hearth(14, 17, "georgian");

        // Deep eaves over the French windows, returned interior mouldings and two ceiling finishes.
        fill(1, 7, 8, 27, 7, 19, STONE);
        fill(9, 7, 6, 19, 7, 8, STONE);
        var cornice = facing("glacium_cornice_georgian", SOUTH);
        for (int x = 2; x <= 26; x++) {
            if (Math.abs(x - 14) > 3) put(x, 6, 8, cornice);
            if (x > 2 && x < 26) {
                put(x, 6, 10, facing("glacium_cornice_georgian", NORTH));
                put(x, 6, 17, cornice);
            }
        }
        fill(10, 6, 6, 18, 6, 6, cornice);
        for (int z = 11; z <= 16; z++) {
            put(3, 6, z, facing("glacium_cornice_georgian", WEST));
            put(25, 6, z, facing("glacium_cornice_georgian", EAST));
            for (int x = 4; x <= 24; x++) {
                boolean black = Math.abs(x - 14) <= 3;
                var panel = state("glacium_ceiling_coffered_georgian_" + (black ? "black" : "white") + "_small");
                if (black) panel = panel.with(CeilingBlock.FINISH,
                        CeilingBlock.CeilingFinish.GLOSS);
                if (x % 4 == 2 && (z == 12 || z == 15)) panel = panel.with(CeilingBlock.LIGHT,
                        CeilingBlock.CeilingLight.LOW);
                put(x, 6, z, panel);
            }
        }

        // Low Hesperion roof with a separate stone pediment and paired chimney stacks.
        fill(3, 8, 10, 25, 8, 17, state("hesperion_block"));
        fill(2, 8, 9, 26, 8, 9, facing("hesperion_slope", NORTH));
        fill(2, 8, 18, 26, 8, 18, facing("hesperion_slope", SOUTH));
        for (int side : new int[]{-1, 1}) {
            int x = 14 + 12 * side;
            fill(x, 8, 10, x, 8, 17, facing("hesperion_slope", side < 0 ? WEST : EAST));
            fill(14 + 8 * side, 9, 15, 14 + 8 * side, 9, 16, RUSTIC);
            for (int z = 15; z <= 16; z++) put(14 + 8 * side, 10, z, state("glacium_chimney_circular"));
        }
        for (int y = 8; y <= 11; y++) {
            int half = 12 - y;
            fill(15 - half, y, 7, 13 + half, y, 10, ASHLAR);
            fill(14 - half, y, 6, 14 - half, y, 10, facing("glacium_slope", WEST));
            fill(14 + half, y, 6, 14 + half, y, 10, facing("glacium_slope", EAST));
        }
        put(14, 11, 6, state("glacium_slab"));
        put(14, 9, 7, BRONZE);

        sign(11, 1, "title");
        sign(5, 1, "wall");
        sign(7, 5, "coping");
        sign(21, 5, "grand");
        sign(11, 5, "arch");
        sign(19, 8, "window");
        sign(23, 11, "cornice");
        sign(16, 12, "ceiling");
        sign(6, 15, "alcove");
        sign(12, 15, "surround");
    }

    private void gothic() {
        var column = state("glacium_column_gothic");
        var arch = facing("glacium_arch_gothic", NORTH);
        var cornice = "glacium_cornice_gothic";
        var glass = "glacium_window_gothic";
        var slate = "kelastrion_slope";

        // Buttressed aisles with graduated lights. The high windows above the aisles
        // keep the spine of the hall bright without closing the views between bays.
        for (int side : new int[]{-1, 1}) {
            var out = side < 0 ? WEST : EAST;
            int wall = 10 + side * 8;
            int high = 10 + side * 3;
            int pier = 10 + side * 9;
            fill(wall, 1, 5, wall, 6, 23, ASHLAR);
            fill(high, 6, 5, high, 10, 23, ASHLAR);
            fill(pier, 6, 5, pier, 6, 23, facing(cornice, out.getOpposite()));
            for (int z : new int[]{5, 11, 17, 23}) {
                fill(pier, 1, z, pier, 5, z, RUSTIC);
                put(pier, 6, z, facing("glacium_slope", out));
                fill(high, 1, z, high, 5, z, RUSTIC);
                if (z == 11 || z == 17) {
                    fill(10 + 7 * side, 1, z, 10 + 7 * side, 6, z, RUSTIC);
                    put(10 + 6 * side, 4, z, LIGHT.with(Properties.HORIZONTAL_FACING, out));
                }
            }
            for (int z : new int[]{8, 14, 20}) {
                for (int dz = -1; dz <= 1; dz++) {
                    fill(wall, 2, z + dz, wall, 5 - Math.abs(dz), z + dz, facing(glass, out));
                    fill(high, 9, z + dz, high, 10 - Math.abs(dz), z + dz, facing(glass, out));
                }
            }
            for (int i = 4; i <= 7; i++) {
                int x = 10 + side * i;
                fill(x, 1, 5, x, 6, 5, ASHLAR);
                if (i <= 6) fill(x, 2, 5, x, 5 - Math.abs(i - 5), 5, facing(glass, NORTH));
                put(x, 6, 4, facing(cornice, SOUTH));
            }
            for (int i = 4; i <= 7; i++) {
                int x = 10 + side * i;
                int y = 10 - i / 2;
                fill(x, 7, 5, x, y - 1, 5, ASHLAR);
                fill(x, 7, 23, x, y - 1, 23, ASHLAR);
                String pitch = i % 2 == 0 ? "_shallow_upper" : "_shallow_lower";
                fill(x, y, 5, x, y, 23, facing(slate + pitch, out));
            }
            fill(wall, 7, 5, wall, 7, 23, state("kelastrion_slab"));
            int finial = 10 + 7 * side;
            fill(finial, 1, 4, finial, 8, 4, RUSTIC);
            put(finial, 9, 4, column);
            put(finial, 10, 4, FIRE);
            put(finial, 3, 3, LIGHT.with(Properties.HORIZONTAL_FACING, SOUTH));
            fill(high, 1, 4, high, 8, 4, RUSTIC);
            fill(high, 9, 4, high, 11, 4, column);
            put(10 + side * 4, 1, 2, TRIM);
            put(10 + side * 4, 2, 2, FIRE);
        }

        // Three transverse ribs on free-standing paired shafts.
        for (int z : new int[]{5, 11, 17}) {
            for (int x : new int[]{8, 12}) fill(x, 1, z, x, 5, z, column);
            fill(8, 6, z, 12, 9, z, arch);
            fill(8, 10, z, 12, 10, z, STONE);
        }
        fill(8, 10, 4, 12, 10, 4, facing(cornice, SOUTH));
        fill(2, 1, 23, 18, 6, 23, ASHLAR);
        fill(7, 7, 23, 13, 10, 23, ASHLAR);
        for (int x : new int[]{4, 5, 6, 14, 15, 16}) {
            fill(x, 1, 22, x, 5, 22, facing("glacium_alcove_gothic", NORTH));
        }
        hearth(10, 22, "gothic_ornate");

        // Ridge, two gables and tall lights over the rear hearth.
        for (int row = 0; row < 4; row++) {
            int y = 11 + row;
            int r = 4 - row;
            fill(11 - r, y, 5, 9 + r, y, 5, ASHLAR);
            fill(11 - r, y, 23, 9 + r, y, 23, ASHLAR);
            for (int side : new int[]{-1, 1}) {
                int x = 10 + r * side;
                fill(x, y, 4, x, y, 24, facing(slate, side < 0 ? WEST : EAST));
                put(x, y, 4, facing("glacium_slope", side < 0 ? WEST : EAST));
                if (r < 4) fill(x, y - 1, 6, x, y - 1, 22, ASHLAR);
            }
        }
        fill(10, 15, 4, 10, 15, 24, state("kelastrion_slab"));
        fill(10, 14, 4, 10, 14, 24, STONE);
        for (int dx = -2; dx <= 2; dx++) {
            fill(10 + dx, 6, 23, 10 + dx, 13 - Math.abs(dx), 23, facing(glass, SOUTH));
            if (Math.abs(dx) < 2) fill(10 + dx, 11, 5, 10 + dx, 13 - Math.abs(dx), 5, facing(glass, NORTH));
        }
        for (int z : new int[]{5, 23}) {
            put(10, 15, z, STONE);
            put(10, 16, z, state("glacium_oil_burner"));
        }
        for (int z : new int[]{8, 14, 20}) {
            fill(10, 8, z, 10, 13, z, state("mielonyx_diaphanes_light_pendant"));
        }

        sign(8, 1, "title");
        sign(12, 3, "arch");
        sign(5, 3, "window");
        sign(15, 3, "cornice");
        sign(8, 9, "column");
        sign(5, 20, "alcove");
        sign(12, 20, "surround");
    }
}
