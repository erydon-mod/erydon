package com.oliver.erydon.client.model;

import com.oliver.erydon.client.model.SpiralStairCtmGeometry.Vertex;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.Sprite;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Direction.Axis;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Shared grout materials and their coplanar coverage in one world texture cell. */
public enum SynapheiaGrout {
    POLISHED_DARK,
    POLISHED_LIGHT,
    AGED_DARK,
    AGED_LIGHT;

    private static final List<Identifier> MASK_IDS = buildMaskIds();

    static SynapheiaGrout parse(String value) {
        return valueOf(value.trim().toUpperCase(Locale.ROOT));
    }

    public static List<Identifier> maskIds() {
        return MASK_IDS;
    }

    private static List<Identifier> buildMaskIds() {
        List<Identifier> ids = new ArrayList<>(12);
        for (SynapheiaGrout mask : values()) {
            for (int resolution : new int[]{16, 32, 64}) {
                ids.add(mask.spriteId(resolution));
            }
        }
        return List.copyOf(ids);
    }

    private Identifier spriteId(int resolution) {
        return new Identifier("minecraft", "optifine/ctm/tiled_grout/" + resolution + "/"
                + name().toLowerCase(Locale.ROOT));
    }

    Sprite sprite(int stockWidth) {
        int tier = stockWidth >= 64 ? 2 : stockWidth >= 32 ? 1 : 0;
        Identifier id = MASK_IDS.get(ordinal() * 3 + tier);
        Sprite sprite = MinecraftClient.getInstance().getSpriteAtlas(PlayerScreenHandler.BLOCK_ATLAS_TEXTURE).apply(id);
        if (!id.equals(sprite.getContents().getId())) {
            throw new IllegalStateException("Synapheia grout sprite is missing from the block atlas: " + id);
        }
        return sprite;
    }

    /** Partition without overlapping the stone draw or pulling grout off the source plane. */
    static List<Piece> split(List<Vertex> source, int stockWidth, Direction face) {
        return partition(source, stockWidth, face, false).pieces();
    }

    static Partition partition(List<Vertex> source, int stockWidth, Direction face, boolean resolveOrientation) {
        source = visiblePolygon(source);
        if (source.size() < 3) return new Partition(List.of(), -1);
        float width = stockWidth >= 64 ? 2.0F / 64 : 1.0F / 16;
        // Stone UVs may mirror on opposite faces. Own the same side of each physical grid line
        // on treads, risers and adjoining blocks, while interpolating the original stone UVs.
        Axis normal = face.getAxis();
        // Angled slopes can use a different texture plane from their nominal face.
        // Their authored UVs preserve the intended joint width along the slope.
        Coordinate across = Coordinate.U;
        Coordinate along = Coordinate.V;
        boolean lowAlong = true;
        float acrossEdge = width;
        float alongEdge = width;
        int orientation = resolveOrientation ? 0 : -1;
        if (liesInFacePlane(source, normal)) {
            lowAlong = normal == Axis.Y;
            across = normal == Axis.X ? Coordinate.Z : Coordinate.X;
            along = lowAlong ? Coordinate.Z : Coordinate.Y;
            int acrossStart = cellStart(source, across);
            int alongStart = cellStart(source, along);
            acrossEdge += acrossStart;
            alongEdge = alongStart + (lowAlong ? width : 1.0F - width);
            if (resolveOrientation) {
                orientation = stockOrientation(source, across, acrossStart, along, alongStart, lowAlong);
            }
        }
        int region = region(source.get(0), across, acrossEdge, along, alongEdge, lowAlong);
        boolean singleRegion = true;
        for (int index = 1; index < source.size(); index++) {
            if (region(source.get(index), across, acrossEdge, along, alongEdge, lowAlong) != region) {
                singleRegion = false;
                break;
            }
        }
        if (singleRegion) return new Partition(List.of(new Piece(source, region != 2)), orientation);

        List<Vertex> right = clip(source, acrossEdge, across, true);
        List<Piece> pieces = new ArrayList<>(3);
        addPiece(pieces, clip(source, acrossEdge, across, false), true);
        addPiece(pieces, clip(right, alongEdge, along, !lowAlong), true);
        addPiece(pieces, clip(right, alongEdge, along, lowAlong), false);
        return new Partition(pieces, orientation);
    }

    private static int stockOrientation(List<Vertex> source, Coordinate across, int acrossStart,
                                        Coordinate along, int alongStart, boolean lowAlong) {
        // The POM adapter selects these same strips in stock-tile UV space.
        // Prove the mapping on the visible polygon before passing it to the shader.
        boolean lowU = true, highU = true, lowV = true, highV = true;
        for (Vertex vertex : source) {
            float u = across.get(vertex) - acrossStart;
            float v = along.get(vertex) - alongStart;
            if (!lowAlong) v = 1.0F - v;
            lowU &= matchesUv(vertex.sourceU(), u);
            highU &= matchesUv(vertex.sourceU(), 1.0F - u);
            lowV &= matchesUv(vertex.sourceV(), v);
            highV &= matchesUv(vertex.sourceV(), 1.0F - v);
        }
        if (lowU && lowV) return 0;
        if (highU && lowV) return 1;
        if (lowU && highV) return 2;
        return -1;
    }

    private static boolean matchesUv(float uv, float expected) {
        float epsilon = SpiralStairCtmGeometry.RANGE_EPSILON;
        if (expected >= -epsilon && expected <= 1.0F + epsilon && Math.abs(uv - expected) <= epsilon) {
            return true;
        }
        // The world projector also snaps tiny authored offsets to the cell edge.
        float snapped = SpiralStairCtmGeometry.snapToCell(expected);
        return (snapped == 0.0F || snapped == 1.0F) && Math.abs(uv - snapped) <= epsilon;
    }

    private static boolean liesInFacePlane(List<Vertex> source, Axis normal) {
        Vertex first = source.get(0);
        double plane = normal.choose(first.x(), first.y(), first.z());
        for (int index = 1; index < source.size(); index++) {
            Vertex vertex = source.get(index);
            double depth = normal.choose(vertex.x(), vertex.y(), vertex.z());
            if (Math.abs(depth - plane) > SpiralStairCtmGeometry.RANGE_EPSILON) return false;
        }
        return true;
    }

    private static int cellStart(List<Vertex> source, Coordinate axis) {
        float minimum = Float.POSITIVE_INFINITY;
        for (Vertex vertex : source) minimum = Math.min(minimum, axis.get(vertex));
        return SpiralStairCtmGeometry.floorCell(SpiralStairCtmGeometry.snapToCell(minimum));
    }

    private static List<Vertex> visiblePolygon(List<Vertex> source) {
        if (source.size() != 4) return source;
        Vertex first = source.get(0), second = source.get(1), third = source.get(2), fourth = source.get(3);
        // Slope POM stores an unrelated UV on the invisible corner of a padded triangle.
        // Clip only the triangle used by the renderer, even if the ghost is a distinct collinear position.
        boolean firstVisible = triangleAreaSquared(first, second, third) > 1.0e-12F;
        boolean secondVisible = triangleAreaSquared(first, third, fourth) > 1.0e-12F;
        if (!firstVisible) return secondVisible ? List.of(first, third, fourth) : List.of();
        return secondVisible ? source : List.of(first, second, third);
    }

    private static int region(Vertex vertex, Coordinate across, float acrossEdge,
                              Coordinate along, float alongEdge, boolean lowAlong) {
        if (across.get(vertex) < acrossEdge) return 0;
        return (along.get(vertex) >= alongEdge) == lowAlong ? 2 : 1;
    }

    private static List<Vertex> clip(List<Vertex> source, float edge, Coordinate axis, boolean keepAfter) {
        if (source.isEmpty()) return source;
        List<Vertex> result = new ArrayList<>(source.size() + 1);
        Vertex previous = source.get(source.size() - 1);
        float previousPosition = axis.get(previous);
        boolean previousInside = (previousPosition >= edge) == keepAfter;
        for (Vertex current : source) {
            float position = axis.get(current);
            boolean inside = (position >= edge) == keepAfter;
            if (inside != previousInside) {
                float ratio = (edge - previousPosition) / (position - previousPosition);
                Vertex intersection = Vertex.interpolate(previous, current, ratio);
                addVertex(result, intersection);
            }
            if (inside) addVertex(result, current);
            previous = current;
            previousPosition = position;
            previousInside = inside;
        }
        if (result.size() > 1 && samePosition(result.get(0), result.get(result.size() - 1))) {
            result.remove(result.size() - 1);
        }
        return result;
    }

    private static void addVertex(List<Vertex> vertices, Vertex vertex) {
        if (vertices.isEmpty() || !samePosition(vertices.get(vertices.size() - 1), vertex)) {
            vertices.add(vertex);
        }
    }

    private static boolean samePosition(Vertex first, Vertex second) {
        return first.x() == second.x() && first.y() == second.y() && first.z() == second.z();
    }

    private static void addPiece(List<Piece> pieces, List<Vertex> vertices, boolean grout) {
        if (vertices.size() < 3) return;
        Vertex first = vertices.get(0);
        for (int index = 1; index < vertices.size() - 1; index++) {
            if (triangleAreaSquared(first, vertices.get(index), vertices.get(index + 1)) > 1.0e-14F) {
                pieces.add(new Piece(vertices, grout));
                return;
            }
        }
    }

    private static float triangleAreaSquared(Vertex first, Vertex second, Vertex third) {
        float ax = second.x() - first.x(), ay = second.y() - first.y(), az = second.z() - first.z();
        float bx = third.x() - first.x(), by = third.y() - first.y(), bz = third.z() - first.z();
        float cx = ay * bz - az * by, cy = az * bx - ax * bz, cz = ax * by - ay * bx;
        return cx * cx + cy * cy + cz * cz;
    }

    private enum Coordinate {
        X, Y, Z, U, V;

        float get(Vertex vertex) {
            return switch (this) {
                case X -> vertex.x();
                case Y -> vertex.y();
                case Z -> vertex.z();
                case U -> vertex.sourceU();
                case V -> vertex.sourceV();
            };
        }
    }

    record Piece(List<Vertex> vertices, boolean grout) { }

    record Partition(List<Piece> pieces, int orientation) { }
}
