package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import com.oliver.erydon.block.GeorgianWallJunction;
import com.oliver.erydon.block.GeorgianWallOblique;
import com.oliver.erydon.block.GeorgianWallPierFooting;
import com.oliver.erydon.block.GeorgianWallSlopeResolver;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.util.Identifier;
import net.minecraft.block.enums.StairShape;
import net.minecraft.util.math.Direction;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.function.Consumer;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertTrue;

class GeorgianWallSlopeGeometryTest {
    private static final ModelExpectation[] EXPECTATIONS = {
            new ModelExpectation("27_upper", 312, 188),
            new ModelExpectation("27_lower", 636, 432),
            new ModelExpectation("27_lower_onramp", 347, 202),
            new ModelExpectation("27_upper_offramp", 348, 202),
            new ModelExpectation("45", 318, 0),
            new ModelExpectation("45_onramp", 350, 0),
            new ModelExpectation("45_offramp", 348, 0)
    };

    @Test
    void emitsOnlyFacesPresentInTheCanonicalModel() throws Exception {
        var model = JsonParser.parseString("""
                {
                  "elements": [
                    {
                      "from": [0, 0, 0],
                      "to": [16, 16, 16],
                      "faces": {
                        "up": {"texture": "#wall"}
                      }
                    }
                  ]
                }
                """).getAsJsonObject();

        GeorgianWallSlopeGeometry geometry = GeorgianWallSlopeGeometry.parse(
                model,
                new Identifier("erydon", "canonical_faces")
        );

        assertEquals(1, geometry.surfaceCount());
        assertEquals(0, geometry.surfaceCount("circular detail"));
    }

    @Test
    void emitsEveryAuthoredFaceAndRetainsCircularDetailIdentity() throws Exception {
        for (ModelExpectation expectation : EXPECTATIONS) {
            GeorgianWallSlopeGeometry geometry = GeorgianWallSlopeGeometry.parse(
                    read(expectation.name()),
                    new Identifier("erydon", "wall_georgian_" + expectation.name())
            );
            assertEquals(expectation.faces(), geometry.surfaceCount(), expectation.name());
            assertEquals(
                    expectation.circularDetailFaces(),
                    geometry.surfaceCount("circular detail"),
                    expectation.name()
            );
        }
    }

    @Test
    void emitsOneSafeSourceQuadPerAuthoredFaceForEveryRotation() throws Exception {
        for (ModelExpectation expectation : EXPECTATIONS) {
            assertSourceEmission(expectation);
        }
    }

    @Test
    void flatCornerArmExcludesTheCentrePostAlreadyProvidedByTheSlope() throws Exception {
        var model = readResource(
                "assets/erydon/models/block/wall/georgian/wall_georgian_side.json"
        );
        GeorgianWallSlopeGeometry fullSide = GeorgianWallSlopeGeometry.parse(
                model,
                new Identifier("erydon", "flat_side")
        );
        GeorgianWallSlopeGeometry arm = fullSide.levelArm(false, 0);

        assertEquals(224, fullSide.surfaceCount());
        assertEquals(117, arm.surfaceCount());
        for (Direction direction : new Direction[]{
                Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST
        }) {
            assertEquals(117, capture(arm, direction).emitted());
        }
    }

    @Test
    void junctionArmsKeepTheInclineSeamAndTerminateInsideTheLevelPost() throws Exception {
        for (String name : List.of("27_lower_onramp", "27_upper_offramp", "45_onramp", "45_offramp")) {
            boolean rises = name.endsWith("_onramp");
            var source = GeorgianWallSlopeGeometry.parse(read(name), new Identifier("erydon", name));
            var arm = source.inclineArm(rises, name.startsWith("27"));
            for (Direction facing : Direction.Type.HORIZONTAL) {
                var full = capture(source, facing).quads();
                var shortened = capture(arm, facing).quads();
                // All original vertices within two pixels of the mating edge remain exact.
                var originalSeam = seam(full, facing, rises);
                assertFalse(originalSeam.isEmpty());
                assertEquals(originalSeam, seam(shortened, facing, rises), name + " " + facing);
                boolean handrailAtPost = false;
                boolean baseAtPost = false;
                for (var quad : shortened) {
                    assertFalse(SpiralStairCtmGeometry.split(quad.face(), quad.vertices()).isEmpty());
                    for (var v : quad.vertices()) {
                        float z = localZ(v, facing);
                        assertTrue(rises ? z < 0.875F : z > 0.125F, name + " has an unused tail");
                        if (Math.abs(z - 0.5F) < 0.18F) {
                            handrailAtPost |= v.y() >= 13.5F / 16 && v.y() <= 15.1F / 16;
                            baseAtPost |= v.y() >= 0 && v.y() <= 1.51F / 16;
                        }
                    }
                }
                assertTrue(handrailAtPost && baseAtPost, name + " " + facing);
            }
        }
    }

    @Test
    void sideBranchesMatchFlatNeighboursAtEveryHeightAndRotation() throws Exception {
        for (boolean diagonal : List.of(false, true)) {
            String name = diagonal ? "wall_georgian_side_diagonal" : "wall_georgian_side";
            var source = GeorgianWallSlopeGeometry.parse(readResource(
                    "assets/erydon/models/block/wall/georgian/" + name + ".json"),
                    new Identifier("erydon", name));
            for (int centreRise : new int[]{-4, 0, 4}) {
                var arm = source.levelArm(diagonal, centreRise);
                for (Direction facing : Direction.Type.HORIZONTAL) {
                    var quads = capture(arm, facing).quads();
                    var expected = seam(capture(source, facing).quads(), facing, true);
                    assertFalse(expected.isEmpty());
                    assertEquals(expected, seam(quads, facing, true), name + " " + facing);
                    boolean meetsPost = false;
                    for (var quad : quads) {
                        assertFalse(SpiralStairCtmGeometry.split(quad.face(), quad.vertices()).isEmpty(),
                                name + " " + facing + " " + quad);
                        for (var v : quad.vertices()) {
                            float z = localZ(v, facing);
                            meetsPost |= Math.abs(z - 0.5F) < 0.25F
                                    && Math.abs(v.y() * 16 - (15 + centreRise)) < 0.001F;
                        }
                    }
                    assertTrue(meetsPost, name + " " + facing + " centre " + centreRise);
                }
            }
        }
    }

    @Test
    void sharedLandingsEmitOnePostAndTheSelectedInclinesAtTheirExactRotatedSeams() throws Exception {
        var upper = parsed("27_upper");
        var lower = parsed("27_lower");
        var low = parsed("27_lower_onramp");
        var high = parsed("27_upper_offramp");
        var steepLow = parsed("45_onramp");
        var steepHigh = parsed("45_offramp");
        var post = flatModel("post");
        var models = new GeorgianWallSlopeModelLoadingPlugin.PreparedModels(upper, lower, low, high,
                parsed("45"), steepLow, steepHigh, flatModel("side"), flatModel("side_diagonal"), post,
                flatModel("pier"), flatModel("pier_stub"));
        var model = new GeorgianWallSlopeBakedModel(null, models);
        var arms = new GeorgianWallSlopeGeometry[]{null, low.inclineArm(true, true),
                high.inclineArm(false, true), steepLow.inclineArm(true, false), steepHigh.inclineArm(false, false)};
        Map<GeorgianWallSlopeResolver.Mode, Set<SpiralStairCtmGeometry.Vertex>> seams = new HashMap<>();
        // Each cardinal can be empty or one of the four grade/direction combinations.
        // Exercise every two-, three- and four-flight combination in the actual emitter.
        int checked = 0;
        for (int layout = 0; layout < 625; layout++) {
            int digits = layout;
            int flights = 0;
            int count = 0;
            int expectedFaces = post.surfaceCount();
            for (Direction outward : Direction.Type.HORIZONTAL) {
                int code = digits % 5;
                digits /= 5;
                if (code != 0) {
                    flights |= code << (3 * outward.getHorizontal());
                    expectedFaces += arms[code].surfaceCount();
                    count++;
                }
            }
            if (count < 2) continue;
            var mode = new GeorgianWallSlopeResolver.Mode(GeorgianWallSlopeResolver.Part.NONE,
                    Direction.NORTH, GeorgianWallSlopeResolver.Profile.NONE,
                    GeorgianWallSlopeResolver.Variant.REGULAR, flights);
            var actual = capture(context -> assertTrue(model.emitResolved(mode, 0, false, GeorgianWallPierFooting.FLAT, context, null)));
            assertEquals(expectedFaces, actual.emitted(), "layout " + layout);
            for (Direction outward : Direction.Type.HORIZONTAL) {
                int code = (flights >> (3 * outward.getHorizontal())) & 7;
                if (code == 0) continue;
                boolean rising = code == 1 || code == 3;
                Direction facing = rising ? outward : outward.getOpposite();
                var expectedSeam = seams.computeIfAbsent(mode.flight(outward),
                        unused -> seam(capture(arms[code], facing).quads(), facing, rising));
                assertTrue(seam(actual.quads(), facing, rising).containsAll(expectedSeam));
            }
            checked++;
        }
        assertEquals(608, checked);
    }

    private static GeorgianWallSlopeGeometry flatModel(String suffix) throws Exception {
        return GeorgianWallSlopeGeometry.parse(readResource("assets/erydon/models/block/wall/georgian/wall_georgian_"
                + suffix + ".json"), new Identifier("erydon", suffix));
    }

    @Test
    void columnEndsKeepTheFourAuthoredCoursesAndDoNotSendALandingThroughTheShaft() throws Exception {
        var side = flatModel("side");
        var models = new GeorgianWallSlopeModelLoadingPlugin.PreparedModels(parsed("27_upper"), parsed("27_lower"),
                parsed("27_lower_onramp"), parsed("27_upper_offramp"), parsed("45"), parsed("45_onramp"),
                parsed("45_offramp"), side, flatModel("side_diagonal"), flatModel("post"),
                flatModel("pier"), flatModel("pier_stub"));
        var model = new GeorgianWallSlopeBakedModel(null, models);
        for (Direction facing : Direction.Type.HORIZONTAL) {
            var end = capture(models.columnEnd, facing);
            assertEquals(18, end.emitted());
            var seam = seam(capture(side, facing).quads(), facing, true);
            var joined = seam(end.quads(), facing, true);
            joined.removeIf(vertex -> localZ(vertex, facing) != 0);
            assertEquals(16, joined.size());
            assertTrue(seam.containsAll(joined));
            for (var quad : end.quads()) {
                assertEquals(1, SpiralStairCtmGeometry.split(quad.face(), quad.vertices()).size());
                for (var vertex : quad.vertices()) {
                    float depth = -localZ(vertex, facing) * 16;
                    assertTrue(depth == 0 || depth == GeorgianWallJunction.COLUMN_REACH);
                    assertTrue(vertex.y() <= 1.5F / 16 || vertex.y() >= 13.5F / 16);
                }
            }
            var high = new GeorgianWallSlopeResolver.Mode(GeorgianWallSlopeResolver.Part.UPPER, facing,
                    GeorgianWallSlopeResolver.Profile.SHALLOW_27, GeorgianWallSlopeResolver.Variant.OFFRAMP);
            int mask = GeorgianWallJunction.bit(facing);
            for (boolean pier : List.of(false, true)) {
                var actual = capture(ctx -> assertTrue(model.emitResolved(high, mask, mask, pier,
                        GeorgianWallPierFooting.FLAT, ctx, null)));
                assertTrue(actual.quads().containsAll(end.quads()));
                assertTrue(actual.quads().stream().flatMap(q -> q.vertices().stream())
                        .allMatch(v -> localZ(v, facing) >= -GeorgianWallJunction.COLUMN_REACH / 16F));
            }
        }
    }

    @Test
    void obliqueRailsAndWorldTextureCoordinatesMeetAtTheSameMidpoint() throws Exception {
        var side = flatModel("side");
        for (var arm : GeorgianWallOblique.values()) {
            var geometry = side.obliqueArm(arm);
            assertEquals(side.surfaceCount() - 8, geometry.surfaceCount()); // no internal end caps
            var near = capture(geometry, arm.major);
            var far = capture(geometry, arm.major.getOpposite());
            var prepared = side.prepareOblique(arm);
            var streamed = capture(context -> prepared.emit(context, null));
            assertEquals(splitForRepeat(near), streamed.quads(), arm.toString());
            for (var quad : streamed.quads()) {
                assertEquals(1, SpiralStairCtmGeometry.split(quad.face(), quad.vertices()).size(),
                        () -> arm + " still crosses a texture boundary");
            }
            var seam = railSeam(near, arm, 0, 0);
            assertTrue(seam.size() >= 16, arm.toString());
            assertEquals(seam, railSeam(far, arm, arm.dx, arm.dz), arm.toString());
        }
    }

    private static List<SourceQuad> splitForRepeat(CapturedEmission authored) {
        var result = new ArrayList<SourceQuad>();
        for (var quad : authored.quads()) {
            for (var part : SpiralStairCtmGeometry.split(quad.face(), quad.vertices())) {
                for (var primitive : SynapheiaRepeatBakedModel.repeatPrimitives(part.vertices(), false)) {
                    var vertices = primitive.stream().map(SpiralStairCtmGeometry.CellVertex::vertex).toList();
                    if (vertices.size() == 3) vertices = SynapheiaRepeatBakedModel.padTriangle(
                            vertices.get(0), vertices.get(1), vertices.get(2));
                    result.add(new SourceQuad(quad.face(), vertices));
                }
            }
        }
        return result;
    }

    private record RailPoint(Direction face, int x, int y, int z, int s, int t) {}

    private static Set<RailPoint> railSeam(CapturedEmission half, GeorgianWallOblique arm, int ox, int oz) {
        var seam = new HashSet<RailPoint>();
        for (var quad : half.quads()) {
            var pieces = SpiralStairCtmGeometry.split(quad.face(), quad.vertices());
            assertFalse(pieces.isEmpty(), () -> arm + " " + quad);
            // The four long courses span more than half a block. Shorter faces
            // are the rounded ornaments, whose halves have different bevels.
            double length = Math.abs(localZ(quad.vertices().get(0), arm.major)
                    - localZ(quad.vertices().get(2), arm.major));
            if (length < 0.5) continue;
            for (var piece : pieces) for (var cell : piece.vertices()) {
                var v = cell.vertex();
                float x = ox + v.x(), z = oz + v.z();
                float along = (x - .5F) * arm.dx + (z - .5F) * arm.dz;
                if (Math.abs(along - 2.5F) > .00001F) continue;
                boolean horizontal = quad.face().getAxis() == Direction.Axis.Y;
                int offsetS = quad.face().getAxis() == Direction.Axis.X ? oz : ox;
                float s = offsetS + piece.cellS() + cell.localS();
                float t = (horizontal ? oz : 0) + piece.cellT() + cell.localT();
                seam.add(new RailPoint(quad.face(), Math.round(x * 10000), Math.round(v.y() * 10000),
                        Math.round(z * 10000), Math.round(s * 10000), Math.round(t * 10000)));
            }
        }
        return seam;
    }

    @Test
    void jointPiersReplaceTheMiddleBalusterAndKeepTheInclineSeams() throws Exception {
        var pier = flatModel("pier");
        var models = new GeorgianWallSlopeModelLoadingPlugin.PreparedModels(parsed("27_upper"), parsed("27_lower"),
                parsed("27_lower_onramp"), parsed("27_upper_offramp"), parsed("45"), parsed("45_onramp"),
                parsed("45_offramp"), flatModel("side"), flatModel("side_diagonal"), flatModel("post"),
                pier, flatModel("pier_stub"));
        var model = new GeorgianWallSlopeBakedModel(null, models);
        for (Direction uphill : Direction.Type.HORIZONTAL) {
            var lower = GeorgianWallSlopeResolver.Part.LOWER;
            var upper = GeorgianWallSlopeResolver.Part.UPPER;
            var steep = GeorgianWallSlopeResolver.Profile.STEEP_45;
            var shallow = GeorgianWallSlopeResolver.Profile.SHALLOW_27;
            var on = GeorgianWallSlopeResolver.Variant.ONRAMP;
            var off = GeorgianWallSlopeResolver.Variant.OFFRAMP;
            var run = GeorgianWallSlopeResolver.Variant.REGULAR;
            for (var mode : List.of(new GeorgianWallSlopeResolver.Mode(lower, uphill, steep, on),
                    new GeorgianWallSlopeResolver.Mode(lower, uphill, steep, off),
                    new GeorgianWallSlopeResolver.Mode(lower, uphill, shallow, on),
                    new GeorgianWallSlopeResolver.Mode(upper, uphill, shallow, off),
                    new GeorgianWallSlopeResolver.Mode(lower, uphill, steep, run),
                    new GeorgianWallSlopeResolver.Mode(lower, uphill, shallow, run),
                    new GeorgianWallSlopeResolver.Mode(upper, uphill, shallow, run))) {
                boolean through = mode.variant() == run;
                Direction levelSide = through ? uphill.rotateYClockwise() : mode.variant() == on
                        ? uphill.getOpposite() : uphill;
                int mask = GeorgianWallJunction.bit(levelSide);
                int rise = GeorgianWallJunction.centreRise(mode);
                var footing = new GeorgianWallPierFooting(mode.profile() == steep ? 1 : .5F,
                        mode.part() == upper ? -.5F : 0, uphill, StairShape.STRAIGHT);
                var actual = capture(ctx -> assertTrue(model.emitResolved(mode, mask, true, footing, ctx, null)));
                var centre = capture(ctx -> pier.seatedPier(footing, rise).emit(ctx, Direction.NORTH, null, rise)).quads();
                var outer = rise == 0 ? models.pierStub : models.levelArm(false, rise, true);
                var incline = through ? models.throughPier(mode) : models.inclineArm(mode, mode.variant() == on);
                var expected = new ArrayList<>(centre);
                expected.addAll(capture(incline, uphill).quads());
                if (GeorgianWallJunction.hasShallowLandingFiller(mode, mask)) {
                    expected.addAll(capture(models.landingFiller, uphill).quads());
                }
                expected.addAll(capture(outer, levelSide).quads());
                assertEquals(expected, actual.quads(), mode.toString());
                assertEquals(1 + rise / 16D, centre.stream().flatMap(q -> q.vertices().stream())
                        .mapToDouble(v -> v.y()).max().orElseThrow(), 1e-6);
                boolean rising = through || mode.variant() == on;
                assertEquals(seam(capture(models.forMode(mode), uphill).quads(), uphill, rising),
                        seam(capture(incline, uphill).quads(), uphill, rising));
                for (var quad : centre) {
                    assertFalse(SpiralStairCtmGeometry.split(quad.face(), quad.vertices()).isEmpty());
                }
            }
        }
    }

    @Test
    void completePierSoleMeetsTheGradeUnderTheLipAndAcrossCornerCreases() throws Exception {
        var pier = flatModel("pier");
        for (Direction uphill : Direction.Type.HORIZONTAL) {
            for (StairShape turn : StairShape.values()) {
                for (var terrain : List.of(new GeorgianWallPierFooting(1, 0, uphill, turn),
                        new GeorgianWallPierFooting(.5F, 0, uphill, turn),
                        new GeorgianWallPierFooting(.5F, -.5F, uphill, turn))) {
                    var surfaces = capture(pier.seatedPier(terrain, 0), Direction.NORTH).quads();
                    for (int ix = 0; ix < 7; ix++) {
                        for (int iz = 0; iz < 7; iz++) {
                            float x = (2.25F + ix * 1.90F) / 16, z = (2.25F + iz * 1.90F) / 16;
                            assertEquals(terrain.height(x, z), lowestFace(surfaces, x, z), 1e-6,
                                    () -> "Daylight or penetration under " + terrain + " at " + x + ", " + z);
                        }
                    }
                    for (var quad : surfaces) {
                        assertFalse(SpiralStairCtmGeometry.split(quad.face(), quad.vertices()).isEmpty());
                    }
                }
            }
        }
    }

    private static GeorgianWallSlopeGeometry parsed(String name) throws Exception {
        return GeorgianWallSlopeGeometry.parse(read(name), new Identifier("erydon", name));
    }

    @Test
    void continuousBaseFollowsTheActualSmoothRampSurfaceInEveryFacing() throws Exception {
        for (Direction uphill : Direction.Type.HORIZONTAL) {
            for (String name : List.of("45", "27_upper", "27_lower")) {
                boolean steep = name.equals("45");
                boolean lowRamp = name.equals("27_upper");
                var centre = capture(parsed(name), uphill).quads();
                var adjacent = steep ? centre : capture(parsed(lowRamp ? "27_lower" : "27_upper"), uphill).quads();
                // Part of the continuous base is emitted by the wall next door. Include both seams.
                for (int i = 0; i < 32; i++) {
                    double progress = (i + .5) / 32;
                    double x = .5 + (progress - .5) * uphill.getOffsetX();
                    double z = .5 + (progress - .5) * uphill.getOffsetZ();
                    double base = lowestFace(centre, x, z);
                    for (int step : new int[]{-1, 1}) {
                        int dy = steep ? step : Math.floorDiv(step + (lowRamp ? 0 : 1), 2);
                        base = Math.min(base, dy + lowestFace(adjacent,
                                x - step * uphill.getOffsetX(), z - step * uphill.getOffsetZ()));
                    }
                    // Heights are relative to the wall cell one block above the ramp's origin.
                    double support = steep ? progress - 1 : progress * .5 - (lowRamp ? 1 : .5);
                    assertEquals(support, base, 1.0 / 32, name + " facing " + uphill + " at " + progress);
                }
            }
        }
    }

    private static double lowestFace(List<SourceQuad> quads, double x, double z) {
        double low = Double.POSITIVE_INFINITY;
        for (SourceQuad quad : quads) {
            var vertices = quad.vertices();
            var a = vertices.get(0);
            for (int k = 1; k < 3; k++) {
                var b = vertices.get(k);
                var c = vertices.get(k + 1);
                double det = (b.x() - a.x()) * (c.z() - a.z()) - (b.z() - a.z()) * (c.x() - a.x());
                if (Math.abs(det) < 1e-9) continue;
                double u = ((x - a.x()) * (c.z() - a.z()) - (z - a.z()) * (c.x() - a.x())) / det;
                double v = ((b.x() - a.x()) * (z - a.z()) - (b.z() - a.z()) * (x - a.x())) / det;
                if (u >= -1e-7 && v >= -1e-7 && u + v <= 1 + 1e-7) {
                    low = Math.min(low, a.y() + u * (b.y() - a.y()) + v * (c.y() - a.y()));
                }
            }
        }
        return low;
    }

    private static Set<SpiralStairCtmGeometry.Vertex> seam(
            List<SourceQuad> quads, Direction facing, boolean rises) {
        var vertices = new HashSet<SpiralStairCtmGeometry.Vertex>();
        for (var quad : quads) {
            for (var v : quad.vertices()) {
                float z = localZ(v, facing);
                if (rises ? z < 0.125F : z > 0.875F) vertices.add(v);
            }
        }
        return vertices;
    }

    private static float localZ(SpiralStairCtmGeometry.Vertex v, Direction facing) {
        return switch (facing) {
            case NORTH -> v.z();
            case EAST -> 1 - v.x();
            case SOUTH -> 1 - v.z();
            case WEST -> v.x();
            default -> throw new IllegalArgumentException();
        };
    }

    private static void assertSourceEmission(ModelExpectation expectation) throws Exception {
        GeorgianWallSlopeGeometry geometry = GeorgianWallSlopeGeometry.parse(
                read(expectation.name()),
                new Identifier("erydon", "wall_georgian_" + expectation.name())
        );
        for (Direction uphill : new Direction[]{
                Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST
        }) {
            CapturedEmission capture = capture(geometry, uphill);

            assertEquals(
                    expectation.faces(),
                    capture.emitted(),
                    expectation.name() + " facing " + uphill
            );
            for (float[] vertexUv : capture.uv()) {
                assertTrue(vertexUv[0] >= 0.0F && vertexUv[0] <= 1.0F);
                assertTrue(vertexUv[1] >= 0.0F && vertexUv[1] <= 1.0F);
            }
            for (int quadIndex = 0; quadIndex < capture.quads().size(); quadIndex++) {
                SourceQuad sourceQuad = capture.quads().get(quadIndex);
                assertTrue(
                        !SpiralStairCtmGeometry.split(sourceQuad.face(), sourceQuad.vertices()).isEmpty(),
                        expectation.name() + " face " + quadIndex + " (" + sourceQuad.face()
                                + ", " + sourceQuad.vertices() + ") cannot be split when facing " + uphill
                );
            }
        }
    }

    private static CapturedEmission capture(GeorgianWallSlopeGeometry geometry,
                                             Direction uphill) {
        return capture(context -> geometry.emit(context, uphill, null));
    }

    private static CapturedEmission capture(Consumer<RenderContext> draw) {
        AtomicInteger emitted = new AtomicInteger();
        float[][] uv = new float[4][2];
        List<SourceQuad> sourceQuads = new ArrayList<>();
        QuadEmitter emitter = proxyEmitter(emitted, uv, sourceQuads);
        RenderContext context = (RenderContext) Proxy.newProxyInstance(
                RenderContext.class.getClassLoader(),
                new Class<?>[]{RenderContext.class},
                (proxy, method, arguments) -> {
                    if ("getEmitter".equals(method.getName())) {
                        return emitter;
                    }
                    return defaultValue(method.getReturnType(), proxy);
                }
        );
        draw.accept(context);
        return new CapturedEmission(emitted.get(), uv, List.copyOf(sourceQuads));
    }

    private static QuadEmitter proxyEmitter(AtomicInteger emitted,
                                            float[][] uv,
                                            List<SourceQuad> sourceQuads) {
        Object[] holder = new Object[1];
        float[][] positions = new float[4][3];
        QuadEmitter emitter = (QuadEmitter) Proxy.newProxyInstance(
                QuadEmitter.class.getClassLoader(),
                new Class<?>[]{QuadEmitter.class},
                (proxy, method, arguments) -> {
                    if ("emit".equals(method.getName())) {
                        emitted.incrementAndGet();
                        List<SpiralStairCtmGeometry.Vertex> vertices = new ArrayList<>(4);
                        for (float[] position : positions) {
                            vertices.add(new SpiralStairCtmGeometry.Vertex(
                                    position[0], position[1], position[2],
                                    -1, 0, false, 0.0F, 0.0F, 0.0F
                            ));
                        }
                        sourceQuads.add(new SourceQuad(lightFace(positions), List.copyOf(vertices)));
                        return null;
                    }
                    if ("pos".equals(method.getName()) && arguments != null
                            && arguments.length == 4 && arguments[0] instanceof Integer index
                            && arguments[1] instanceof Float x && arguments[2] instanceof Float y
                            && arguments[3] instanceof Float z) {
                        positions[index][0] = x;
                        positions[index][1] = y;
                        positions[index][2] = z;
                    }
                    if ("uv".equals(method.getName()) && arguments != null
                            && arguments.length == 3 && arguments[0] instanceof Integer index
                            && arguments[1] instanceof Float u && arguments[2] instanceof Float v) {
                        uv[index][0] = u;
                        uv[index][1] = v;
                    }
                    return defaultValue(method.getReturnType(), holder[0]);
                }
        );
        holder[0] = emitter;
        return emitter;
    }

    private static Direction lightFace(float[][] positions) {
        float firstX = positions[1][0] - positions[0][0];
        float firstY = positions[1][1] - positions[0][1];
        float firstZ = positions[1][2] - positions[0][2];
        float secondX = positions[2][0] - positions[0][0];
        float secondY = positions[2][1] - positions[0][1];
        float secondZ = positions[2][2] - positions[0][2];
        return Direction.getFacing(
                firstY * secondZ - firstZ * secondY,
                firstZ * secondX - firstX * secondZ,
                firstX * secondY - firstY * secondX
        );
    }

    private static Object defaultValue(Class<?> type, Object fluentValue) {
        if (type == void.class) {
            return null;
        }
        if (type == boolean.class) {
            return false;
        }
        if (type == int.class) {
            return 0;
        }
        if (type == float.class) {
            return 0.0F;
        }
        if (type.isInstance(fluentValue)) {
            return fluentValue;
        }
        return null;
    }

    private record SourceQuad(Direction face, List<SpiralStairCtmGeometry.Vertex> vertices) {
    }

    private record CapturedEmission(int emitted, float[][] uv, List<SourceQuad> quads) {
    }

    private record ModelExpectation(String name, int faces, int circularDetailFaces) {
    }

    private static com.google.gson.JsonObject read(String name) throws IOException {
        String path = "assets/erydon/authoring_models/block/wall/georgian/wall_georgian_"
                + name + ".json";
        return readResource(path);
    }

    private static com.google.gson.JsonObject readResource(String path) throws IOException {
        try (InputStream stream = GeorgianWallSlopeGeometryTest.class
                .getClassLoader()
                .getResourceAsStream(path)) {
            assertNotNull(stream, path);
            try (InputStreamReader reader = new InputStreamReader(stream, StandardCharsets.UTF_8)) {
                return JsonParser.parseReader(reader).getAsJsonObject();
            }
        }
    }
}
