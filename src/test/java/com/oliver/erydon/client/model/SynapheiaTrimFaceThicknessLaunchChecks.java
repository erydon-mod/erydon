package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import com.oliver.erydon.block.LayerMultifaceBlock;
import com.oliver.erydon.block.ShallowStairsBottomBlock;
import com.oliver.erydon.block.ShallowStairsTopBlock;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.StairShape;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.resource.metadata.AnimationResourceMetadata;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteContents;
import net.minecraft.client.texture.SpriteDimensions;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import javax.imageio.ImageIO;
import java.awt.image.BufferedImage;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;

/** Real half-block bands qualify before native-quad and signed-cell subdivision. */
final class SynapheiaTrimFaceThicknessLaunchChecks {
    private static final double EPS = .00001, STRIPE = 7.5 / 64;
    private static int predicateCases, faceCases, sourceFragments, opaqueEdges, retainedNarrowFaces, bareFlightRisers;
    private static int junctionScenes, junctionOpaqueSamples, junctionClearSamples;
    private static int placedCornerPlanes;

    private SynapheiaTrimFaceThicknessLaunchChecks() { }

    static void run() throws Exception {
        thresholdCases();
        if (RendererAccess.INSTANCE.getRenderer() == null) {
            RendererAccess.INSTANCE.registerRenderer(IndigoRenderer.INSTANCE);
        }
        try (Harness harness = new Harness()) {
            for (String metal : List.of("bronze", "silver")) {
                Family family = family(metal);
                BufferedImage[] masks = readMasks(metal);
                for (Direction facing : Direction.Type.HORIZONTAL) {
                    BlockState standard = state(family.stair, facing),
                            lower = state(family.lower, facing),
                            upper = state(family.upper, facing);
                    Direction front = facing.getOpposite();
                    // Medium's front spans 10/16; the 6/16 rear is below the perimeter threshold.
                    completeFace(harness, family, lower, front,
                            List.of(rect(front, 0, 1, -.375, 0), rect(front, 0, 1, 0, .25)), masks,
                            "lower front spans two world cells");
                    completeFace(harness, family, upper, front,
                            List.of(rect(front, 0, 1, .125, .75)), masks, "upper front");
                    shallowRear(harness, family, lower, facing, .125);
                    shallowRear(harness, family, upper, facing, .625);
                    completeFace(harness, family, standard, facing,
                            List.of(rect(facing, 0, 1, 0, .5), rect(facing, 0, 1, .5, 1)), masks,
                            "standard full rear: authored base plus step");
                    completeFace(harness, family, standard, Direction.DOWN,
                            List.of(new Patch(Direction.DOWN, 0, 0, 1, 0, 1)), masks,
                            "standard full underside");
                    BlockState inverted = standard.with(StairsBlock.HALF, BlockHalf.TOP);
                    completeFace(harness, family, inverted, Direction.UP,
                            List.of(new Patch(Direction.UP, 1, 0, 1, 0, 1)), masks,
                            "inverted standard full top");
                    contextualRiser(harness, family, lower, upper, facing);
                }
                narrowExternalFaces(harness, family);
                qualifyingVeneerFaces(harness, family, masks);
                junctions(harness, family, masks);
                actualPlacedCorner(harness, family, masks);
            }
        }
        require(predicateCases > 0 && faceCases == 64 && sourceFragments > faceCases && opaqueEdges > 0
                        && retainedNarrowFaces == 40 && bareFlightRisers == 8 && junctionScenes == 42
                        && placedCornerPlanes == 10
                        && junctionOpaqueSamples > 0 && junctionClearSamples > 0,
                "Incomplete face-thickness matrix");
        System.out.println("ERYDON_TRIM_FACE_THICKNESS_OK predicates=" + predicateCases
                + " qualified_faces=" + faceCases
                + " source_fragments=" + sourceFragments + " opaque_outer_edge_samples=" + opaqueEdges
                + " retained_narrow_exterior_faces=" + retainedNarrowFaces
                + " bare_contextual_risers=" + bareFlightRisers
                + " partial_junction_scenes=" + junctionScenes
                + " actual_TJ2_W_plane_groups=" + placedCornerPlanes
                + " junction_opaque_samples=" + junctionOpaqueSamples
                + " junction_clear_samples=" + junctionClearSamples
                + " (inclusive4/8; both metals, four facings; native lower-front signed cells and full stair faces)");
    }

    private static void thresholdCases() {
        double[] widths = {.125, .25, .375, .499, .5, .501, .625, 1};
        for (Direction face : Direction.values()) {
            for (double width : widths) {
                for (boolean transpose : new boolean[]{false, true}) {
                    Patch patch = transpose ? new Patch(face, plane(face), 0, width, 0, 1)
                            : new Patch(face, plane(face), 0, 1, 0, width);
                    boolean expected = width >= .5;
                    require(SynapheiaMultifaceConnections.hasPerimeterThickness(patch.surface()) == expected,
                            "4/8 cutoff changed: " + face + "/" + width + "/transpose=" + transpose);
                    predicateCases++;
                }
            }
        }
        for (Direction face : Direction.values()) {
            require(SynapheiaMultifaceConnections.hasPerimeterThickness(
                            new Patch(face, plane(face), 0, 1, -.25, .25).surface()),
                    "A whole half-block band did not qualify");
            require(!SynapheiaMultifaceConnections.hasPerimeterThickness(
                            new Patch(face, plane(face), 0, 1, -.25, 0).surface())
                            && !SynapheiaMultifaceConnections.hasPerimeterThickness(
                            new Patch(face, plane(face), 0, 1, 0, .25).surface()),
                    "Quarter-height fragments were individually misclassified");
            predicateCases += 3;
        }
    }

    private static void completeFace(Harness harness, Family family, BlockState state, Direction face,
                                     List<Patch> fragments, BufferedImage[] masks, String context) throws Exception {
        var rule = family.rule();
        var renderer = harness.renderer(state, rule);
        var cache = new SynapheiaNeighbourCache(
                pos -> pos.equals(BlockPos.ORIGIN) ? state : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
        Map<Object, Object> selected = new LinkedHashMap<>();
        List<PaintQuad> output = new ArrayList<>();
        double s0 = fragments.stream().mapToDouble(p -> p.s0).min().orElseThrow(),
                s1 = fragments.stream().mapToDouble(p -> p.s1).max().orElseThrow();
        double t0 = fragments.stream().mapToDouble(p -> p.t0).min().orElseThrow(),
                t1 = fragments.stream().mapToDouble(p -> p.t1).max().orElseThrow();
        boolean fractional = Math.abs(s0) > EPS || Math.abs(t0) > EPS
                || Math.abs(s1 - 1) > EPS || Math.abs(t1 - 1) > EPS;
        for (Patch patch : fragments) {
            Object chosen = harness.select.invoke(renderer, cache, selected, state, face, rule, patch.vertices());
            if (fractional) {
                require(value(chosen, "trimSurface") != null,
                        "A qualifying physical band retained a partial rectangular-cell frame: "
                                + context + "/" + state + "/" + face);
            }
            var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
            int emitted = (int) harness.emit.invoke(renderer, builder.getEmitter(), cache, selected,
                    state, BlockPos.ORIGIN, harness.source(patch, rule));
            require(emitted > 0, "Qualified face lost its substrate: " + context);
            builder.build().forEach(quad -> {
                double meanU = 0;
                for (int v = 0; v < 4; v++) {
                    meanU += quad.u(v) / 4;
                }
                int tile = (int) Math.floor(meanU * 47);
                require(tile >= 0 && tile < 47 && (!fractional || tile == 14 || tile == 26),
                        "Qualified fractional face retained a stock frame sprite: " + context + "/tile=" + tile);
                List<PaintVertex> vertices = new ArrayList<>();
                for (int v = 0; v < 4; v++) {
                    P p = project(face, quad.x(v), quad.y(v), quad.z(v));
                    require(p.s >= patch.s0 - EPS * 4 && p.s <= patch.s1 + EPS * 4
                                    && p.t >= patch.t0 - EPS * 4 && p.t <= patch.t1 + EPS * 4,
                            "Perimeter left its original native fragment: " + context);
                    require(quad.tag() == 853 && quad.lightmap(v) == 0x00F000F0,
                            "Perimeter lost native tag/lightmap ownership");
                    vertices.add(new PaintVertex(p, quad.u(v) * 47 - tile, quad.v(v)));
                }
                output.add(new PaintQuad(tile, visible(vertices)));
            });
            sourceFragments++;
        }
        for (double fraction : new double[]{.25, .5, .75}) {
            for (P sample : List.of(new P(s0 + STRIPE, t0 + (t1 - t0) * fraction),
                    new P(s1 - STRIPE, t0 + (t1 - t0) * fraction),
                    new P(s0 + (s1 - s0) * fraction, t0 + STRIPE),
                    new P(s0 + (s1 - s0) * fraction, t1 - STRIPE))) {
                require(painted(output, masks, sample),
                        "The qualified face lacks a complete outer perimeter: " + context + "/" + face + "/" + sample);
                opaqueEdges++;
            }
        }
        require(!painted(output, masks, new P((s0 + s1) / 2, (t0 + t1) / 2)),
                "An internal baked-quad/cell seam left a crossbar in the face centre: " + context);
        faceCases++;
    }

    private static void shallowRear(Harness harness, Family family, BlockState state, Direction face, double low)
            throws Exception {
        Patch patch = rect(face, 0, 1, low, low + .375);
        var cache = new SynapheiaNeighbourCache(
                pos -> pos.equals(BlockPos.ORIGIN) ? state : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
        var rule = family.rule();
        var renderer = harness.renderer(state, rule);
        Object selected = harness.select.invoke(renderer, cache, new LinkedHashMap<>(), state, face, rule, patch.vertices());
        require(value(selected, "trimSurface") == null, "Narrow rear acquired oversized perimeter " + state);
        var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
        int emitted = (int) harness.emit.invoke(renderer, builder.getEmitter(), cache, new LinkedHashMap<>(),
                state, BlockPos.ORIGIN, harness.source(patch, rule));
        require(emitted > 0, "Narrow rear lost its inlay " + state);
        retainedNarrowFaces++;
    }

    /** Two separated narrow veneers cannot qualify through their shared bounding box. */
    private static void narrowExternalFaces(Harness harness, Family family) throws Exception {
        for (int depth = 1; depth <= 3; depth++) {
            BlockState state = family.layer.getDefaultState().with(LayerMultifaceBlock.LAYERS, depth)
                    .with(LayerMultifaceBlock.NORTH, true).with(LayerMultifaceBlock.SOUTH, true);
            for (Direction face : List.of(Direction.WEST, Direction.EAST)) {
                for (Patch patch : List.of(new Patch(face, plane(face), 0, depth / 8.0, 0, 1),
                        new Patch(face, plane(face), 1 - depth / 8.0, 1, 0, 1))) {
                    require(!SynapheiaMultifaceConnections.hasPerimeterThickness(patch.surface()),
                            "A real narrow veneer end passed4/8 cutoff");
                    var rule = family.rule();
                    var renderer = harness.renderer(state, rule);
                    var cache = new SynapheiaNeighbourCache(
                            pos -> pos.equals(BlockPos.ORIGIN) ? state : Blocks.AIR.getDefaultState(),
                            BlockPos.ORIGIN);
                    Object selected = harness.select.invoke(renderer, cache, new LinkedHashMap<>(),
                            state, face, rule, patch.vertices());
                    require(value(selected, "trimSurface") == null,
                            "Separated narrow strips were promoted by a1x1 bounding box");
                    var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
                    int emitted = (int) harness.emit.invoke(renderer, builder.getEmitter(), cache,
                            new LinkedHashMap<>(), state, BlockPos.ORIGIN, harness.source(patch, rule));
                    final int[] quads = {0};
                    builder.build().forEach(quad -> quads[0]++);
                    require(emitted > 0 && quads[0] > 0,
                            "A narrow outer strip was deleted as though it were an internal riser");
                    retainedNarrowFaces++;
                }
            }
        }
    }

    /** Same native rim at3/8,4/8,5/8 brackets the cutoff without changing the shape family. */
    private static void qualifyingVeneerFaces(Harness harness, Family family, BufferedImage[] masks) throws Exception {
        for (int layers : new int[]{4, 5}) {
            double depth = layers / 8.0;
            BlockState state = family.layer.getDefaultState().with(LayerMultifaceBlock.LAYERS, layers)
                    .with(LayerMultifaceBlock.NORTH, true);
            for (Direction face : List.of(Direction.WEST, Direction.EAST)) {
                completeFace(harness, family, state, face,
                        List.of(new Patch(face, plane(face), 0, depth, 0, 1)), masks,
                        "native veneer rim layers=" + layers);
            }
            for (Direction face : List.of(Direction.UP, Direction.DOWN)) {
                completeFace(harness, family, state, face,
                        List.of(new Patch(face, plane(face), 0, 1, 0, depth)), masks,
                        "native horizontal veneer rim layers=" + layers);
            }
            completeFace(harness, family, state, Direction.NORTH,
                    List.of(new Patch(Direction.NORTH, 0, 0, 1, 0, 1)), masks,
                    "native broad outer veneer layers=" + layers);
            completeFace(harness, family, state, Direction.SOUTH,
                    List.of(new Patch(Direction.SOUTH, depth, 0, 1, 0, 1)), masks,
                    "native broad inset veneer layers=" + layers);
        }
    }

    private static void contextualRiser(Harness harness, Family family, BlockState lower,
                                       BlockState upper, Direction facing) throws Exception {
        Direction front = facing.getOpposite();
        BlockPos previous = new BlockPos(front.getOffsetX(), -1, front.getOffsetZ());
        var cache = new SynapheiaNeighbourCache(pos -> pos.equals(BlockPos.ORIGIN) ? lower
                : pos.equals(previous) ? upper : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
        // Upper rear world[-.375,0] overlaps lower front[-.375,.25]; visible riser[0,.25] stays bare.
        Patch exposed = rect(front, 0, 1, 0, .25);
        var rule = family.rule();
        var renderer = harness.renderer(lower, rule);
        var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
        harness.emit.invoke(renderer, builder.getEmitter(), cache, new LinkedHashMap<>(),
                lower, BlockPos.ORIGIN, harness.source(exposed, rule));
        final int[] quads = {0};
        builder.build().forEach(quad -> quads[0]++);
        require(quads[0] == 0,
                "4/8 qualification restored an overlay/PBR mesh on the contextual quarter-step riser");
        bareFlightRisers++;
    }

    /** Half-edge junctions are sampled on both owners, away from ambiguity at a sprite corner. */
    private static void junctions(Harness harness, Family family, BufferedImage[] masks) throws Exception {
        BlockState stair = state(family.stair, Direction.NORTH), cube = family.cube.getDefaultState();
        List<SceneOwner> fb1 = List.of(
                new SceneOwner(new BlockPos(-1, 0, 0), cube, List.of(rect(Direction.SOUTH, 0, 1, 0, 1))),
                new SceneOwner(BlockPos.ORIGIN, stair, List.of(rect(Direction.SOUTH, 0, 1, 0, .5))),
                new SceneOwner(new BlockPos(1, 0, 0), cube, List.of(rect(Direction.SOUTH, 0, 1, 0, 1))));
        List<SceneOwner> tj1 = List.of(
                new SceneOwner(new BlockPos(-1, 0, 0), stair, List.of(new Patch(Direction.UP, 1, 0, 1, 0, .5))),
                new SceneOwner(BlockPos.ORIGIN, cube, List.of(new Patch(Direction.UP, 1, 0, 1, 0, 1))),
                new SceneOwner(new BlockPos(1, 0, 0), stair, List.of(new Patch(Direction.UP, 1, 0, 1, 0, .5))));
        List<SceneOwner> fb2 = List.of(
                new SceneOwner(BlockPos.ORIGIN, stair, List.of(
                        new Patch(Direction.EAST, 1, 0, 1, 0, .5),
                        new Patch(Direction.EAST, 1, 0, .5, .5, 1))),
                new SceneOwner(new BlockPos(0, 1, 0), cube, List.of(new Patch(Direction.EAST, 1, 0, 1, 0, 1))));
        List<SceneOwner> st2 = List.of(
                new SceneOwner(BlockPos.ORIGIN, stair, List.of(new Patch(Direction.UP, 1, 0, 1, 0, .5))),
                new SceneOwner(new BlockPos(1, 0, 0), cube, List.of(new Patch(Direction.UP, 1, 0, 1, 0, 1))));
        for (int rotation = 0; rotation < 4; rotation++) {
            assertJunction(harness, family, masks, fb1, Direction.SOUTH, 1, rotation, "FB1 front", List.of(
                    clear(-STRIPE, .25), clear(STRIPE, .25), clear(1 - STRIPE, .25), clear(1 + STRIPE, .25),
                    opaque(-STRIPE, .75), opaque(1 + STRIPE, .75), opaque(.5, .5 - STRIPE),
                    opaque(-.5, STRIPE), opaque(.5, STRIPE), opaque(1.5, STRIPE)));
            assertJunction(harness, family, masks, tj1, Direction.UP, 1, rotation, "TJ1 top", List.of(
                    clear(-STRIPE, .25), clear(STRIPE, .25), clear(1 - STRIPE, .25), clear(1 + STRIPE, .25),
                    opaque(STRIPE, .75), opaque(1 - STRIPE, .75),
                    opaque(-.5, .5 - STRIPE), opaque(1.5, .5 - STRIPE),
                    opaque(STRIPE, .5 - STRIPE), opaque(1 - STRIPE, .5 - STRIPE)));
            assertJunction(harness, family, masks, fb2, Direction.EAST, 1, rotation, "FB2 side", List.of(
                    clear(.25, 1 - STRIPE), clear(.25, 1 + STRIPE), opaque(.75, 1 + STRIPE),
                    opaque(.5 - STRIPE, .75), opaque(.5 - STRIPE, 1 + STRIPE)));
            assertJunction(harness, family, masks, st2, Direction.UP, 1, rotation, "ST2 top", List.of(
                    clear(1 - STRIPE, .25), clear(1 + STRIPE, .25),
                    opaque(1 + STRIPE, .75), opaque(.5, .5 - STRIPE),
                    opaque(1 + STRIPE, .5 - STRIPE)));
        }
    }

    /** Pin the live TJ2-W states after vanilla placement has formed the outer corner. */
    private static void actualPlacedCorner(Harness harness, Family family, BufferedImage[] masks) throws Exception {
        verifyNativeVariant(family, "facing=west,half=bottom,shape=outer_right", 180, "minecraft:block/outer_stairs");
        verifyNativeVariant(family, "facing=north,half=bottom,shape=straight", 270, "minecraft:block/stairs");

        // The y=180 outer quarter is x0...5,z0...5. The north straight tread
        // at x=-1 extends that arm left; the cube at z=-1 extends it forward.
        assertJunction(harness, family, masks, placedCornerScene(family,
                List.of(new Patch(Direction.UP, 1, 0, .5, 0, .5)),
                List.of(new Patch(Direction.UP, 1, 0, 1, 0, .5)),
                List.of(new Patch(Direction.UP, 1, 0, 1, 0, 1))),
                Direction.UP, 1, 0, "TJ2-W actual high top", List.of(
                        opaque(STRIPE, -.5), opaque(.5, -1 + STRIPE), opaque(1 - STRIPE, -.5),
                        opaque(.75, -STRIPE), opaque(.5 - STRIPE, .25),
                        opaque(.25, .5 - STRIPE), opaque(-.5, .5 - STRIPE),
                        opaque(-1 + STRIPE, .25), opaque(-.5, STRIPE),
                        opaque(STRIPE, STRIPE), opaque(.5 - STRIPE, -STRIPE),
                        // Both shared top seams are open. The two concave cusps
                        // must not grow a straight spur into the high quarter.
                        clear(.25, -STRIPE), clear(.25, STRIPE),
                        clear(-STRIPE, .25), clear(STRIPE, .25), clear(.25, .25)));
        placedCornerPlanes++;

        // Emit the full authored base-top quads. The renderer must remove the
        // parts hidden by their own upper cuboids, then join the exposed L.
        assertJunction(harness, family, masks, placedCornerScene(family,
                List.of(new Patch(Direction.UP, .5, 0, 1, 0, 1)),
                List.of(new Patch(Direction.UP, .5, 0, 1, 0, 1)), List.of()),
                Direction.UP, .5, 0, "TJ2-W actual low top", List.of(
                        opaque(-1 + STRIPE, .75), opaque(-.5, .5 + STRIPE),
                        opaque(.25, .5 + STRIPE), opaque(.5 + STRIPE, .25),
                        opaque(.75, STRIPE), opaque(1 - STRIPE, .25), opaque(1 - STRIPE, .75),
                        opaque(-.5, 1 - STRIPE), opaque(.25, 1 - STRIPE), opaque(.75, 1 - STRIPE),
                        opaque(.5 + STRIPE, .5 + STRIPE),
                        clear(-STRIPE, .75), clear(STRIPE, .75),
                        clear(.75, .5 - STRIPE), clear(.75, .5 + STRIPE), clear(.25, .25)));
        placedCornerPlanes++;

        assertJunction(harness, family, masks, placedCornerScene(family,
                List.of(new Patch(Direction.EAST, .5, 0, .5, .5, 1)), List.of(), List.of()),
                Direction.EAST, .5, 0, "TJ2-W actual east corner riser", List.of(
                        opaque(STRIPE, .75), opaque(.5 - STRIPE, .75),
                        opaque(.25, .5 + STRIPE), opaque(.25, 1 - STRIPE), clear(.25, .75)));
        placedCornerPlanes++;

        assertJunction(harness, family, masks, placedCornerScene(family,
                List.of(new Patch(Direction.SOUTH, .5, 0, .5, .5, 1)),
                List.of(new Patch(Direction.SOUTH, .5, 0, 1, .5, 1)), List.of()),
                Direction.SOUTH, .5, 0, "TJ2-W actual merged south riser", List.of(
                        opaque(-1 + STRIPE, .75), opaque(.5 - STRIPE, .75),
                        opaque(-.5, .5 + STRIPE), opaque(.25, .5 + STRIPE),
                        opaque(-.5, 1 - STRIPE), opaque(.25, 1 - STRIPE),
                        clear(-STRIPE, .75), clear(STRIPE, .75), clear(-.25, .75)));
        placedCornerPlanes++;

        // The cube's south source is authored full size, but only its upper
        // right quarter remains visible beside the actual outer corner.
        assertJunction(harness, family, masks, placedCornerScene(family, List.of(), List.of(),
                List.of(new Patch(Direction.SOUTH, 1, 0, 1, 0, 1))),
                Direction.SOUTH, 0, 0, "TJ2-W actual exposed cube wall", List.of(
                        opaque(.5 + STRIPE, .75), opaque(1 - STRIPE, .75),
                        opaque(.75, .5 + STRIPE), opaque(.75, 1 - STRIPE),
                        clear(.75, .75), clear(.25, .75), clear(.75, .25)));
        placedCornerPlanes++;
    }

    private static List<SceneOwner> placedCornerScene(Family family, List<Patch> corner,
                                                     List<Patch> straight, List<Patch> cube) {
        return List.of(new SceneOwner(BlockPos.ORIGIN,
                        state(family.stair, Direction.WEST).with(StairsBlock.SHAPE, StairShape.OUTER_RIGHT), corner),
                new SceneOwner(new BlockPos(-1, 0, 0),
                        state(family.stair, Direction.NORTH).with(StairsBlock.SHAPE, StairShape.STRAIGHT), straight),
                new SceneOwner(new BlockPos(0, 0, -1), family.cube.getDefaultState(), cube));
    }

    /** Fixture coordinates are tied to the real native JSON lineage, not collision shapes. */
    private static void verifyNativeVariant(Family family, String state, int turns, String template) throws Exception {
        Path assets = Path.of(System.getProperty("erydon.trim.sourceRoot", "."), "src/main/resources/assets");
        var variant = JsonParser.parseString(Files.readString(assets.resolve("erydon/blockstates/"
                + id(family.stair).getPath() + ".json"))).getAsJsonObject().getAsJsonObject("variants").getAsJsonObject(state);
        require(variant.get("y").getAsInt() == turns && (!variant.has("x") || variant.get("x").getAsInt() == 0),
                "The live corner fixture no longer has its pinned native rotation: " + state);
        String model = variant.get("model").getAsString();
        Set<String> seen = new java.util.HashSet<>();
        while (!model.startsWith("minecraft:")) {
            require(seen.add(model), "Cyclic native stair model parent");
            Identifier name = new Identifier(model);
            var child = JsonParser.parseString(Files.readString(assets.resolve(name.getNamespace()
                    + "/models/" + name.getPath() + ".json"))).getAsJsonObject();
            require(!child.has("elements") && child.has("parent"), "Native stair fixture acquired custom geometry");
            model = child.get("parent").getAsString();
        }
        require(model.equals(template), "The live corner fixture no longer uses the pinned vanilla stair template");
    }

    private static Probe opaque(double s, double t) {
        return new Probe(new P(s, t), true);
    }

    private static Probe clear(double s, double t) {
        return new Probe(new P(s, t), false);
    }

    private static void assertJunction(Harness harness, Family family, BufferedImage[] masks,
                                       List<SceneOwner> original, Direction originalFace, double originalPlane,
                                       int rotation, String context, List<Probe> samples) throws Exception {
        List<SceneOwner> scene = original.stream().map(owner -> rotate(owner, rotation)).toList();
        Direction face = rotate(originalFace, rotation);
        List<PaintQuad> output = new ArrayList<>();
        var rule = family.rule();
        for (SceneOwner owner : scene) {
            var renderer = harness.renderer(owner.state, rule);
            var cache = new SynapheiaNeighbourCache(pos -> scene.stream().filter(o -> o.pos.equals(pos))
                    .findFirst().map(o -> o.state).orElse(Blocks.AIR.getDefaultState()), owner.pos);
            Map<Object, Object> selected = new LinkedHashMap<>();
            for (Patch patch : owner.patches) {
                var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
                int emitted = (int) harness.emit.invoke(renderer, builder.getEmitter(), cache, selected,
                        owner.state, owner.pos, harness.source(patch, rule));
                require(emitted > 0, "A junction lost its source substrate: " + context);
                builder.build().forEach(quad -> {
                    double meanU = 0;
                    for (int v = 0; v < 4; v++) {
                        meanU += quad.u(v) / 4;
                    }
                    int tile = (int) Math.floor(meanU * 47);
                    require(tile == 14 || tile == 26,
                            "Partial junction retained an independently framed sprite: " + context + "/tile=" + tile);
                    List<PaintVertex> vertices = new ArrayList<>();
                    for (int v = 0; v < 4; v++) {
                        P local = project(face, quad.x(v), quad.y(v), quad.z(v));
                        require(local.s >= patch.s0 - EPS * 4 && local.s <= patch.s1 + EPS * 4
                                        && local.t >= patch.t0 - EPS * 4 && local.t <= patch.t1 + EPS * 4,
                                "Junction Trim escaped its real source: " + context);
                        require(quad.tag() == 853 && quad.lightmap(v) == 0x00F000F0,
                                "Junction Trim lost source attributes");
                        P world = project(face, quad.x(v) + owner.pos.getX(),
                                quad.y(v) + owner.pos.getY(), quad.z(v) + owner.pos.getZ());
                        vertices.add(new PaintVertex(world, quad.u(v) * 47 - tile, quad.v(v)));
                    }
                    output.add(new PaintQuad(tile, visible(vertices)));
                });
                sourceFragments++;
            }
        }
        for (Probe probe : samples) {
            Point point = point(originalFace, originalPlane, probe.point.s, probe.point.t);
            Point turned = rotate(point, rotation);
            P sample = project(face, turned.x(), turned.y(), turned.z());
            require(painted(output, masks, sample) == probe.opaque,
                    "Partial-edge contour is broken or leaves a dangling leg: " + context
                            + "/metal=" + family.metal + "/rotation=" + rotation
                            + "/" + sample + "/expectedOpaque=" + probe.opaque);
            if (probe.opaque) {
                junctionOpaqueSamples++;
            } else {
                junctionClearSamples++;
            }
        }
        junctionScenes++;
    }

    private static SceneOwner rotate(SceneOwner owner, int turns) {
        BlockPos pos = owner.pos;
        for (int i = 0; i < turns; i++) {
            pos = new BlockPos(-pos.getZ(), pos.getY(), pos.getX());
        }
        BlockState state = owner.state;
        if (state.contains(StairsBlock.FACING)) {
            state = state.with(StairsBlock.FACING, rotate(state.get(StairsBlock.FACING), turns));
        }
        return new SceneOwner(pos, state, owner.patches.stream().map(patch -> rotate(patch, turns)).toList());
    }

    private static Patch rotate(Patch patch, int turns) {
        Direction face = rotate(patch.face, turns);
        Point[] points = java.util.Arrays.stream(patch.surface().points)
                .map(point -> rotate(point, turns)).toArray(Point[]::new);
        double s0 = Double.POSITIVE_INFINITY, s1 = Double.NEGATIVE_INFINITY, t0 = s0, t1 = s1;
        for (Point point : points) {
            P p = project(face, point.x(), point.y(), point.z());
            s0 = Math.min(s0, p.s);
            s1 = Math.max(s1, p.s);
            t0 = Math.min(t0, p.t);
            t1 = Math.max(t1, p.t);
        }
        Point first = points[0];
        double plane = face.getAxis() == Direction.Axis.X ? first.x()
                : face.getAxis() == Direction.Axis.Y ? first.y() : first.z();
        return new Patch(face, plane, s0, s1, t0, t1);
    }

    private static Direction rotate(Direction face, int turns) {
        for (int i = 0; i < turns && face.getAxis() != Direction.Axis.Y; i++) {
            face = face.rotateYClockwise();
        }
        return face;
    }

    private static Point rotate(Point point, int turns) {
        for (int i = 0; i < turns; i++) {
            point = new Point(1 - point.z(), point.y(), point.x());
        }
        return point;
    }

    private record SceneOwner(BlockPos pos, BlockState state, List<Patch> patches) { }

    private record Probe(P point, boolean opaque) { }

    private static BufferedImage[] readMasks(String metal) throws Exception {
        BufferedImage[] images = new BufferedImage[47];
        Path root = Path.of(System.getProperty("erydon.trim.sourceRoot", "."));
        for (int tile = 0; tile < 47; tile++) {
            images[tile] = ImageIO.read(root.resolve(
                    "src/main/resources/assets/minecraft/textures/optifine/ctm/overlay/trim/"
                            + metal + "/" + tile + ".png").toFile());
            require(images[tile] != null && images[tile].getWidth() == 64 && images[tile].getHeight() == 64,
                    "Native Trim alpha mask unavailable or unexpected size: " + tile);
        }
        return images;
    }

    private static boolean painted(List<PaintQuad> quads, BufferedImage[] masks, P point) {
        for (PaintQuad quad : quads) {
            for (int i = 1; i + 1 < quad.vertices.size(); i++) {
                PaintVertex a = quad.vertices.get(0), b = quad.vertices.get(i), c = quad.vertices.get(i + 1);
                P ab = b.p.minus(a.p), ac = c.p.minus(a.p), ap = point.minus(a.p);
                double denominator = ab.cross(ac);
                if (Math.abs(denominator) < 1e-10) {
                    continue;
                }
                double v = ap.cross(ac) / denominator, w = ab.cross(ap) / denominator, u = 1 - v - w;
                if (u < -EPS || v < -EPS || w < -EPS) {
                    continue;
                }
                int x = Math.max(0, Math.min(63, (int) Math.floor((u * a.u + v * b.u + w * c.u) * 64))),
                        y = Math.max(0, Math.min(63, (int) Math.floor((u * a.v + v * b.v + w * c.v) * 64)));
                if ((masks[quad.tile].getRGB(x, y) >>> 24) > 127) {
                    return true;
                }
            }
        }
        return false;
    }

    /** Exclude the final coincident vertex used solely to restore Iris triangle UV bounds. */
    private static List<PaintVertex> visible(List<PaintVertex> vertices) {
        List<PaintVertex> result = new ArrayList<>();
        for (PaintVertex vertex : vertices) {
            if (result.stream().noneMatch(v -> v.p.minus(vertex.p).length() < EPS)) {
                result.add(vertex);
            }
        }
        return result;
    }

    private record P(double s, double t) {
        P minus(P p) {
            return new P(s - p.s, t - p.t);
        }

        double cross(P p) {
            return s * p.t - t * p.s;
        }

        double length() {
            return Math.hypot(s, t);
        }
    }

    private record PaintVertex(P p, double u, double v) { }

    private record PaintQuad(int tile, List<PaintVertex> vertices) { }

    private static P project(Direction face, double x, double y, double z) {
        return face.getAxis() == Direction.Axis.X ? new P(z, y)
                : face.getAxis() == Direction.Axis.Y ? new P(x, z) : new P(x, y);
    }

    private static double plane(Direction face) {
        return face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
    }

    private static Patch rect(Direction face, double s0, double s1, double t0, double t1) {
        return new Patch(face, plane(face), s0, s1, t0, t1);
    }

    private static Point point(Direction face, double plane, double s, double t) {
        return face.getAxis() == Direction.Axis.X ? new Point((float) plane, (float) t, (float) s)
                : face.getAxis() == Direction.Axis.Y ? new Point((float) s, (float) plane, (float) t)
                : new Point((float) s, (float) t, (float) plane);
    }

    private record Patch(Direction face, double plane, double s0, double s1, double t0, double t1) {
        Point point(double s, double t) {
            return SynapheiaTrimFaceThicknessLaunchChecks.point(face, plane, s, t);
        }

        Surface surface() {
            return new Surface(face, new Point[]{point(s0, t0), point(s1, t0), point(s1, t1), point(s0, t1)});
        }

        List<SpiralStairCtmGeometry.Vertex> vertices() {
            return java.util.Arrays.stream(surface().points).map(p -> new SpiralStairCtmGeometry.Vertex(
                    p.x(), p.y(), p.z(), -1, 0x00F000F0, false, 0, 0, 0)).toList();
        }
    }

    private record Family(String metal, Block stair, Block lower, Block upper, Block layer, Block cube) {
        SynapheiaManifest.Rule rule() {
            return new SynapheiaManifest.Rule(new Identifier("erydon", "trim_thickness_probe_" + metal),
                    "fixture", SynapheiaManifest.Method.OVERLAY_CTM,
                    IntStream.range(0, 47).mapToObj(i -> new Identifier("minecraft",
                            "optifine/ctm/overlay/trim/" + metal + "/" + i)).toList(),
                    Set.of(Direction.values()), Set.of(id(stair), id(lower), id(upper), id(layer), id(cube)),
                    Set.of(), SynapheiaManifest.OverlayShape.SOURCE,
                    SynapheiaManifest.OverlayConnection.RULE, true, 20);
        }
    }

    private static Family family(String metal) {
        String prefix = "glacium_trim_" + metal + "_";
        return new Family(metal, fixture(prefix + "stairs", "stairs"),
                fixture(prefix + "stairs_shallow_bottom", "lower"),
                fixture(prefix + "stairs_shallow_top", "upper"),
                fixture(prefix + "layer_multiface", "layer"), fixture(prefix + "block", "cube"));
    }

    private static Block fixture(String path, String form) {
        Identifier id = new Identifier("erydon", path);
        Block block = Registries.BLOCK.get(id);
        if (block != Blocks.AIR) {
            return block;
        }
        block = switch (form) {
            case "lower" -> new ShallowStairsBottomBlock(
                    Blocks.STONE.getDefaultState(), Block.Settings.copy(Blocks.STONE));
            case "upper" -> new ShallowStairsTopBlock(
                    Blocks.STONE.getDefaultState(), Block.Settings.copy(Blocks.STONE));
            case "layer" -> new LayerMultifaceBlock(Block.Settings.copy(Blocks.STONE));
            case "cube" -> new Block(Block.Settings.copy(Blocks.STONE));
            default -> new StairsBlock(Blocks.STONE.getDefaultState(), Block.Settings.copy(Blocks.STONE));
        };
        Registry.register(Registries.BLOCK, id, block);
        block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        return block;
    }

    private static BlockState state(Block block, Direction facing) {
        return block.getDefaultState().with(StairsBlock.FACING, facing).with(StairsBlock.HALF, BlockHalf.BOTTOM);
    }

    private static Identifier id(Block block) {
        return Registries.BLOCK.getId(block);
    }

    private static Object value(Object object, String name) throws Exception {
        Method method = object.getClass().getDeclaredMethod(name);
        method.setAccessible(true);
        return method.invoke(object);
    }
    private static final class Harness implements AutoCloseable {
        final Field current;
        final Object saved;
        final Constructor<?> capture, overlay;
        final Method emit, select;
        final SpriteContents contents;
        final List<Sprite> sprites;

        Harness() throws Exception {
            current = SynapheiaService.class.getDeclaredField("current");
            current.setAccessible(true);
            saved = current.get(null);
            Class<?> captured = Class.forName(SynapheiaRepeatBakedModel.class.getName() + "$CapturedQuad"),
                    source = Class.forName(SynapheiaRepeatBakedModel.class.getName() + "$SourceOverlay");
            capture = captured.getDeclaredConstructor(Direction.class, Direction.class, Direction.class,
                    RenderMaterial.class, int.class, int.class, List.class, SynapheiaManifest.Rule.class);
            capture.setAccessible(true);
            overlay = source.getDeclaredConstructor(captured, SynapheiaCellGeometry.Cell.class,
                    SynapheiaManifest.Rule.class, int.class);
            overlay.setAccessible(true);
            emit = SynapheiaRepeatBakedModel.class.getDeclaredMethod("emitSourceOverlay", QuadEmitter.class,
                    SynapheiaNeighbourCache.class, Map.class, BlockState.class, BlockPos.class, source);
            emit.setAccessible(true);
            select = SynapheiaRepeatBakedModel.class.getDeclaredMethod("selectOverlay", SynapheiaNeighbourCache.class,
                    Map.class, BlockState.class, Direction.class, SynapheiaManifest.Rule.class, List.class);
            select.setAccessible(true);
            contents = new SpriteContents(new Identifier("erydon", "trim_thickness_probe"),
                    new SpriteDimensions(16, 16), new NativeImage(16, 16, false), AnimationResourceMetadata.EMPTY);
            sprites = IntStream.range(0, 47).mapToObj(i -> (Sprite) new ProbeSprite(contents, i)).toList();
        }

        SynapheiaRepeatBakedModel renderer(BlockState state, SynapheiaManifest.Rule rule) throws Exception {
            Identifier id = Registries.BLOCK.getId(state.getBlock());
            var plan = SynapheiaBlockPlan.compile(id, List.of(rule));
            var handles = new ReloadSpriteHandles.Builder<SynapheiaManifest.Rule, List<Sprite>>()
                    .bind(rule, rule.tiles(), () -> sprites).build();
            var snapshot = new SynapheiaService.Snapshot(SynapheiaService.current().generation(),
                    Map.of(id, List.of(rule)), Map.of(id, plan), 0, 1, "fixture", handles);
            current.set(null, snapshot);
            BakedModel model = (BakedModel) Proxy.newProxyInstance(BakedModel.class.getClassLoader(),
                    new Class<?>[]{BakedModel.class}, (proxy, method, args) -> {
                        if (method.getName().equals("getParticleSprite")) {
                            return sprites.get(0);
                        }
                        throw new AssertionError("Unexpected baked-model call " + method);
                    });
            return new SynapheiaRepeatBakedModel(model, new ModelIdentifier(id, ""), plan, snapshot);
        }

        Object source(Patch patch, SynapheiaManifest.Rule rule) throws Exception {
            Object captured = capture.newInstance(patch.face, patch.face, null, null, -1, 853, patch.vertices(), null);
            var cell = new SynapheiaCellGeometry.Cell((int) Math.floor((patch.s0 + patch.s1) / 2),
                    (int) Math.floor((patch.t0 + patch.t1) / 2));
            return overlay.newInstance(captured, cell, rule, -1);
        }

        @Override
        public void close() throws Exception {
            current.set(null, saved);
            contents.close();
        }
    }

    private static final class ProbeSprite extends Sprite {
        ProbeSprite(SpriteContents contents, int index) {
            super(new Identifier("erydon", "trim_thickness_probe_atlas"), contents, 16 * 47, 16, index * 16, 0);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
