package com.oliver.erydon.client.model;

import com.oliver.erydon.block.SlopeVerticalLayerBlock;
import net.minecraft.block.BlockState;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;

/** World-aligned faces shared across every material, waterlogged state, and renderer. */
final class SlopeVerticalLayerGeometry {
    private static final Point NORTH_WEST = new Point(0, 0);
    private static final Point NORTH_EAST = new Point(1, 0);
    private static final Point SOUTH_EAST = new Point(1, 1);
    private static final Point SOUTH_WEST = new Point(0, 1);
    private static final List<Point> SQUARE = List.of(NORTH_WEST, SOUTH_WEST, SOUTH_EAST, NORTH_EAST);
    private static final List<Point> TRIANGLE = List.of(NORTH_WEST, SOUTH_WEST, NORTH_EAST);
    private static final FixedSlopeRotation IDENTITY = FixedSlopeRotation.of(0, 0);
    private static final SlopeVerticalLayerGeometry[][][] SHAPES = createShapes();

    final List<Quad> quads;
    final List<SynapheiaSlopeConnections.Surface> surfaces;

    private SlopeVerticalLayerGeometry(List<Quad> quads) {
        this.quads = List.copyOf(quads);
        this.surfaces = quads.stream().map(Quad::surface).toList();
    }

    static SlopeVerticalLayerGeometry of(BlockState state) {
        Direction firstCorner = state.get(SlopeVerticalLayerBlock.DIAGONAL) == SlopeVerticalLayerBlock.Diagonal.NORTH_SOUTH
                ? Direction.NORTH : Direction.EAST;
        return of(firstCorner, state.get(SlopeVerticalLayerBlock.FIRST_LAYERS), state.get(SlopeVerticalLayerBlock.SECOND_LAYERS));
    }

    static SlopeVerticalLayerGeometry of(Direction firstCorner, int firstLayers, int secondLayers) {
        return SHAPES[firstCorner == Direction.NORTH ? 0 : 1][firstLayers][secondLayers];
    }

    private static SlopeVerticalLayerGeometry[][][] createShapes() {
        var shapes = new SlopeVerticalLayerGeometry[2][9][9];
        for (int first = 0; first <= 8; first++) {
            for (int second = 0; second <= 8; second++) {
                shapes[0][first][second] = createShape(0, first / 8.0F, second / 8.0F);
                shapes[1][first][second] = first == second ? shapes[0][first][second]
                        : createShape(1, first / 8.0F, second / 8.0F);
            }
        }
        return shapes;
    }

    private static SlopeVerticalLayerGeometry createShape(int turns, float firstHeight, float secondHeight) {
        List<Quad> quads = new ArrayList<>();
        if (firstHeight == secondHeight) {
            if (firstHeight > 0) {
                cap(quads, SQUARE, Direction.DOWN, 0);
                cap(quads, SQUARE, Direction.UP, firstHeight);
                side(quads, Direction.WEST, NORTH_WEST, SOUTH_WEST, 0, firstHeight);
                side(quads, Direction.SOUTH, SOUTH_WEST, SOUTH_EAST, 0, firstHeight);
                side(quads, Direction.EAST, SOUTH_EAST, NORTH_EAST, 0, firstHeight);
                side(quads, Direction.NORTH, NORTH_EAST, NORTH_WEST, 0, firstHeight);
            }
        } else {
            if (firstHeight > 0 && secondHeight > 0) cap(quads, SQUARE, Direction.DOWN, 0);
            half(quads, turns, firstHeight, secondHeight);
            half(quads, turns + 2, secondHeight, firstHeight);
        }
        return new SlopeVerticalLayerGeometry(quads);
    }

    private static void half(List<Quad> quads, int turns, float height, float oppositeHeight) {
        if (height == 0) return;
        List<Point> points = TRIANGLE.stream().map(point -> point.rotate(turns)).toList();
        Point corner = points.get(0);
        Point left = points.get(1);
        Point right = points.get(2);
        if (oppositeHeight == 0) cap(quads, points, Direction.DOWN, 0);
        cap(quads, points, Direction.UP, height);
        side(quads, rotate(Direction.WEST, turns), corner, left, 0, height);
        side(quads, rotate(Direction.NORTH, turns), right, corner, 0, height);
        if (height > oppositeHeight) {
            side(quads, rotate(Direction.SOUTH, turns), left, right, oppositeHeight, height);
        }
    }

    private static void cap(List<Quad> quads, List<Point> points, Direction face, float height) {
        List<SpiralStairCtmGeometry.CellVertex> vertices = new ArrayList<>(points.size());
        for (int index = 0; index < points.size(); index++) {
            int pointIndex = face == Direction.DOWN ? points.size() - index - 1 : index;
            vertices.add(vertex(points.get(pointIndex), height, face));
        }
        if (points.size() == 4) {
            quads.add(new Quad(face, height == 0 || height == 1 ? face : null,
                    vertices.get(0), vertices.get(1), vertices.get(2), vertices.get(3)));
            return;
        }
        // A POM-safe duplicate fourth vertex leaves triangular geometry and all three visible UVs intact.
        var first = vertices.get(0);
        var second = vertices.get(1);
        var third = vertices.get(2);
        quads.add(new Quad(face, null, first, second, third,
                ArchRepeatCtmRenderer.pomSafeTriangleGhost(first, second, third)));
    }

    private static void side(List<Quad> quads, Direction face, Point start, Point end, float bottom, float top) {
        boolean axisAligned = start.x == end.x || start.z == end.z;
        Direction cullFace = axisAligned && bottom == 0 && top == 1 ? face : null;
        quads.add(new Quad(face, cullFace,
                vertex(start, bottom, face), vertex(end, bottom, face),
                vertex(end, top, face), vertex(start, top, face)));
    }

    private static SpiralStairCtmGeometry.CellVertex vertex(Point point, float height, Direction face) {
        float u = SlopeWorldUv.projectedU(IDENTITY, face, face, point.x, height, point.z, point.x * 16, point.z * 16);
        float v = SlopeWorldUv.projectedV(IDENTITY, face, face, point.x, height, point.z, point.x * 16, point.z * 16);
        return new SpiralStairCtmGeometry.CellVertex(
                new SpiralStairCtmGeometry.Vertex(point.x, height, point.z, -1, 0, false, 0, 0, 0),
                u / 16.0F, v / 16.0F);
    }

    private static Direction rotate(Direction face, int turns) {
        for (int turn = 0; turn < turns; turn++) face = face.rotateYClockwise();
        return face;
    }

    record Quad(Direction face, Direction cullFace,
                SpiralStairCtmGeometry.CellVertex first, SpiralStairCtmGeometry.CellVertex second,
                SpiralStairCtmGeometry.CellVertex third, SpiralStairCtmGeometry.CellVertex fourth) {
        SynapheiaSlopeConnections.Surface surface() {
            return new SynapheiaSlopeConnections.Surface(face,
                    surfacePoint(first), surfacePoint(second), surfacePoint(third), surfacePoint(fourth));
        }

        private static SynapheiaSlopeConnections.Point surfacePoint(SpiralStairCtmGeometry.CellVertex cell) {
            var point = cell.vertex();
            return new SynapheiaSlopeConnections.Point(point.x(), point.y(), point.z());
        }

        SpiralStairCtmGeometry.CellVertex vertex(int index) {
            return switch (index) {
                case 0 -> first;
                case 1 -> second;
                case 2 -> third;
                case 3 -> fourth;
                default -> throw new IndexOutOfBoundsException(index);
            };
        }
    }

    private record Point(float x, float z) {
        Point rotate(int turns) {
            return switch (turns) {
                case 0 -> this;
                case 1 -> new Point(1 - z, x);
                case 2 -> new Point(1 - x, 1 - z);
                case 3 -> new Point(z, 1 - x);
                default -> throw new IllegalArgumentException("Invalid vertical slope rotation");
            };
        }
    }
}
