package com.oliver.erydon.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.oliver.erydon.block.GeorgianWallJunction;
import com.oliver.erydon.block.GeorgianWallOblique;
import com.oliver.erydon.block.GeorgianWallPierFooting;
import it.unimi.dsi.fastutil.floats.FloatArrayList;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.client.texture.Sprite;
import net.minecraft.resource.Resource;
import net.minecraft.resource.ResourceManager;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;
import org.joml.Vector3f;

import java.io.IOException;
import java.io.Reader;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

final class GeorgianWallSlopeGeometry {
    private static final float EPSILON = 0.00001F;
    private static final float HALF = 0.5F;
    private static final float DIAGONAL = (float) Math.sqrt(0.5D);

    private final List<Surface> surfaces;

    private GeorgianWallSlopeGeometry(List<Surface> surfaces) {
        this.surfaces = List.copyOf(surfaces);
    }

    static GeorgianWallSlopeGeometry load(ResourceManager resourceManager, Identifier id) throws IOException {
        Resource resource = resourceManager.getResource(id)
                .orElseThrow(() -> new IOException("Missing Georgian wall slope model " + id));
        try (Reader reader = resource.getReader()) {
            JsonElement root = JsonParser.parseReader(reader);
            if (!root.isJsonObject()) {
                throw new IOException("Georgian wall slope model must be a JSON object: " + id);
            }
            return parse(root.getAsJsonObject(), id);
        } catch (RuntimeException exception) {
            throw new IOException("Invalid Georgian wall slope model " + id, exception);
        }
    }

    int surfaceCount() {
        return surfaces.size();
    }

    int surfaceCount(String elementName) {
        return (int) surfaces.stream()
                .filter(surface -> elementName.equals(surface.elementName))
                .count();
    }

    void emit(RenderContext context,
              Direction uphill,
              Sprite sourceSprite) {
        emit(context, uphill, sourceSprite, 0);
    }

    void emit(RenderContext context, Direction uphill, Sprite sourceSprite, int risePixels) {
        QuadEmitter emitter = context.getEmitter();
        for (Surface surface : surfaces) {
            Vector3f[] rotated = rotate(surface.vertices, uphill);
            Direction face = closestDirection(rotated);
            emitSourceQuad(emitter, rotated, face, sourceSprite, risePixels / 16F);
        }
    }

    /** A branching flight keeps its full grade and both border balusters around a replacement pier. */
    GeorgianWallSlopeGeometry withoutCentreBaluster() {
        return new GeorgianWallSlopeGeometry(surfaces.stream().filter(surface -> surface.sloping
                || surface.centre.z < 0.25F || surface.centre.z > 0.75F).toList());
    }

    /** Extend only the bottom course of the authored plinth down to its supporting surface. */
    GeorgianWallSlopeGeometry seatedPier(GeorgianWallPierFooting footing, int risePixels) {
        float rise = risePixels / 16F;
        if (footing.rise() == 0 && footing.highEdge() >= rise) return this;
        var seated = new ArrayList<Surface>(surfaces.size() + 1);
        for (Surface face : surfaces) {
            Vector3f[] corners = face.vertices;
            int bottom = 0;
            for (int i = 0; i < corners.length; i++) {
                Vector3f p = corners[i];
                if (Math.abs(p.y) > EPSILON) continue;
                if (bottom == 0) corners = corners.clone();
                corners[i] = new Vector3f(p.x, Math.min(0, footing.height(p.x, p.z) - rise), p.z);
                bottom++;
            }
            if (bottom == 4 && Math.abs(corners[0].y + corners[2].y - corners[1].y - corners[3].y) > EPSILON) {
                // A folded support has a crease along one diagonal of the square sole.
                float centre = Math.min(0, footing.height(.5F, .5F) - rise);
                int a = Math.abs((corners[0].y + corners[2].y) * .5F - centre) < EPSILON ? 0 : 1;
                Vector3f b = corners[(a + 1) % 4], c = corners[(a + 2) % 4], d = corners[(a + 3) % 4];
                seated.add(face.withVertices(new Vector3f[]{corners[a], b, c, c}));
                seated.add(face.withVertices(new Vector3f[]{corners[a], c, d, d}));
            } else {
                seated.add(bottom == 0 ? face : face.withVertices(corners));
            }
        }
        return new GeorgianWallSlopeGeometry(seated);
    }

    static GeorgianWallSlopeGeometry parse(JsonObject model, Identifier id) throws IOException {
        JsonArray elements = model.getAsJsonArray("elements");
        if (elements == null || elements.isEmpty()) {
            throw new IOException("Georgian wall slope model has no elements: " + id);
        }

        List<Surface> surfaces = new ArrayList<>();
        for (JsonElement elementValue : elements) {
            if (!elementValue.isJsonObject()) {
                continue;
            }
            JsonObject element = elementValue.getAsJsonObject();
            float[] from = vector3(element.get("from"), "from");
            float[] to = vector3(element.get("to"), "to");
            Rotation rotation = Rotation.parse(element.get("rotation"));
            Vector3f centre = rotation.transform(new Vector3f(
                    (from[0] + to[0]) / 2, (from[1] + to[1]) / 2, (from[2] + to[2]) / 2)).div(16);
            boolean sloping = rotation.axis == Direction.Axis.X && rotation.angleRadians != 0;
            boolean longRail = Math.abs(to[2] - from[2]) > 8;
            float railHalfWidth = Math.min(3, Math.abs(to[0] - from[0]) / 2) / 16;
            String elementName = element.has("name")
                    ? element.get("name").getAsString()
                    : "";
            JsonObject faces = element.getAsJsonObject("faces");
            if (faces == null) {
                continue;
            }

            for (Map.Entry<String, JsonElement> entry : faces.entrySet()) {
                Direction direction = Direction.byName(entry.getKey());
                if (direction == null) {
                    continue;
                }
                Vector3f[] vertices = faceVertices(from, to, direction);
                for (int index = 0; index < vertices.length; index++) {
                    vertices[index] = rotation.transform(vertices[index]).div(16.0F);
                }
                surfaces.add(new Surface(vertices, elementName, centre, sloping, longRail, railHalfWidth));
            }
        }
        return new GeorgianWallSlopeGeometry(surfaces);
    }

    /** Continue only the four stone courses into a recessed shaft. No extra baluster at the column. */
    GeorgianWallSlopeGeometry columnEnd() {
        float reach = GeorgianWallJunction.COLUMN_REACH / 16F;
        var courses = new ArrayList<Surface>();
        for (var face : surfaces) {
            if (!face.longRail) continue;
            // The inner end is flush with the existing terminal. Omit its coincident face.
            if (face.vertices[0].z > HALF && face.vertices[1].z > HALF && face.vertices[2].z > HALF) continue;
            var points = new Vector3f[4];
            for (int i = 0; i < points.length; i++) {
                var v = face.vertices[i];
                points[i] = new Vector3f(v.x, v.y, v.z > HALF ? 0 : -reach);
            }
            courses.add(face.withVertices(points));
        }
        return new GeorgianWallSlopeGeometry(courses);
    }

    /** Reuse the authored side for the two handed 2:1 spans. The normal multipart
     * model still supplies the centre post, any pier, and any shorter connections. */
    GeorgianWallSlopeGeometry obliqueArm(GeorgianWallOblique arm) {
        float cos = (float) Math.cos(arm.angle()), sin = (float) Math.sin(arm.angle());
        var result = new ArrayList<Surface>(surfaces.size());
        for (Surface surface : surfaces) {
            var vertices = surface.vertices;
            // The ends of the courses are inside the post or touch the other
            // half of the span. Do not draw coincident end faces at the seam.
            if (surface.longRail && vertices[0].z == vertices[1].z && vertices[0].z == vertices[2].z) continue;
            var points = new Vector3f[4];
            for (int i = 0; i < points.length; i++) {
                Vector3f point = vertices[i];
                float dx = point.x - HALF;
                float dz = (float) GeorgianWallOblique.northZ(point.z, surface.centre.z, surface.longRail) - HALF;
                points[i] = new Vector3f(HALF + cos * dx + sin * dz, point.y, HALF + cos * dz - sin * dx);
            }
            result.add(surface.withVertices(points));
        }
        return new GeorgianWallSlopeGeometry(result);
    }

    // Integral block translations never move the texture boundaries in model space.
    // Split once per orientation on resource reload. Synapheia still selects the
    // material, tile and UV phase at the actual world position for every fragment.
    PreparedArm prepareOblique(GeorgianWallOblique arm) {
        var prepared = new PreparedBuilder();
        for (var surface : obliqueArm(arm).surfaces) {
            prepared.add(rotate(surface.vertices, arm.major), false);
        }
        return prepared.finish();
    }

    /** Split projections at integral texture cell boundaries once per layout. The active
     * Synapheia pass still selects the material, phase and any overlays at the world position. */
    static PreparedArm prepareMesh(GeorgianWallMesh.Layout layout) {
        var prepared = new PreparedBuilder();
        for (var quad : GeorgianWallMesh.build(layout)) {
            prepared.add(new Vector3f[]{position(quad.a()), position(quad.b()), position(quad.c()), position(quad.d())}, true);
        }
        return prepared.finish();
    }

    private static final class PreparedBuilder {
        private final FloatArrayList positions = new FloatArrayList(256 * 12);
        private final List<Direction> faces = new ArrayList<>(256);

        void add(Vector3f[] points, boolean preserveThinSurfaces) {
            // The narrow facets of a round baluster are real vertical faces even
            // when the unnormalised cross product is very small.
            Direction face = preserveThinSurfaces ? projection(points) : closestDirection(points, 0);
            var vertices = new ArrayList<SpiralStairCtmGeometry.Vertex>(4);
            for (var v : points) {
                vertices.add(new SpiralStairCtmGeometry.Vertex(v.x, v.y, v.z, -1, 0, false, 0, 0, 0));
            }
            var parts = preserveThinSurfaces ? SpiralStairCtmGeometry.splitPreservingThinSurfaces(face, vertices)
                    : SpiralStairCtmGeometry.split(face, vertices);
            for (var part : parts) {
                for (var quad : SynapheiaRepeatBakedModel.repeatPrimitives(part.vertices(), false)) {
                    faces.add(face);
                    for (int i = 0; i < 4; i++) {
                        var v = quad.get(i == quad.size() ? 0 : i).vertex();
                        positions.add(v.x());
                        positions.add(v.y());
                        positions.add(v.z());
                    }
                }
            }
        }

        PreparedArm finish() {
            return new PreparedArm(positions.toFloatArray(), faces.toArray(Direction[]::new));
        }
    }

    // Use the whole face, including both triangles on a pitched shoe. Choose
    // the same texture plane on both sides of a 45-degree seam despite float noise.
    private static Direction projection(Vector3f[] points) {
        Vector3f normal = new Vector3f(points[2]).sub(points[0]).cross(new Vector3f(points[3]).sub(points[1]));
        float x = Math.abs(normal.x), y = Math.abs(normal.y), z = Math.abs(normal.z);
        float threshold = Math.max(x, Math.max(y, z)) * (1 - EPSILON);
        if (y >= threshold) return normal.y < 0 ? Direction.DOWN : Direction.UP;
        if (x >= threshold) return normal.x < 0 ? Direction.WEST : Direction.EAST;
        return normal.z < 0 ? Direction.NORTH : Direction.SOUTH;
    }

    private static Vector3f position(GeorgianWallMesh.Point p) {
        return new Vector3f((float) ((8 + p.x()) / 16), (float) (p.y() / 16), (float) ((8 + p.z()) / 16));
    }

    record PreparedArm(float[] positions, Direction[] faces) {
        void emit(RenderContext context, Sprite sprite) {
            var emitter = context.getEmitter();
            int offset = 0;
            for (Direction face : faces) {
                for (int i = 0; i < 4; i++, offset += 3) {
                    emitter.pos(i, positions[offset], positions[offset + 1], positions[offset + 2]);
                }
                finishSourceQuad(emitter, face, sprite);
            }
        }
    }

    /** Keep the outer half-post and rails; a single shared post finishes their inner ends. */
    GeorgianWallSlopeGeometry levelArm(boolean diagonal, int centreRise) {
        return levelArm(diagonal, centreRise, centreRise != 0);
    }

    GeorgianWallSlopeGeometry levelArm(boolean diagonal, int centreRise, boolean throughFlight) {
        float dx = diagonal ? DIAGONAL : 0;
        float dz = diagonal ? -DIAGONAL : -1;
        List<Surface> arm = new ArrayList<>();
        for (Surface surface : surfaces) {
            if (!surface.longRail) {
                if (outward(surface.centre, dx, dz) > 0.25F) arm.add(surface);
                continue;
            }
            Vector3f[] trimmed = new Vector3f[4];
            for (int i = 0; i < trimmed.length; i++) {
                Vector3f point = new Vector3f(surface.vertices[i]);
                float distance = outward(point, dx, dz);
                // A mid-flight branch ends within the existing incline post.
                float trim = Math.max(0, (throughFlight ? 0 : surface.railHalfWidth) - distance);
                if (distance < 0.25F) point.y += centreRise / 16F;
                trimmed[i] = point.add(trim * dx, 0, trim * dz);
            }
            arm.add(surface.withVertices(trimmed));
        }
        return new GeorgianWallSlopeGeometry(arm);
    }

    private static float outward(Vector3f point, float dx, float dz) {
        return (point.x - HALF) * dx + (point.z - HALF) * dz;
    }

    /** The below-grade plinth in the next block is needed only if the landing continues ahead. */
    GeorgianWallSlopeGeometry landingFiller() {
        return new GeorgianWallSlopeGeometry(surfaces.stream()
                .filter(surface -> !surface.sloping && surface.longRail && surface.centre.z < -0.25F)
                .toList());
    }

    /**
     * Keep the transition's sloping rails and incline-side border post. Shallow
     * handoffs level out at the far block face. Bring just that end of each
     * rail back to the centre, preserving the exact mating face at the incline.
     * The 45-degree transitions already level out at the centre.
     */
    GeorgianWallSlopeGeometry inclineArm(boolean uphillArm, boolean shallow) {
        List<Surface> arm = new ArrayList<>();
        for (Surface surface : surfaces) {
            if (!surface.sloping) {
                if (uphillArm ? surface.centre.z < 0.25F : surface.centre.z > 0.75F) {
                    arm.add(surface);
                }
                continue;
            }
            if (!shallow) {
                arm.add(surface);
                continue;
            }
            Vector3f[] shortened = new Vector3f[4];
            for (int i = 0; i < shortened.length; i++) {
                Vector3f point = new Vector3f(surface.vertices[i]);
                if (uphillArm ? point.z > HALF : point.z < HALF) {
                    point.z += uphillArm ? -HALF : HALF;
                }
                shortened[i] = point;
            }
            arm.add(surface.withVertices(shortened));
        }
        return new GeorgianWallSlopeGeometry(arm);
    }

    private static Vector3f[] faceVertices(float[] from, float[] to, Direction face) {
        float x1 = from[0];
        float y1 = from[1];
        float z1 = from[2];
        float x2 = to[0];
        float y2 = to[1];
        float z2 = to[2];
        return switch (face) {
            case NORTH -> new Vector3f[]{
                    new Vector3f(x2, y1, z1), new Vector3f(x1, y1, z1),
                    new Vector3f(x1, y2, z1), new Vector3f(x2, y2, z1)
            };
            case SOUTH -> new Vector3f[]{
                    new Vector3f(x1, y1, z2), new Vector3f(x2, y1, z2),
                    new Vector3f(x2, y2, z2), new Vector3f(x1, y2, z2)
            };
            case WEST -> new Vector3f[]{
                    new Vector3f(x1, y1, z1), new Vector3f(x1, y1, z2),
                    new Vector3f(x1, y2, z2), new Vector3f(x1, y2, z1)
            };
            case EAST -> new Vector3f[]{
                    new Vector3f(x2, y1, z2), new Vector3f(x2, y1, z1),
                    new Vector3f(x2, y2, z1), new Vector3f(x2, y2, z2)
            };
            case UP -> new Vector3f[]{
                    new Vector3f(x1, y2, z1), new Vector3f(x1, y2, z2),
                    new Vector3f(x2, y2, z2), new Vector3f(x2, y2, z1)
            };
            case DOWN -> new Vector3f[]{
                    new Vector3f(x1, y1, z2), new Vector3f(x1, y1, z1),
                    new Vector3f(x2, y1, z1), new Vector3f(x2, y1, z2)
            };
        };
    }

    private static Vector3f[] rotate(Vector3f[] source, Direction uphill) {
        int turns = switch (uphill) {
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
        Vector3f[] result = new Vector3f[source.length];
        for (int index = 0; index < source.length; index++) {
            Vector3f vertex = source[index];
            result[index] = switch (turns) {
                case 1 -> new Vector3f(1.0F - vertex.z, vertex.y, vertex.x);
                case 2 -> new Vector3f(1.0F - vertex.x, vertex.y, 1.0F - vertex.z);
                case 3 -> new Vector3f(vertex.z, vertex.y, 1.0F - vertex.x);
                default -> new Vector3f(vertex);
            };
        }
        return result;
    }

    private static Direction closestDirection(Vector3f[] vertices) {
        return closestDirection(vertices, EPSILON);
    }

    private static Direction closestDirection(Vector3f[] vertices, float minimumAreaSquared) {
        Vector3f first = new Vector3f(vertices[1]).sub(vertices[0]);
        Vector3f second = new Vector3f(vertices[2]).sub(vertices[0]);
        Vector3f normal = first.cross(second);
        if (normal.lengthSquared() <= minimumAreaSquared) {
            return Direction.UP;
        }
        return Direction.getFacing(normal.x, normal.y, normal.z);
    }

    private static void emitSourceQuad(QuadEmitter emitter,
                                       Vector3f[] vertices,
                                       Direction face,
                                       Sprite sourceSprite, float rise) {
        for (int index = 0; index < vertices.length; index++) {
            Vector3f vertex = vertices[index];
            emitter.pos(index, vertex.x, vertex.y + rise, vertex.z);
        }
        finishSourceQuad(emitter, face, sourceSprite);
    }

    private static void finishSourceQuad(QuadEmitter emitter, Direction face, Sprite sourceSprite) {
        // Keep the source coordinates safely inside the base sprite so the outer
        // Synapheia pass can identify the material. Synapheia then derives the
        // repeat UVs from the real vertex positions and performs the only split.
        emitter.uv(0, 0.0F, 1.0F);
        emitter.uv(1, 1.0F, 1.0F);
        emitter.uv(2, 1.0F, 0.0F);
        emitter.uv(3, 0.0F, 0.0F);
        emitter.color(-1, -1, -1, -1);
        emitter.cullFace(null);
        emitter.nominalFace(face);
        emitter.spriteBake(sourceSprite, MutableQuadView.BAKE_NORMALIZED);
        emitter.emit();
    }

    private static float[] vector3(JsonElement value, String name) {
        if (value == null || !value.isJsonArray()) {
            throw new IllegalArgumentException(name + " must be a three-number array");
        }
        JsonArray array = value.getAsJsonArray();
        if (array.size() != 3) {
            throw new IllegalArgumentException(name + " must contain exactly three numbers");
        }
        return new float[]{array.get(0).getAsFloat(), array.get(1).getAsFloat(), array.get(2).getAsFloat()};
    }

    private record Surface(Vector3f[] vertices, String elementName, Vector3f centre,
                           boolean sloping, boolean longRail, float railHalfWidth) {
        Surface withVertices(Vector3f[] replacement) {
            return new Surface(replacement, elementName, centre, sloping, longRail, railHalfWidth);
        }
    }


    private record Rotation(float[] origin, float angleRadians, Direction.Axis axis) {
        private static Rotation parse(JsonElement value) {
            if (value == null || !value.isJsonObject()) {
                return new Rotation(new float[]{8.0F, 8.0F, 8.0F}, 0.0F, Direction.Axis.Y);
            }
            JsonObject rotation = value.getAsJsonObject();
            float[] origin = rotation.has("origin")
                    ? vector3(rotation.get("origin"), "rotation origin")
                    : new float[]{8.0F, 8.0F, 8.0F};
            float angle = rotation.has("angle") ? rotation.get("angle").getAsFloat() : 0.0F;
            Direction.Axis axis = switch (rotation.has("axis") ? rotation.get("axis").getAsString() : "y") {
                case "x" -> Direction.Axis.X;
                case "z" -> Direction.Axis.Z;
                default -> Direction.Axis.Y;
            };
            return new Rotation(origin, (float) Math.toRadians(angle), axis);
        }

        private Vector3f transform(Vector3f source) {
            if (Math.abs(angleRadians) <= EPSILON) {
                return source;
            }
            Vector3f result = new Vector3f(source).sub(origin[0], origin[1], origin[2]);
            switch (axis) {
                case X -> result.rotateX(angleRadians);
                case Y -> result.rotateY(angleRadians);
                case Z -> result.rotateZ(angleRadians);
            }
            return result.add(origin[0], origin[1], origin[2]);
        }
    }
}
