package com.oliver.erydon.block;

import com.google.gson.JsonParser;
import static com.oliver.erydon.block.ColumnComponents.*;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.function.Supplier;

/** Shared native geometry. Physics reads fixed mod resources on both logical sides. */
final class ArchitecturalInteractionShapes {
    private static final Map<String, List<double[]>> COMPONENTS = load();
    private static final AtomicReferenceArray<VoxelShape> SINGLE =
            new AtomicReferenceArray<>(Family.values().length * FORM_COUNT * 2);
    private static final AtomicReferenceArray<VoxelShape> LARGE = new AtomicReferenceArray<>(FORM_COUNT * 12);
    private static final AtomicReferenceArray<VoxelShape> SURROUND =
            new AtomicReferenceArray<>(SurroundStyle.values().length * SurroundBlock.Section.values().length * 4);
    private static final AtomicReferenceArray<VoxelShape> ALCOVE =
            new AtomicReferenceArray<>(AlcoveBlock.GeometryProfile.values().length * 4 * 6 * 4);
    private static final AtomicReferenceArray<VoxelShape> ARCH =
            new AtomicReferenceArray<>(ArchRomanesqueBlock.Arrangement.values().length * 2 * 4 * 2);

    private ArchitecturalInteractionShapes() { }

    static VoxelShape arch(BlockState state) {
        var arrangement = state.get(ArchRomanesqueBlock.ARRANGEMENT);
        var facing = state.get(ArchRomanesqueBlock.FACING);
        boolean reflected = state.get(ArchRomanesqueBlock.REFLECTED);
        boolean gothic = state.getBlock() instanceof ArchGothicBlock;
        int key = ((arrangement.ordinal() * 2 + (gothic ? 1 : 0)) * 4 + facing.getHorizontal()) * 2 + (reflected ? 1 : 0);
        VoxelShape result = ARCH.get(key);
        if (result != null) return result;
        return prepare(ARCH, key, () -> {
            String folder = gothic ? "arch_gothic" : "arch_modern";
            List<double[]> north = new ArrayList<>();
            if (arrangement.corner() != ArchRomanesqueBlock.Corner.NONE)
                addArch(north, folder, "corner_" + arrangement.corner().asString(), !arrangement.cornerFlip());
            if (arrangement.sideL() != ArchRomanesqueBlock.Side.NONE)
                addArch(north, folder, "side_" + arrangement.sideL().asString(), true);
            if (arrangement.sideR() != ArchRomanesqueBlock.Side.NONE)
                addArch(north, folder, "side_" + arrangement.sideR().asString(), false);
            if (!gothic && arrangement.upperL() != ArchRomanesqueBlock.Upper.NONE)
                addArch(north, folder, "side_" + arrangement.upperL().asString() + "_upper", true);
            if (!gothic && arrangement.upperR() != ArchRomanesqueBlock.Upper.NONE)
                addArch(north, folder, "side_" + arrangement.upperR().asString() + "_upper", false);
            if (arrangement.hasTopLarge()) addArch(north, folder, "top_large", false);
            List<double[]> rotated = new ArrayList<>(north.size());
            for (double[] b : north) {
                if (reflected) {
                    b = arrangement.hasTopLarge() ? new double[]{1-b[3], b[1], b[2], 1-b[0], b[4], b[5]}
                            : new double[]{b[0], b[1], 1-b[5], b[3], b[4], 1-b[2]};
                }
                rotated.add(rotateFromNorth(b, facing));
            }
            return AlcoveVoxelShapes.fromBoxes(rotated, true);
        });
    }

    private static void addArch(List<double[]> north, String folder, String suffix, boolean turnAround) {
        for (double[] box : boxes(folder, suffix)) north.add(turnAround ? rotateFromNorth(box, Direction.SOUTH) : box);
    }

    static VoxelShape column(BlockState state, Family family) {
        Form form = form(state, family);
        boolean diagonal = ColumnBlock.isDiagonal(state);
        if (state.contains(net.minecraft.state.property.Properties.HORIZONTAL_FACING)
                && pilaster(net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).getPath())) {
            var f = state.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING);
            int slot = (2 * form.ordinal() + (diagonal ? 1 : 0)) * 4 + f.getHorizontal();
            var ready = Pilasters.cache.get(slot);
            return ready != null ? ready : prepare(Pilasters.cache, slot, () -> AlcoveVoxelShapes.fromBoxes(
                    Pilasters.data.get(pilasterSuffix(state)).stream().map(box -> rotateFromNorth(box, f)).toList(), true));
        }
        int key = (family.ordinal() * FORM_COUNT + form.ordinal()) * 2 + (diagonal ? 1 : 0);
        VoxelShape result = SINGLE.get(key);
        if (result != null) return result;
        return prepare(SINGLE, key, () -> AlcoveVoxelShapes.fromBoxes(
                boxes(family.folder, form.suffix + (diagonal ? "_45" : "")), true));
    }

    static VoxelShape largeColumn(BlockState state) {
        Form form = largeForm(state);
        int layer = switch (state.get(DoubleCircularColumnBlock.SECTION)) {
            case BASE_LOWER, CAPITAL_LOWER -> 0;
            case BASE_UPPER, CAPITAL_UPPER -> 1;
            case SHAFT -> 2;
        };
        int x = state.get(DoubleCircularColumnBlock.X), z = state.get(DoubleCircularColumnBlock.Z);
        int key = (form.ordinal() * 3 + layer) * 4 + 2 * x + z;
        VoxelShape result = LARGE.get(key);
        if (result != null) return result;
        return prepare(LARGE, key, () -> {
            List<double[]> cell = new ArrayList<>();
            int height = layer == 2 ? 1 : 2, y = layer == 2 ? 0 : layer;
            for (double[] b : boxes("circular", form.suffix)) {
                double x0 = Math.max(0, 2 * b[0] - x), x1 = Math.min(1, 2 * b[3] - x);
                double y0 = Math.max(0, height * b[1] - y), y1 = Math.min(1, height * b[4] - y);
                double z0 = Math.max(0, 2 * b[2] - z), z1 = Math.min(1, 2 * b[5] - z);
                if (x0 < x1 && y0 < y1 && z0 < z1) cell.add(new double[]{x0, y0, z0, x1, y1, z1});
            }
            return AlcoveVoxelShapes.fromBoxes(cell, true);
        });
    }

    enum SurroundStyle {
        GEORGIAN("georgian"), BYZANTINE("guilloche"), GOTHIC_ORNATE("gothic_ornate"), ROMANESQUE("romanesque");
        final String folder;
        SurroundStyle(String folder) { this.folder = folder; }
    }

    static VoxelShape surround(BlockState state, SurroundStyle style) {
        SurroundBlock.Section section = state.get(SurroundBlock.SECTION);
        if (section.isEmpty()) return VoxelShapes.empty();
        Direction facing = state.get(SurroundBlock.FACING);
        int key = (style.ordinal() + SurroundStyle.values().length * section.ordinal()) * 4 + facing.getHorizontal();
        VoxelShape result = SURROUND.get(key);
        if (result != null) return result;
        return prepare(SURROUND, key, () -> {
            List<double[]> rotated = new ArrayList<>();
            var outside = style == SurroundStyle.ROMANESQUE
                    ? HandedSurroundBlock.romanesqueOuter(section) : section.outerPiece;
            addSurround(rotated, style.folder, outside, facing);
            addSurround(rotated, style.folder, section.innerPiece, facing);
            return AlcoveVoxelShapes.fromBoxes(rotated, true);
        });
    }

    private static void addSurround(List<double[]> result, String folder, SurroundBlock.PieceType piece, Direction facing) {
        if (piece == SurroundBlock.PieceType.NONE) return;
        for (double[] b : boxes(folder, piece.asString())) result.add(rotateFromNorth(b, facing));
    }

    private static double[] rotateFromNorth(double[] b, Direction facing) {
        return switch (facing) {
                case NORTH -> b;
                case EAST -> new double[]{1-b[5], b[1], b[0], 1-b[2], b[4], b[3]};
                case SOUTH -> new double[]{1-b[3], b[1], 1-b[5], 1-b[0], b[4], 1-b[2]};
                case WEST -> new double[]{b[2], b[1], 1-b[3], b[5], b[4], 1-b[0]};
                default -> throw new IllegalArgumentException("Expected a horizontal facing");
        };
    }

    static VoxelShape alcove(BlockState state, AlcoveBlock.GeometryProfile profile) {
        var part = state.get(AlcoveBlock.PART);
        var span = state.get(AlcoveBlock.SPAN);
        var facing = state.get(AlcoveBlock.FACING);
        boolean crown = part == AlcoveBlock.AlcovePart.SINGLE || part == AlcoveBlock.AlcovePart.TOP;
        boolean georgian = profile == AlcoveBlock.GeometryProfile.GEORGIAN;
        boolean carved = profile == AlcoveBlock.GeometryProfile.ROMANESQUE || profile == AlcoveBlock.GeometryProfile.BYZANTINE;
        int row = carved ? part.ordinal() : crown ? 0 : georgian ? part.ordinal() : 1;
        int key = ((profile.ordinal() * 4 + row) * 6 + span.ordinal()) * 4 + facing.getHorizontal();
        VoxelShape result = ALCOVE.get(key);
        if (result != null) return result;
        return prepare(ALCOVE, key, () -> {
            String folder = switch (profile) {
                case GEORGIAN -> "alcove_georgian";
                case GOTHIC -> "alcove_gothic";
                case MODERN -> "alcove_modern";
                case ROMANESQUE -> "alcove_romanesque";
                case BYZANTINE -> "alcove_byzantine";
            };
            if (carved) {
                String suffix = part.asString() + "_" + span.asString();
                return AlcoveVoxelShapes.fromBoxes(boxes(folder, suffix).stream()
                        .map(box -> rotateFromNorth(box, facing.getOpposite())).toList(), true);
            }
            List<double[]> south = new ArrayList<>();
            // All three native back components are a 16 x 16 x 2 slab.
            south.add(new double[]{0, 0, 0, 1, 1, .125});
            if (!georgian || !crown) south.addAll(boxes(folder, alcoveSuffix(span, false)));
            if (crown) south.addAll(boxes(folder, alcoveSuffix(span, true)));
            if (georgian) for (var b : GeorgianAlcoveInteractionShapes.details(part, span).getBoundingBoxes()) {
                south.add(new double[]{b.minX, b.minY, b.minZ, b.maxX, b.maxY, b.maxZ});
            }
            List<double[]> rotated = new ArrayList<>(south.size());
            for (double[] b : south) rotated.add(rotateFromNorth(b, facing.getOpposite()));
            return AlcoveVoxelShapes.fromBoxes(rotated, true);
        });
    }

    private static String alcoveSuffix(AlcoveBlock.AlcoveSpan span, boolean crown) {
        String part = crown ? "top_" : "side_";
        return switch (span) {
            case SINGLE -> crown ? "single_top" : "single_sides";
            case LEFT -> "double_" + part + "left";
            case RIGHT -> "double_" + part + "right";
            case TRIPLE_LEFT -> "triple_" + part + "left";
            case TRIPLE_CENTER -> "triple_" + part + "center";
            case TRIPLE_RIGHT -> "triple_" + part + "right";
        };
    }

    private static VoxelShape prepare(AtomicReferenceArray<VoxelShape> cache, int key, Supplier<VoxelShape> factory) {
        synchronized (cache) {
            VoxelShape result = cache.get(key);
            if (result == null) {
                result = factory.get();
                cache.set(key, result);
            }
            return result;
        }
    }

    private static List<double[]> boxes(String folder, String suffix) {
        var boxes = COMPONENTS.get(folder + "/" + suffix);
        if (boxes == null) throw new IllegalStateException("Missing authored geometry for " + folder + "/" + suffix);
        return boxes;
    }

    private static Map<String, List<double[]>> load() {
        var all = new HashMap<>(load("assets/erydon/interaction_shapes/columns_surrounds.json"));
        all.putAll(load("assets/erydon/interaction_shapes/carved_stone.json"));
        return Map.copyOf(all);
    }

    private static final class Pilasters {
        static final Map<String,List<double[]>> data = load("assets/erydon/interaction_shapes/pilaster.json");
        static final AtomicReferenceArray<VoxelShape> cache = new AtomicReferenceArray<>(8 * FORM_COUNT);
    }

    private static Map<String, List<double[]>> load(String path) {
        var stream = ArchitecturalInteractionShapes.class.getClassLoader().getResourceAsStream(path);
        if (stream == null) throw new IllegalStateException("Missing " + path);
        try (var reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
            var result = new HashMap<String, List<double[]>>();
            for (var entry : JsonParser.parseReader(reader).getAsJsonObject().entrySet()) {
                var boxes = new ArrayList<double[]>();
                for (var encoded : entry.getValue().getAsJsonArray()) {
                    var values = encoded.getAsJsonArray();
                    if (values.size() != 6) throw new IllegalStateException("Invalid box in " + entry.getKey());
                    double[] box = new double[6];
                    for (int i = 0; i < 6; i++) box[i] = values.get(i).getAsDouble() / 16;
                    boxes.add(box);
                }
                result.put(entry.getKey(), List.copyOf(boxes));
            }
            return Map.copyOf(result);
        } catch (IOException exception) {
            throw new IllegalStateException("Unable to read " + path, exception);
        }
    }
}
