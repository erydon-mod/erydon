package com.oliver.erydon.client.model;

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
import java.util.ArrayList;
import java.util.Arrays;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;

/** Native-alpha proof of complete shallow tread frames and standard tread/riser rails. */
final class SynapheiaTrimFoldLaunchChecks {
    private static final double EPS = .00001;
    private static final double STRIPE = 7.5 / 64;
    private static final double NEAR_HINGE = .02;
    private static final Map<BufferedImage[], BufferedImage[]> FLAT_MASKS = new java.util.IdentityHashMap<>();
    private static int standardScenes;
    private static int shallowScenes;
    private static int junctionScenes;
    private static int sourceCalls;
    private static int bareQuarterRisers;
    private static int opaqueSamples;
    private static int clearSamples;
    private static int coincidentStripeVChecks;
    private static int rasterSamples;
    private static int shallowRunScenes;
    private static int shallowGapScenes;
    private static int runBareRisers;

    private SynapheiaTrimFoldLaunchChecks() { }

    static void run() throws Exception {
        if (RendererAccess.INSTANCE.getRenderer() == null) {
            RendererAccess.INSTANCE.registerRenderer(IndigoRenderer.INSTANCE);
        }
        try (Harness harness = new Harness()) {
            for (String metal : List.of("bronze", "silver")) {
                Family family = family(metal);
                BufferedImage[] masks = readMasks(metal);
                for (int rotation = 0; rotation < 4; rotation++) {
                    for (int width : new int[]{1, 2}) {
                        standardFold(harness, family, masks, rotation, width, false);
                        standardFold(harness, family, masks, rotation, width, true);
                        shallowTreads(harness, family, masks, rotation, width, false);
                        shallowTreads(harness, family, masks, rotation, width, true);
                    }
                    stairCubeTop(harness, family, masks, rotation);
                    shallowFlightRun(harness, family, masks, rotation, false);
                    shallowFlightRun(harness, family, masks, rotation, true);
                }
            }
        }
        require(standardScenes == 32 && shallowScenes == 32 && junctionScenes == 8
                        && shallowRunScenes == 8 && shallowGapScenes == 8 && runBareRisers == 144
                        && bareQuarterRisers == 48 + runBareRisers && sourceCalls > 0
                        && opaqueSamples > 0 && clearSamples > 0
                        && coincidentStripeVChecks > 0 && rasterSamples > 0,
                "Incomplete tread/riser fold matrix");
        System.out.println("ERYDON_TRIM_FOLDS_OK standard_scenes=" + standardScenes
                + " shallow_scenes=" + shallowScenes + " stair_cube_top_scenes=" + junctionScenes
                + " source_calls=" + sourceCalls + " bare_quarter_risers=" + bareQuarterRisers
                + " opaque_native_samples=" + opaqueSamples + " clear_native_samples=" + clearSamples
                + " coincident_stripe_v_checks=" + coincidentStripeVChecks + " raster_samples=" + rasterSamples
                + " six_tread_run_scenes=" + shallowRunScenes + " interrupted_run_scenes=" + shallowGapScenes
                + " (both metals, four facings; standard halves; isolated/two-wide; native-alpha hinge rails)");
    }

    private static void standardFold(Harness harness, Family family, BufferedImage[] masks,
                                     int rotation, int width, boolean inverted) throws Exception {
        BlockState state = family.stair.getDefaultState().with(StairsBlock.FACING, Direction.NORTH)
                .with(StairsBlock.HALF, inverted ? BlockHalf.TOP : BlockHalf.BOTTOM);
        List<Patch> patches = List.of(
                new Patch(Direction.UP, 1, 0, 1, 0, .5, false),
                new Patch(Direction.SOUTH, .5, 0, 1, .5, 1, false),
                new Patch(Direction.UP, .5, 0, 1, .5, 1, false));
        List<Owner> scene = row(state, inverted ? patches.stream().map(Patch::mirrorY).toList() : patches, width);
        List<Probe> probes = new ArrayList<>();
        for (double x : new double[]{STRIPE, width - STRIPE}) {
            probes.add(opaque(Direction.UP, 1, x, .5 - NEAR_HINGE));
            probes.add(opaque(Direction.SOUTH, .5, x, 1 - NEAR_HINGE));
            probes.add(opaque(Direction.SOUTH, .5, x, .5 + NEAR_HINGE));
            probes.add(opaque(Direction.UP, .5, x, .5 + NEAR_HINGE));
        }
        double centre = width / 2.0;
        probes.add(clear(Direction.UP, 1, centre, .5 - STRIPE));
        probes.add(clear(Direction.SOUTH, .5, centre, 1 - STRIPE));
        probes.add(clear(Direction.SOUTH, .5, centre, .5 + STRIPE));
        probes.add(clear(Direction.UP, .5, centre, .5 + STRIPE));
        if (width == 2) {
            for (double x : new double[]{1 - STRIPE, 1 + STRIPE}) {
                probes.add(clear(Direction.UP, 1, x, .25));
                probes.add(clear(Direction.UP, .5, x, .75));
                probes.add(clear(Direction.SOUTH, .5, x, .75));
            }
        }
        if (inverted) {
            probes = probes.stream().map(Probe::mirrorY).toList();
        }
        checkScene(harness, family, masks, scene, probes, rotation,
                "standard/width=" + width + "/inverted=" + inverted);
        standardScenes++;
    }

    private static void shallowTreads(Harness harness, Family family, BufferedImage[] masks,
                                      int rotation, int width, boolean upper) throws Exception {
        BlockState state = (upper ? family.upper : family.lower).getDefaultState()
                .with(StairsBlock.FACING, Direction.NORTH).with(StairsBlock.HALF, BlockHalf.BOTTOM);
        double low = upper ? .75 : .25;
        double high = upper ? 1 : .5;
        List<Patch> patches = List.of(
                new Patch(Direction.UP, high, 0, 1, 0, .5, false),
                new Patch(Direction.SOUTH, .5, 0, 1, low, high, true),
                new Patch(Direction.UP, low, 0, 1, .5, 1, false));
        List<Probe> probes = new ArrayList<>();
        // Each tread closes against its bare quarter-riser, while equal-height width joins stay open.
        for (double x : new double[]{width * .25, width * .5, width * .75}) {
            probes.add(opaque(Direction.UP, high, x, .5 - STRIPE));
            probes.add(opaque(Direction.UP, low, x, .5 + STRIPE));
            probes.add(opaque(Direction.UP, high, x, STRIPE));
            probes.add(opaque(Direction.UP, low, x, 1 - STRIPE));
        }
        for (double x : new double[]{STRIPE, width - STRIPE}) {
            probes.add(opaque(Direction.UP, high, x, .25));
            probes.add(opaque(Direction.UP, low, x, .75));
        }
        if (width == 2) {
            for (double x : new double[]{1 - STRIPE, 1 + STRIPE}) {
                probes.add(clear(Direction.UP, high, x, .25));
                probes.add(clear(Direction.UP, low, x, .75));
            }
        }
        checkScene(harness, family, masks, row(state, patches, width), probes, rotation,
                "shallow/width=" + width + "/upper=" + upper);
        shallowScenes++;
    }

    /** Every FL6 tread has its own two-wide frame, including the faces beside a real gap. */
    private static void shallowFlightRun(Harness harness, Family family, BufferedImage[] masks,
                                         int rotation, boolean gap) throws Exception {
        BlockState lower = family.lower.getDefaultState().with(StairsBlock.FACING, Direction.NORTH)
                .with(StairsBlock.HALF, BlockHalf.BOTTOM);
        BlockState upper = family.upper.getDefaultState().with(StairsBlock.FACING, Direction.NORTH)
                .with(StairsBlock.HALF, BlockHalf.BOTTOM);
        int farY = gap ? 2 : 1;
        List<Owner> scene = new ArrayList<>();
        for (int x = 0; x < 2; x++) {
            scene.add(new Owner(new BlockPos(x, 0, 0), lower, List.of(
                    new Patch(Direction.UP, .25, 0, 1, .5, 1, false),
                    new Patch(Direction.UP, .5, 0, 1, 0, .5, false),
                    new Patch(Direction.SOUTH, .5, 0, 1, .25, .5, true))));
            scene.add(new Owner(new BlockPos(x, 0, -1), upper, List.of(
                    new Patch(Direction.UP, .75, 0, 1, .5, 1, false),
                    new Patch(Direction.UP, 1, 0, 1, 0, .5, false),
                    new Patch(Direction.SOUTH, .5, 0, 1, .75, 1, true),
                    new Patch(Direction.SOUTH, 1, 0, 1, .5, .75, true))));
            List<Patch> farPatches = new ArrayList<>(List.of(
                    new Patch(Direction.UP, .25, 0, 1, .5, 1, false),
                    new Patch(Direction.UP, .5, 0, 1, 0, .5, false),
                    new Patch(Direction.SOUTH, .5, 0, 1, .25, .5, true)));
            if (!gap) {
                farPatches.add(new Patch(Direction.SOUTH, 1, 0, 1, 0, .25, true));
            }
            scene.add(new Owner(new BlockPos(x, farY, -2), lower, farPatches));
        }
        // Middle rear ends at Y1; a far lower owner at Y2 begins at Y1.75, a genuine .75 gap.
        List<TreadBand> bands = List.of(
                new TreadBand(.25, .5, 1), new TreadBand(.5, 0, .5),
                new TreadBand(.75, -.5, 0), new TreadBand(1, -1, -.5),
                new TreadBand(farY + .25, -1.5, -1), new TreadBand(farY + .5, -2, -1.5));
        List<Probe> probes = new ArrayList<>();
        for (TreadBand band : bands) {
            for (double x : new double[]{.5, 1, 1.5}) {
                probes.add(opaque(Direction.UP, band.height, x, band.z1 - STRIPE));
                probes.add(opaque(Direction.UP, band.height, x, band.z0 + STRIPE));
            }
            for (double x : new double[]{STRIPE, 2 - STRIPE}) {
                probes.add(opaque(Direction.UP, band.height, x, (band.z0 + band.z1) / 2));
            }
            for (double x : new double[]{1 - STRIPE, 1 + STRIPE}) {
                probes.add(clear(Direction.UP, band.height, x, (band.z0 + band.z1) / 2));
            }
        }
        int previousBare = bareQuarterRisers;
        checkScene(harness, family, masks, scene, probes, rotation,
                gap ? "FL6/individual tread frames across a real gap" : "FL6/six individual two-wide tread frames");
        runBareRisers += bareQuarterRisers - previousBare;
        if (gap) {
            shallowGapScenes++;
        } else {
            shallowRunScenes++;
        }
    }

    private record TreadBand(double height, double z0, double z1) { }

    /** ST2 joins its coplanar top while each perpendicular visible face keeps its own inset frame. */
    private static void stairCubeTop(Harness harness, Family family, BufferedImage[] masks,
                                     int rotation) throws Exception {
        BlockState stair = family.stair.getDefaultState().with(StairsBlock.FACING, Direction.NORTH)
                .with(StairsBlock.HALF, BlockHalf.BOTTOM);
        List<Owner> scene = List.of(
                new Owner(BlockPos.ORIGIN, stair, List.of(
                        new Patch(Direction.UP, 1, 0, 1, 0, .5, false),
                        new Patch(Direction.SOUTH, .5, 0, 1, .5, 1, false),
                        new Patch(Direction.UP, .5, 0, 1, .5, 1, false))),
                new Owner(new BlockPos(1, 0, 0), family.cube.getDefaultState(), List.of(
                        new Patch(Direction.UP, 1, 0, 1, 0, 1, false),
                        new Patch(Direction.WEST, 0, .5, 1, .5, 1, false))));
        List<Probe> probes = List.of(
                clear(Direction.UP, 1, 1 - STRIPE, .25),
                clear(Direction.UP, 1, 1 + STRIPE, .25),
                opaque(Direction.SOUTH, .5, 1 - STRIPE, .75),
                opaque(Direction.WEST, 1, .5 + STRIPE, .75),
                opaque(Direction.SOUTH, .5, STRIPE, .75),
                opaque(Direction.WEST, 1, 1 - STRIPE, .75),
                opaque(Direction.UP, .5, .25, 1 - STRIPE),
                opaque(Direction.UP, .5, .5, 1 - STRIPE),
                opaque(Direction.UP, .5, .75, 1 - STRIPE),
                opaque(Direction.UP, .5, 1 - STRIPE, .5 + STRIPE),
                opaque(Direction.SOUTH, .5, 1 - STRIPE, .5 + STRIPE),
                opaque(Direction.WEST, 1, .5 + STRIPE, .5 + STRIPE));
        checkScene(harness, family, masks, scene, probes, rotation,
                "ST2/shared coplanar top and closed perpendicular faces");
        junctionScenes++;
    }

    private static List<Owner> row(BlockState state, List<Patch> patches, int width) {
        List<Owner> owners = new ArrayList<>();
        for (int x = 0; x < width; x++) {
            owners.add(new Owner(new BlockPos(x, 0, 0), state, patches));
        }
        return owners;
    }

    private static void checkScene(Harness harness, Family family, BufferedImage[] masks,
                                    List<Owner> original, List<Probe> probes, int rotation,
                                    String context) throws Exception {
        List<Owner> scene = original.stream().map(owner -> owner.rotate(rotation)).toList();
        List<PaintQuad> output = new ArrayList<>();
        BufferedImage[] flatMasks = flatDiagnosticMasks(masks);
        var rule = family.rule();
        for (Owner owner : scene) {
            var renderer = harness.renderer(owner.state, rule);
            var cache = new SynapheiaNeighbourCache(pos -> scene.stream().filter(o -> o.pos.equals(pos))
                    .findFirst().map(o -> o.state).orElse(Blocks.AIR.getDefaultState()), owner.pos);
            Map<Object, Object> selected = new LinkedHashMap<>();
            for (Patch patch : owner.patches) {
                var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
                harness.emit.invoke(renderer, builder.getEmitter(), cache, selected,
                        owner.state, owner.pos, harness.source(patch, rule));
                List<PaintQuad> sourceOutput = new ArrayList<>();
                builder.build().forEach(quad -> {
                    double meanU = 0;
                    for (int vertex = 0; vertex < 4; vertex++) {
                        meanU += quad.u(vertex) / 4;
                    }
                    int tile = (int) Math.floor(meanU * 47);
                    require(tile >= 0 && tile < 47, "Fold emitted an invalid native sprite: " + context);
                    List<PaintVertex> vertices = new ArrayList<>();
                    for (int vertex = 0; vertex < 4; vertex++) {
                        P local = project(patch.face, quad.x(vertex), quad.y(vertex), quad.z(vertex));
                        require(local.s >= patch.s0 - EPS * 4 && local.s <= patch.s1 + EPS * 4
                                        && local.t >= patch.t0 - EPS * 4 && local.t <= patch.t1 + EPS * 4,
                                "Fold trim left its actual native source patch: " + context);
                        require(quad.tag() == 877 && quad.lightmap(vertex) == 0x00F000F0,
                                "Fold trim lost its source tag/lightmap");
                        P world = project(patch.face, quad.x(vertex) + owner.pos.getX(),
                                quad.y(vertex) + owner.pos.getY(), quad.z(vertex) + owner.pos.getZ());
                        vertices.add(new PaintVertex(world, quad.u(vertex) * 47 - tile, quad.v(vertex)));
                    }
                    double plane = patch.plane + coordinate(owner.pos, patch.face.getAxis());
                    if (tile == 14) {
                        for (int first = 0; first < 4; first++) {
                            for (int second = first + 1; second < 4; second++) {
                                PaintVertex a = vertices.get(first), b = vertices.get(second);
                                if (a.point.minus(b.point).length() < EPS) {
                                    require(Math.abs(a.v - b.v) <= .000001,
                                            "A coincident stripe corner changes V under the alternate quad diagonal: "
                                                    + context + "/rotation=" + rotation + "/vertices="
                                                    + first + "," + second + "/v=" + a.v + "," + b.v);
                                    coincidentStripeVChecks++;
                                }
                            }
                        }
                    }
                    sourceOutput.add(new PaintQuad(patch.face, plane, tile, List.copyOf(vertices)));
                });
                if (patch.bare) {
                    require(sourceOutput.isEmpty(), "A shallow quarter-riser regained an overlay/PBR mesh: "
                            + context + "/rotation=" + rotation + "/" + owner.pos);
                    bareQuarterRisers++;
                } else {
                    require(!sourceOutput.isEmpty(), "An exposed tread/half-height riser emitted no trim: "
                            + context + "/rotation=" + rotation + "/" + patch.face);
                    output.addAll(sourceOutput);
                }
                sourceCalls++;
            }
        }
        for (Probe originalProbe : probes) {
            Probe probe = originalProbe.rotate(rotation);
            for (boolean alternate : new boolean[]{false, true}) {
                for (boolean flat : new boolean[]{false, true}) {
                    require(painted(output, flat ? flatMasks : masks, probe, alternate) == probe.opaque,
                            "Fold rails stop short, leave a crease bar, or miss an exposed tread edge: " + context
                                    + "/metal=" + family.metal + "/rotation=" + rotation
                                    + "/alternateDiagonal=" + alternate + "/flatDiagnostic=" + flat + "/" + probe);
                    rasterSamples++;
                }
            }
            if (probe.opaque) {
                opaqueSamples++;
            } else {
                clearSamples++;
            }
        }
    }

    private static BufferedImage[] readMasks(String metal) throws Exception {
        BufferedImage[] masks = new BufferedImage[47];
        Path root = Path.of(System.getProperty("erydon.trim.sourceRoot", "."));
        for (int tile = 0; tile < masks.length; tile++) {
            masks[tile] = ImageIO.read(root.resolve(
                    "src/main/resources/assets/minecraft/textures/optifine/ctm/overlay/trim/"
                            + metal + "/" + tile + ".png").toFile());
            require(masks[tile] != null && masks[tile].getWidth() == 64 && masks[tile].getHeight() == 64,
                    "Native Trim alpha mask unavailable: " + metal + "/" + tile);
        }
        return masks;
    }

    /** The course's flat diagnostic pack widens native alpha with the same 5x5 maximum filter. */
    private static BufferedImage[] flatDiagnosticMasks(BufferedImage[] nativeMasks) {
        BufferedImage[] cached = FLAT_MASKS.get(nativeMasks);
        if (cached != null) {
            return cached;
        }
        BufferedImage[] result = new BufferedImage[nativeMasks.length];
        for (int tile = 0; tile < nativeMasks.length; tile++) {
            BufferedImage source = nativeMasks[tile];
            BufferedImage flat = new BufferedImage(64, 64, BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 64; y++) {
                for (int x = 0; x < 64; x++) {
                    int alpha = 0;
                    for (int dy = -2; dy <= 2; dy++) {
                        for (int dx = -2; dx <= 2; dx++) {
                            int sampleX = Math.max(0, Math.min(63, x + dx));
                            int sampleY = Math.max(0, Math.min(63, y + dy));
                            alpha = Math.max(alpha, source.getRGB(sampleX, sampleY) >>> 24);
                        }
                    }
                    flat.setRGB(x, y, alpha << 24 | 0xFFFFFF);
                }
            }
            result[tile] = flat;
        }
        FLAT_MASKS.put(nativeMasks, result);
        return result;
    }

    private static boolean painted(List<PaintQuad> quads, BufferedImage[] masks, Probe probe, boolean alternate) {
        int[][] triangles = alternate ? new int[][]{{0, 1, 3}, {1, 2, 3}}
                : new int[][]{{0, 1, 2}, {0, 2, 3}};
        for (PaintQuad quad : quads) {
            if (quad.face != probe.face || Math.abs(quad.plane - probe.plane) > EPS) {
                continue;
            }
            for (int[] triangle : triangles) {
                PaintVertex a = quad.vertices.get(triangle[0]), b = quad.vertices.get(triangle[1]),
                        c = quad.vertices.get(triangle[2]);
                P ab = b.point.minus(a.point), ac = c.point.minus(a.point), ap = probe.point.minus(a.point);
                double denominator = ab.cross(ac);
                if (Math.abs(denominator) < 1e-10) {
                    continue;
                }
                double v = ap.cross(ac) / denominator, w = ab.cross(ap) / denominator, u = 1 - v - w;
                if (u < -EPS || v < -EPS || w < -EPS) {
                    continue;
                }
                int x = Math.max(0, Math.min(63, (int) Math.floor((u * a.u + v * b.u + w * c.u) * 64)));
                int y = Math.max(0, Math.min(63, (int) Math.floor((u * a.v + v * b.v + w * c.v) * 64)));
                if ((masks[quad.tile].getRGB(x, y) >>> 24) > 127) {
                    return true;
                }
            }
        }
        return false;
    }

    private static Probe opaque(Direction face, double plane, double s, double t) {
        return new Probe(face, plane, new P(s, t), true);
    }

    private static Probe clear(Direction face, double plane, double s, double t) {
        return new Probe(face, plane, new P(s, t), false);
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

    private static P project(Direction face, double x, double y, double z) {
        return face.getAxis() == Direction.Axis.X ? new P(z, y)
                : face.getAxis() == Direction.Axis.Y ? new P(x, z) : new P(x, y);
    }

    private static Point point(Direction face, double plane, double s, double t) {
        return face.getAxis() == Direction.Axis.X ? new Point((float) plane, (float) t, (float) s)
                : face.getAxis() == Direction.Axis.Y ? new Point((float) s, (float) plane, (float) t)
                : new Point((float) s, (float) t, (float) plane);
    }

    private static double coordinate(Point point, Direction.Axis axis) {
        return axis == Direction.Axis.X ? point.x() : axis == Direction.Axis.Y ? point.y() : point.z();
    }

    private static double coordinate(BlockPos pos, Direction.Axis axis) {
        return axis == Direction.Axis.X ? pos.getX() : axis == Direction.Axis.Y ? pos.getY() : pos.getZ();
    }

    private static Direction mirrorY(Direction face) {
        return face == Direction.UP ? Direction.DOWN : face == Direction.DOWN ? Direction.UP : face;
    }

    private record P(double s, double t) {
        P minus(P p) { return new P(s - p.s, t - p.t); }
        double cross(P p) { return s * p.t - t * p.s; }
        double length() { return Math.hypot(s, t); }
    }

    private record PaintVertex(P point, double u, double v) { }

    private record PaintQuad(Direction face, double plane, int tile, List<PaintVertex> vertices) { }

    private record Probe(Direction face, double plane, P point, boolean opaque) {
        Probe rotate(int turns) {
            Direction rotatedFace = SynapheiaTrimFoldLaunchChecks.rotate(face, turns);
            Point rotatedPoint = SynapheiaTrimFoldLaunchChecks.rotate(
                    SynapheiaTrimFoldLaunchChecks.point(face, plane, point.s, point.t), turns);
            return new Probe(rotatedFace, coordinate(rotatedPoint, rotatedFace.getAxis()),
                    project(rotatedFace, rotatedPoint.x(), rotatedPoint.y(), rotatedPoint.z()), opaque);
        }

        Probe mirrorY() {
            return face.getAxis() == Direction.Axis.Y
                    ? new Probe(SynapheiaTrimFoldLaunchChecks.mirrorY(face), 1 - plane, point, opaque)
                    : new Probe(face, plane, new P(point.s, 1 - point.t), opaque);
        }
    }

    private record Patch(Direction face, double plane, double s0, double s1, double t0, double t1, boolean bare) {
        Point[] points() {
            return new Point[]{point(face, plane, s0, t0), point(face, plane, s1, t0),
                    point(face, plane, s1, t1), point(face, plane, s0, t1)};
        }

        List<SpiralStairCtmGeometry.Vertex> vertices() {
            return Arrays.stream(points()).map(p -> new SpiralStairCtmGeometry.Vertex(
                    p.x(), p.y(), p.z(), -1, 0x00F000F0, false, 0, 0, 0)).toList();
        }

        Patch rotate(int turns) {
            Direction rotatedFace = SynapheiaTrimFoldLaunchChecks.rotate(face, turns);
            Point[] rotated = Arrays.stream(points())
                    .map(p -> SynapheiaTrimFoldLaunchChecks.rotate(p, turns)).toArray(Point[]::new);
            double minS = Double.POSITIVE_INFINITY, maxS = Double.NEGATIVE_INFINITY;
            double minT = Double.POSITIVE_INFINITY, maxT = Double.NEGATIVE_INFINITY;
            for (Point vertex : rotated) {
                P p = project(rotatedFace, vertex.x(), vertex.y(), vertex.z());
                minS = Math.min(minS, p.s);
                maxS = Math.max(maxS, p.s);
                minT = Math.min(minT, p.t);
                maxT = Math.max(maxT, p.t);
            }
            return new Patch(rotatedFace, coordinate(rotated[0], rotatedFace.getAxis()),
                    minS, maxS, minT, maxT, bare);
        }

        Patch mirrorY() {
            return face.getAxis() == Direction.Axis.Y
                    ? new Patch(SynapheiaTrimFoldLaunchChecks.mirrorY(face), 1 - plane, s0, s1, t0, t1, bare)
                    : new Patch(face, plane, s0, s1, 1 - t1, 1 - t0, bare);
        }
    }

    private record Owner(BlockPos pos, BlockState state, List<Patch> patches) {
        Owner rotate(int turns) {
            BlockPos rotated = pos;
            for (int i = 0; i < turns; i++) {
                rotated = new BlockPos(-rotated.getZ(), rotated.getY(), rotated.getX());
            }
            BlockState rotatedState = state;
            if (state.contains(StairsBlock.FACING)) {
                rotatedState = state.with(StairsBlock.FACING,
                        SynapheiaTrimFoldLaunchChecks.rotate(state.get(StairsBlock.FACING), turns));
            }
            return new Owner(rotated, rotatedState, patches.stream().map(p -> p.rotate(turns)).toList());
        }
    }

    private record Family(String metal, Block stair, Block lower, Block upper, Block cube) {
        SynapheiaManifest.Rule rule() {
            return new SynapheiaManifest.Rule(new Identifier("erydon", "trim_fold_probe_" + metal),
                    "fixture", SynapheiaManifest.Method.OVERLAY_CTM,
                    IntStream.range(0, 47).mapToObj(i -> new Identifier("minecraft",
                            "optifine/ctm/overlay/trim/" + metal + "/" + i)).toList(),
                    Set.of(Direction.values()), Set.of(id(stair), id(lower), id(upper), id(cube)), Set.of(),
                    SynapheiaManifest.OverlayShape.SOURCE, SynapheiaManifest.OverlayConnection.RULE, true, 20);
        }
    }

    private static Family family(String metal) {
        String prefix = "glacium_trim_" + metal + "_";
        return new Family(metal, fixture(prefix + "stairs", "stairs"),
                fixture(prefix + "stairs_shallow_bottom", "lower"),
                fixture(prefix + "stairs_shallow_top", "upper"), fixture(prefix + "block", "cube"));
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
            case "cube" -> new Block(Block.Settings.copy(Blocks.STONE));
            default -> new StairsBlock(Blocks.STONE.getDefaultState(), Block.Settings.copy(Blocks.STONE));
        };
        Registry.register(Registries.BLOCK, id, block);
        block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        return block;
    }

    private static Identifier id(Block block) {
        return Registries.BLOCK.getId(block);
    }

    private static final class Harness implements AutoCloseable {
        final Field current;
        final Object saved;
        final Constructor<?> capture, overlay;
        final Method emit;
        final SpriteContents contents;
        final List<Sprite> sprites;

        Harness() throws Exception {
            current = SynapheiaService.class.getDeclaredField("current");
            current.setAccessible(true);
            saved = current.get(null);
            Class<?> captured = Class.forName(SynapheiaRepeatBakedModel.class.getName() + "$CapturedQuad");
            Class<?> source = Class.forName(SynapheiaRepeatBakedModel.class.getName() + "$SourceOverlay");
            capture = captured.getDeclaredConstructor(Direction.class, Direction.class, Direction.class,
                    RenderMaterial.class, int.class, int.class, List.class, SynapheiaManifest.Rule.class);
            capture.setAccessible(true);
            overlay = source.getDeclaredConstructor(captured, SynapheiaCellGeometry.Cell.class,
                    SynapheiaManifest.Rule.class, int.class);
            overlay.setAccessible(true);
            emit = SynapheiaRepeatBakedModel.class.getDeclaredMethod("emitSourceOverlay", QuadEmitter.class,
                    SynapheiaNeighbourCache.class, Map.class, BlockState.class, BlockPos.class, source);
            emit.setAccessible(true);
            contents = new SpriteContents(new Identifier("erydon", "trim_fold_probe"),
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
                        throw new AssertionError("Unexpected fold fixture model call " + method);
                    });
            return new SynapheiaRepeatBakedModel(model, new ModelIdentifier(id, ""), plan, snapshot);
        }

        Object source(Patch patch, SynapheiaManifest.Rule rule) throws Exception {
            Object captured = capture.newInstance(patch.face, patch.face, null, null, -1, 877, patch.vertices(), null);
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
            super(new Identifier("erydon", "trim_fold_probe_atlas"), contents, 16 * 47, 16, index * 16, 0);
        }
    }

    private static void require(boolean condition, String message) {
        if (!condition) {
            throw new AssertionError(message);
        }
    }
}
