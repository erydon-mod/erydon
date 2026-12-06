package com.oliver.erydon.block;

import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.util.ArrayList;
import java.util.EnumMap;
import java.util.Map;

/** Common native glass and lead geometry for all four colours. */
final class FramedGlazingShapes {
    static final VoxelShape TARGET_POST = VoxelShapes.cuboid(.375, 0, .375, .625, 1, .625);

    private FramedGlazingShapes() {}

    static VoxelShape flat(int mask, boolean includeHandle) {
        return includeHandle ? Flat.target[mask] : Flat.physical[mask];
    }

    static VoxelShape vertical(Direction facing) {
        return Diagonal.sides.get(facing);
    }

    static int bit(Direction face) {
        return switch (face) {
            case NORTH -> 1;
            case SOUTH -> 2;
            case EAST -> 4;
            case WEST -> 8;
            case UP -> 16;
            case DOWN -> 32;
        };
    }

    private static class Flat {
        static final VoxelShape[] physical = new VoxelShape[64], target = new VoxelShape[64];

        static {
            VoxelShape north = AuthoredModelShape.load("glazing/framed/glazing_framed", e -> true);
            var sides = horizontalRotations(north);
            sides.put(Direction.UP, pitch(north, true));
            sides.put(Direction.DOWN, pitch(north, false));
            for (int mask = 0; mask < physical.length; mask++) {
                var boxes = new ArrayList<double[]>();
                for (var entry : sides.entrySet()) {
                    if ((mask & bit(entry.getKey())) != 0) addBoxes(boxes, entry.getValue());
                }
                physical[mask] = AlcoveVoxelShapes.fromBoxes(boxes, true);
                addBoxes(boxes, TARGET_POST);
                target[mask] = AlcoveVoxelShapes.fromBoxes(boxes, true);
            }
        }
    }

    private static void addBoxes(ArrayList<double[]> boxes, VoxelShape part) {
        part.forEachBox((x0, y0, z0, x1, y1, z1) -> boxes.add(new double[]{x0, y0, z0, x1, y1, z1}));
    }

    private static VoxelShape pitch(VoxelShape north, boolean upwards) {
        // The flat multipart model uses X=270 for UP and X=90 for DOWN.
        var boxes = new ArrayList<double[]>();
        north.forEachBox((x0, y0, z0, x1, y1, z1) -> boxes.add(upwards
                ? new double[]{x0, 1 - z1, y0, x1, 1 - z0, y1}
                : new double[]{x0, z0, 1 - y1, x1, z1, 1 - y0}));
        return AlcoveVoxelShapes.fromBoxes(boxes, true);
    }

    private static Map<Direction, VoxelShape> horizontalRotations(VoxelShape north) {
        var shapes = new EnumMap<Direction, VoxelShape>(Direction.class);
        Direction facing = Direction.NORTH;
        VoxelShape shape = north;
        for (int turn = 0; turn < 4; turn++) {
            shapes.put(facing, shape);
            if (turn < 3) shape = AuthoredModelShape.rotateClockwise(shape);
            facing = facing.rotateYClockwise();
        }
        return shapes;
    }

    private static class Diagonal {
        static final Map<Direction, VoxelShape> sides = horizontalRotations(north());

        private static VoxelShape north() {
            VoxelShape pane = AuthoredModelShape.load("glazing/vertical/glazing_framed_slope_vertical", e -> true, 128);
            // The ends touch the diagonal cell corners to within Minecraft's 1e-7 block
            // tolerance. Keep the projecting lead in its two side neighbours, without
            // turning the corner tangency into a full 1/128-wide square in a fourth cell.
            var boxes = new ArrayList<double[]>();
            pane.forEachBox((x0, y0, z0, x1, y1, z1) -> {
                add(boxes, Math.max(0, x0), y0, z0, Math.min(1, x1), y1, z1);
                if (x0 < 0) add(boxes, x0, y0, Math.max(z0, 0), Math.min(x1, 0), y1, Math.min(z1, 1));
                if (x1 > 1) add(boxes, Math.max(x0, 1), y0, Math.max(z0, 0), x1, y1, Math.min(z1, 1));
            });
            return AlcoveVoxelShapes.fromBoxes(boxes, true);
        }

        private static void add(ArrayList<double[]> boxes, double x0, double y0, double z0, double x1, double y1, double z1) {
            if (x1 > x0 && z1 > z0) boxes.add(new double[]{x0, y0, z0, x1, y1, z1});
        }
    }
}
