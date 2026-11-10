package com.oliver.erydon.client.model;

import com.oliver.erydon.client.model.SpiralStairCtmGeometry.Vertex;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.Sprite;
import net.minecraft.screen.PlayerScreenHandler;
import net.minecraft.util.Identifier;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/** Shared grout materials and their coplanar coverage in one stock tile's UV space. */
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
    static List<Piece> split(List<Vertex> source, int stockWidth) {
        source = visiblePolygon(source);
        if (source.size() < 3) return List.of();
        float width = stockWidth >= 64 ? 2.0F / 64 : 1.0F / 16;
        int region = region(source.get(0), width);
        boolean singleRegion = true;
        for (int index = 1; index < source.size(); index++) {
            if (region(source.get(index), width) != region) {
                singleRegion = false;
                break;
            }
        }
        if (singleRegion) return List.of(new Piece(source, region != 2));

        List<Vertex> right = clip(source, width, true, true);
        List<Piece> pieces = new ArrayList<>(3);
        addPiece(pieces, clip(source, width, true, false), true);
        addPiece(pieces, clip(right, width, false, false), true);
        addPiece(pieces, clip(right, width, false, true), false);
        return pieces;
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

    private static int region(Vertex vertex, float width) {
        if (vertex.sourceU() < width) return 0;
        return vertex.sourceV() < width ? 1 : 2;
    }

    private static List<Vertex> clip(List<Vertex> source, float edge, boolean uAxis, boolean keepAfter) {
        if (source.isEmpty()) return source;
        List<Vertex> result = new ArrayList<>(source.size() + 1);
        Vertex previous = source.get(source.size() - 1);
        float previousUv = uAxis ? previous.sourceU() : previous.sourceV();
        boolean previousInside = (previousUv >= edge) == keepAfter;
        for (Vertex current : source) {
            float uv = uAxis ? current.sourceU() : current.sourceV();
            boolean inside = (uv >= edge) == keepAfter;
            if (inside != previousInside) {
                float ratio = (edge - previousUv) / (uv - previousUv);
                Vertex intersection = Vertex.interpolate(previous, current, ratio);
                addVertex(result, intersection);
            }
            if (inside) addVertex(result, current);
            previous = current;
            previousUv = uv;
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

    record Piece(List<Vertex> vertices, boolean grout) { }
}
