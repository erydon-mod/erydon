package com.oliver.erydon.client.model;

import com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;
import net.minecraft.block.enums.StairShape;
import net.minecraft.client.resource.metadata.AnimationResourceMetadata;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteContents;
import net.minecraft.client.texture.SpriteDimensions;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class ShallowStairGeometryTest {
    @Test void bakedFacesUseWorldUvsAndShareOnlyWithinTheCurrentAtlas() {
        var baker = new ShallowStairModelBaker();
        try (var contents = new SpriteContents(new Identifier("erydon", "stairs"),
                new SpriteDimensions(16, 16), new NativeImage(16, 16, false), AnimationResourceMetadata.EMPTY)) {
            Sprite sprite = new Sprite(new Identifier("erydon", "test_atlas"), contents, 64, 64, 16, 32) {};
            for (boolean upper : new boolean[]{false, true}) {
                for (Direction facing : Direction.Type.HORIZONTAL) {
                    for (StairShape shape : StairShape.values()) {
                        var mesh = ShallowStairGeometry.surfaces(upper, facing, shape);
                        var faces = baker.faces(sprite, mesh);
                        assertSame(faces, baker.faces(sprite, mesh));
                        assertNotSame(faces, new ShallowStairModelBaker().faces(sprite, mesh));
                        var modelSides = faces.modelSides();
                        var otherModel = faces.modelSides();
                        var quads = new java.util.ArrayList<>(faces.general());
                        for (Direction side : Direction.values()) {
                            var culled = faces.sides().get(side);
                            assertNotNull(culled);
                            // FerriteCore's modelSides optimization writes all six entries, even empty ones.
                            assertSame(culled, modelSides.put(side, List.copyOf(modelSides.get(side))));
                            modelSides.remove(side);
                            assertSame(culled, faces.sides().get(side));
                            assertSame(culled, otherModel.get(side));
                            if (side == Direction.DOWN) assertTrue(culled.isEmpty());
                            for (var quad : culled) {
                                assertSame(side, quad.getFace());
                                for (int v = 0; v < 4; v++)
                                    assertTrue(Float.intBitsToFloat(quad.getVertexData()[v * 8 + 1]) >= 0);
                            }
                            quads.addAll(culled);
                        }
                        assertEquals(mesh.size(), quads.size());
                        for (var quad : quads) {
                            var face = quad.getFace();
                            int[] data = quad.getVertexData();
                            // Both cyclic orders used by Indium must start with a real triangle.
                            for (int first = 0; first < 2; first++) {
                                Point a = vertex(data, first);
                                Point b = vertex(data, first + 1);
                                Point c = vertex(data, first + 2);
                                Point normal = b.minus(a).cross(c.minus(a));
                                assertTrue(normal.dot(normal) > 0);
                            }
                            boolean lip = false;
                            for (int i = 0; i < 32; i += 8) lip |= Float.intBitsToFloat(data[i+1]) < 0;
                            for (int i = 0; i < 32; i += 8) {
                                float x = Float.intBitsToFloat(data[i]);
                                float y = Float.intBitsToFloat(data[i+1]);
                                float z = Float.intBitsToFloat(data[i+2]);
                                float u = switch (face) {
                                    case EAST -> 1 - z;
                                    case WEST -> z;
                                    case NORTH -> 1 - x;
                                    default -> x;
                                };
                                float v = switch (face) {
                                    case UP -> z;
                                    case DOWN -> 1 - z;
                                    default -> lip ? -y : 1 - y;
                                };
                                assertTrue(u >= 0 && u <= 1 && v >= 0 && v <= 1);
                                assertEquals(sprite.getFrameU(u * 16), Float.intBitsToFloat(data[i+4]));
                                assertEquals(sprite.getFrameV(v * 16), Float.intBitsToFloat(data[i+5]));
                                if (face == Direction.DOWN) assertTrue((byte) (data[i+7] >> 8) < 0);
                            }
                        }
                    }
                }
            }
        }
    }

    private static Point vertex(int[] data, int index) {
        int offset = 8 * index;
        return new Point(Float.intBitsToFloat(data[offset]), Float.intBitsToFloat(data[offset + 1]),
                Float.intBitsToFloat(data[offset + 2]));
    }

    @Test void allTurnsHaveOneUnbrokenFootprintAndNoInternalFaces() {
        var unique = Collections.newSetFromMap(new IdentityHashMap<List<Surface>, Boolean>());
        int oldQuads = 0, newQuads = 0;
        for (boolean upper : new boolean[]{false, true}) for (Direction facing : Direction.Type.HORIZONTAL) {
            for (StairShape shape : StairShape.values()) {
                var mesh = ShallowStairGeometry.surfaces(upper, facing, shape);
                var physical = ShallowStairGeometry.physicalSurfaces(upper, facing, shape);
                unique.add(mesh);
                int old = shape == StairShape.STRAIGHT ? (upper ? 12 : 18) : 24;
                oldQuads += old;
                newQuads += mesh.size();
                assertTrue(mesh.size() < old);
                assertEquals(area(physical), area(mesh), 1E-6);
                int down = 0;
                double bottom = 0, top = 0;
                for (var face : mesh) {
                    var n = face.normal(null);
                    assertTrue(n.x() * face.face.getOffsetX() + n.y() * face.face.getOffsetY()
                            + n.z() * face.face.getOffsetZ() > 0);
                    assertTrue(face.points.length == 3 || face.points.length == 4);
                    if (face.face == Direction.DOWN) {
                        down++;
                        bottom += projection(face);
                        assertEquals(.5, Math.hypot(n.x(), n.z()) / -n.y(), 1E-6);
                        for (var p : face.points) assertEquals(height(upper, facing, shape, p), p.y(), 0);
                    } else if (face.face == Direction.UP) {
                        top += projection(face);
                    } else {
                        float min = 1, max = -1;
                        for (var p : face.points) {
                            min = Math.min(p.y(), min);
                            max = Math.max(p.y(), max);
                        }
                        assertTrue(min >= 0 || max <= 0, "a side crossed a repeat cell");
                    }
                }
                assertEquals(1, bottom, 0);
                assertEquals(1, top, 0);
                assertEquals(shape == StairShape.STRAIGHT ? 1 : 2, down);
                checkCoverage(mesh, upper, facing, shape);
            }
        }
        assertEquals(24, unique.size());
        assertEquals(888, oldQuads);
        assertEquals(596, newQuads);
    }

    private static void checkCoverage(List<Surface> mesh, boolean upper, Direction facing, StairShape shape) {
        for (int x = 1; x < 16; x += 2) {
            for (int z = 1; z < 16; z += 2) {
                // Stay off the shared diagonal so exactly one triangle owns each sample.
                var probe = new Point(x / 16F, 0, (z + .25F) / 16F);
                float y = (float) height(upper, facing, shape, probe);
                var expected = new Point(probe.x(), y, probe.z());
                int covers = 0;
                for (var face : mesh) {
                    if (face.face != Direction.DOWN || !contains(face, probe)) continue;
                    assertEquals(0, face.normal(null).dot(expected.minus(face.points[0])), 1E-6);
                    covers++;
                }
                assertEquals(1, covers);
            }
        }
    }

    private static boolean contains(Surface face, Point p) {
        for (int i = 0; i < face.points.length; i++) {
            Point a = face.points[i], b = face.points[(i + 1) % face.points.length];
            if (b.minus(a).cross(p.minus(a)).y() > 0) return false;
        }
        return true;
    }

    private static double height(boolean upper, Direction facing, StairShape shape, Point p) {
        float run = distance(facing, p);
        return (upper ? 2 : -6) / 16d + .5 * switch (shape) {
            case STRAIGHT -> run;
            case INNER_LEFT -> Math.max(run, distance(facing.rotateYCounterclockwise(), p));
            case INNER_RIGHT -> Math.max(run, distance(facing.rotateYClockwise(), p));
            case OUTER_LEFT -> Math.min(run, distance(facing.rotateYCounterclockwise(), p));
            case OUTER_RIGHT -> Math.min(run, distance(facing.rotateYClockwise(), p));
        };
    }

    private static float distance(Direction facing, Point p) {
        return switch (facing) {
            case NORTH -> 1 - p.z();
            case SOUTH -> p.z();
            case EAST -> p.x();
            case WEST -> 1 - p.x();
            default -> throw new AssertionError();
        };
    }

    private static double area(List<Surface> mesh) {
        double area = 0;
        for (var s : mesh) {
            for (int i = 2; i < s.points.length; i++) {
                Point n = s.points[i - 1].minus(s.points[0]).cross(s.points[i].minus(s.points[0]));
                area += Math.sqrt(n.dot(n)) * .5;
            }
        }
        return area;
    }

    private static double projection(Surface face) {
        double area = 0;
        for (int i = 2; i < face.points.length; i++) {
            Point n = face.points[i - 1].minus(face.points[0]).cross(face.points[i].minus(face.points[0]));
            area += Math.abs(n.y()) * .5;
        }
        return area;
    }
}
