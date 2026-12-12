package com.oliver.erydon.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.oliver.erydon.block.ShallowStairsBottomBlock;
import com.oliver.erydon.block.ShallowStairsTopBlock;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.StairsBlock;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;
import java.util.TreeSet;
import java.util.stream.IntStream;

import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;

/** Source-only Fabric probe. The independent Python oracle reads live authored JSON. */
public final class SynapheiaTrimConnectivityLaunchChecks implements PreLaunchEntrypoint {
    private static final float EPS = .0004F;
    private static int scenes;
    private static int fragments;
    private static int surfaceSamples;
    private static int sourceScenes;

    @Override public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            run();
            SynapheiaCubeConnectionsLaunchChecks.run();
            SynapheiaMixedTrimLaunchChecks.run();
            SynapheiaInlayRiserLaunchChecks.run();
            SynapheiaFullStairFaceLaunchChecks.run();
            SynapheiaTrimHingeLaunchChecks.run();
            SynapheiaTrimFaceThicknessLaunchChecks.run();
            SynapheiaTrimFoldLaunchChecks.run();
            SynapheiaInlayShallowJoinLaunchChecks.run();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    static void run() throws Exception {
        JsonArray fixtures = JsonParser.parseString(Files.readString(
                Path.of(System.getProperty("erydon.trim.geometry")))).getAsJsonArray();
        Block[] blocks = {
                fixture("stairs", new StairsBlock(Blocks.STONE.getDefaultState(), Block.Settings.copy(Blocks.STONE))),
                fixture("stairs_shallow_bottom", new ShallowStairsBottomBlock(Blocks.STONE.getDefaultState(), Block.Settings.copy(Blocks.STONE))),
                fixture("stairs_shallow_top", new ShallowStairsTopBlock(Blocks.STONE.getDefaultState(), Block.Settings.copy(Blocks.STONE)))
        };
        BlockState cube = Blocks.STONE.getDefaultState();
        BlockState shallow = blocks[1].getDefaultState();
        var gapCache = new SynapheiaNeighbourCache(pos -> pos.equals(BlockPos.ORIGIN) ? cube
                : pos.equals(BlockPos.ORIGIN.down()) ? shallow : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
        int gap = SynapheiaRepeatBakedModel.connectionMask(gapCache, cube, Direction.NORTH,
                rule(Registries.BLOCK.getId(blocks[1])));
        require(gap == 0, "Trim connected across the air gap above a shallow stair: expected=0 actual=" + gap);
        int states = 0;
        for (var entry : fixtures) {
            JsonObject fixture = entry.getAsJsonObject();
            String form = fixture.get("form").getAsString();
            Block block = blocks[form.equals("stairs") ? 0 : form.endsWith("bottom") ? 1 : 2];
            BlockState stair = block.getDefaultState();
            for (var property : fixture.getAsJsonObject("properties").entrySet())
                stair = with(stair, property.getKey(), property.getValue().getAsString());
            List<double[]> boxes = new ArrayList<>();
            for (var box : fixture.getAsJsonArray("boxes")) {
                double[] values = new double[6];
                for (int i = 0; i < 6; i++) values[i] = box.getAsJsonArray().get(i).getAsDouble();
                boxes.add(values);
            }
            String context = form + "/" + fixture.get("state").getAsString();
            require(SynapheiaMultifaceConnections.supports(stair), "Trim stair has no physical geometry: " + context);
            if (form.equals("stairs")) geometry(stair, boxes, context);
            else shallowGeometry(stair, boxes, context);
            var surfaces = SynapheiaMultifaceConnections.surfaces(stair);
            require(surfaces == SynapheiaMultifaceConnections.surfaces(stair.with(StairsBlock.WATERLOGGED, true)),
                    "Waterlogging duplicates geometry: " + context);
            var rule = rule(Registries.BLOCK.getId(block));
            for (Direction face : Direction.values()) for (int i = 0; i < 4; i++) {
                var offset = SynapheiaRepeatBakedModel.tangentOffset(face, i);
                scene(cube, stair, boxes, face, offset, i, false, rule, context);
                scene(cube, stair, boxes, face, offset, i, true, rule, context);
            }
            if (form.equals("stairs")) stairSource(stair, boxes, rule, context);
            else shallowSource(stair, rule, context);
            states++;
        }
        require(states == 80, "Authored stair fixture matrix incomplete: " + states);
        require(!SynapheiaMultifaceConnections.supports(Blocks.STONE_STAIRS.getDefaultState()),
                "Foreign/untrimmed stairs entered the Trim adapter");
        require(!SynapheiaMultifaceConnections.supports(Blocks.STONE_SLAB.getDefaultState()),
                "Unregistered Trim slabs entered the adapter");
        System.out.println("ERYDON_TRIM_CONNECTIVITY_OK states=" + states + " scenes=" + scenes
                + " fragments=" + fragments + " authored_surface_samples=" + surfaceSamples
                + " stair_source_scenes=" + sourceScenes
                + " (six faces, four neighbours, partial joins and partial seam occlusion)");
    }

    private static void stairSource(BlockState stair, List<double[]> boxes, SynapheiaManifest.Rule rule, String context) {
        for (double[] box : boxes) for (Direction face : Direction.values()) {
            int normal = face.getAxis().ordinal(), a = (normal + 1) % 3, b = (normal + 2) % 3;
            double plane = box[normal + (component(face) > 0 ? 3 : 0)];
            List<SpiralStairCtmGeometry.Vertex> source = new ArrayList<>();
            for (int corner = 0; corner < 4; corner++) {
                double[] p = new double[3]; p[normal] = plane;
                p[a] = box[a + (corner == 1 || corner == 2 ? 3 : 0)]; p[b] = box[b + (corner >= 2 ? 3 : 0)];
                source.add(new SpiralStairCtmGeometry.Vertex((float)p[0], (float)p[1], (float)p[2], -1, 0, false, 0, 0, 0));
            }
            for (int direction = 0; direction < 4; direction++) {
                var offset = SynapheiaRepeatBakedModel.tangentOffset(face, direction);
                BlockPos neighbour = new BlockPos(offset.x(), offset.y(), offset.z());
                var cache = new SynapheiaNeighbourCache(pos -> pos.equals(BlockPos.ORIGIN) ? stair
                        : pos.equals(neighbour) ? Blocks.STONE.getDefaultState() : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
                var pieces = SynapheiaMultifaceConnections.fragments(cache, stair, face, rule, source);
                require(pieces != null, "Own Trim stair source bypassed physical fragments");
                for (var piece : pieces) {
                    Surface surface = SynapheiaSlopeConnections.surface(piece);
                    double[] center = new double[3];
                    for (var p : piece) { center[0] += p.x()/4; center[1] += p.y()/4; center[2] += p.z()/4; }
                    double[] inside = center.clone(), outside = center.clone();
                    inside[normal] -= component(face) * .0000001; outside[normal] += component(face) * .0000001;
                    require(occupied(boxes, inside) && !occupied(boxes, outside), "Hidden stair source survived: " + context + "/" + face + "/" + java.util.Arrays.toString(center));
                    checkReverseMask(cache, stair, face, rule, surface, direction, context);
                }
                sourceScenes++;
            }
        }
    }
    private static void checkReverseMask(SynapheiaNeighbourCache cache, BlockState stair, Direction face,
            SynapheiaManifest.Rule rule, Surface surface, int direction, String context) {
        var offset = SynapheiaRepeatBakedModel.tangentOffset(face, direction);
        int normal = face.getAxis().ordinal();
        int actual = SynapheiaRepeatBakedModel.surfaceConnectionMask(cache, stair, face, rule, surface,
                (state, family) -> { throw new AssertionError("Unexpected slope geometry"); });
        var edge = surface.boundary(offset);
        boolean joins = edge != null;
        if (edge != null) for (int sample = 0; sample < 16; sample++) {
            float amount = (sample + .5F) / 16;
            Point d = edge.b().minus(edge.a());
            double[] p = {edge.a().x()+d.x()*amount-offset.x(), edge.a().y()+d.y()*amount-offset.y(), edge.a().z()+d.z()*amount-offset.z()};
            p[axis(offset)] += (offset.x()+offset.y()+offset.z())*EPS;
            double[] inner = p.clone(), outer = p.clone();
            inner[normal] -= component(face)*EPS; outer[normal] += component(face)*EPS;
            joins &= inCube(inner) && !inCube(outer);
        }
        int expected = joins ? 1 << (2*direction) : 0;
        require(actual == expected, "Reverse stair/cube mask " + context + "/" + face + "/" + offset
                + " expected=" + expected + " actual=" + actual);
    }

    private static boolean inCube(double[] p) { return p[0]>0 && p[1]>0 && p[2]>0 && p[0]<1 && p[1]<1 && p[2]<1; }

    private static void scene(BlockState cube, BlockState stair, List<double[]> boxes, Direction face,
                              SynapheiaRepeatBakedModel.Offset offset, int bit, boolean seam,
                              SynapheiaManifest.Rule rule, String context) {
        BlockPos neighbour = new BlockPos(offset.x(), offset.y(), offset.z());
        BlockPos cover = neighbour.offset(face);
        var cache = new SynapheiaNeighbourCache(pos -> pos.equals(BlockPos.ORIGIN) ? cube
                : pos.equals(neighbour) ? seam ? cube : stair
                : seam && pos.equals(cover) ? stair : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
        Surface whole = SynapheiaSlopeConnections.cubeFace(face);
        var source = java.util.Arrays.stream(whole.points).map(p -> new SpiralStairCtmGeometry.Vertex(
                p.x(), p.y(), p.z(), -1, 0, false, 0, 0, 0)).toList();
        var pieces = SynapheiaMultifaceConnections.fragments(cache, cube, face, rule, source);
        require(pieces != null, "Partial Trim interaction retained the coarse mask: " + context);
        double area = 0;
        for (var piece : pieces) {
            Surface surface = SynapheiaSlopeConnections.surface(piece);
            int actual = SynapheiaRepeatBakedModel.surfaceConnectionMask(cache, cube, face, rule,
                    surface, (state, family) -> { throw new AssertionError("Unexpected slope lookup"); });
            var edge = surface.boundary(offset);
            boolean joins = edge != null;
            if (edge != null) for (int sample = 0; sample < 16; sample++) {
                float t = (sample + .5F) / 16;
                Point d = edge.b().minus(edge.a());
                Point p = new Point(edge.a().x() + d.x() * t, edge.a().y() + d.y() * t,
                        edge.a().z() + d.z() * t);
                double[] local = {p.x() - offset.x(), p.y() - offset.y(), p.z() - offset.z()};
                local[axis(offset)] += (offset.x() + offset.y() + offset.z()) * EPS;
                if (seam) {
                    local[face.getAxis().ordinal()] -= component(face);
                    local[face.getAxis().ordinal()] += component(face) * EPS;
                    joins &= !occupied(stair, boxes, local);
                } else {
                    double[] inside = local.clone(), outside = local.clone();
                    inside[face.getAxis().ordinal()] -= component(face) * EPS;
                    outside[face.getAxis().ordinal()] += component(face) * EPS;
                    joins &= occupied(stair, boxes, inside) && !occupied(stair, boxes, outside);
                }
            }
            int expected = joins ? 1 << (2 * bit) : 0;
            require(actual == expected, "Incorrect physical mask " + context + "/" + face + "/" + offset
                    + "/seam=" + seam + " expected=" + expected + " actual=" + actual + " edge=" + edge);
            Point cross = surface.points[1].minus(surface.points[0]).cross(surface.points[3].minus(surface.points[0]));
            area += Math.sqrt(cross.dot(cross));
            fragments++;
        }
        require(Math.abs(area - 1) < .0001, "Fragmentation changed cube face area: " + context);
        scenes++;
    }

    // The authored fallback remains the oracle for tread heights. The in-game
    // underside instead rises 8/16 per block, starting at -6/16 or 2/16.
    private static double distance(double x, double z, Direction up) {
        return switch (up) {
            case NORTH -> 1 - z;
            case SOUTH -> z;
            case WEST -> 1 - x;
            case EAST -> x;
            default -> throw new AssertionError(up);
        };
    }

    private static double run(BlockState state, double x, double z) {
        Direction facing = state.get(StairsBlock.FACING);
        double straight = distance(x, z, facing);
        double left = distance(x, z, facing.rotateYCounterclockwise());
        return switch (state.get(StairsBlock.SHAPE)) {
            case STRAIGHT -> straight;
            case INNER_LEFT -> Math.max(straight, left);
            case INNER_RIGHT -> Math.max(straight, 1 - left);
            case OUTER_LEFT -> Math.min(straight, left);
            case OUTER_RIGHT -> Math.min(straight, 1 - left);
        };
    }

    private static double underside(BlockState state, double x, double z) {
        return (state.getBlock() instanceof ShallowStairsTopBlock ? .125 : -.375) + .5 * run(state, x, z);
    }

    private static boolean occupied(BlockState state, List<double[]> boxes, double[] p) {
        if (!(state.getBlock() instanceof ShallowStairsBottomBlock || state.getBlock() instanceof ShallowStairsTopBlock))
            return occupied(boxes, p);
        double high = state.getBlock() instanceof ShallowStairsTopBlock ? 1 : .5;
        return p[0] > 0 && p[0] < 1 && p[2] > 0 && p[2] < 1
                && p[1] > underside(state, p[0], p[2])
                && p[1] < high - (run(state, p[0], p[2]) < .5 ? .25 : 0);
    }

    private static void shallowGeometry(BlockState state, List<double[]> boxes, String context) {
        var surfaces = SynapheiaMultifaceConnections.surfaces(state);
        double area = 0;
        for (var surface : surfaces) {
            if (surface.face == Direction.DOWN) {
                require(surface.sloped(), "Flat underside survived: " + context);
                for (Point p : surface.points)
                    require(Math.abs(underside(state, p.x(), p.z()) - p.y()) < 1e-6, "Off-plane corner " + context);
                for (int i = 1; i + 1 < surface.points.length; i++)
                    area += Math.abs(surface.points[i].minus(surface.points[0])
                            .cross(surface.points[i + 1].minus(surface.points[0])).y()) / 2;
            }
        }
        require(Math.abs(area - 1) < 1e-6, "Underside must fill one texture cell " + context);
        for (int i = 0; i < 8; i++) for (int j = 0; j < 8; j++) {
            double x = (i + .5) / 8, z = (j + .5) / 8;
            double top = boxes.stream().filter(b -> x > b[0] && x < b[3] && z > b[2] && z < b[5])
                    .mapToDouble(b -> b[4]).max().orElseThrow();
            require(surfaces.stream().anyMatch(s -> s.face == Direction.UP
                    && contains(s, new double[]{x, top, z}, 1)), "Tread diverged from its JSON " + context);
            for (int k = -6; k < 16; k++) {
                Point p = new Point((float)x, (k + .25F) / 16, (float)z);
                boolean actual = SynapheiaMultifaceConnections.occludesEdge(state,
                        new SynapheiaSlopeConnections.Edge(p, p), 0, 0, 0, Direction.UP);
                require(actual == (p.y() > underside(state, x, z) && p.y() < top),
                        "Sloped volume differs at " + p + " " + context);
                surfaceSamples++;
            }
        }
    }

    private static void shallowSource(BlockState stair, SynapheiaManifest.Rule rule, String context) {
        for (var part : SynapheiaMultifaceConnections.cellSurfaces(stair)) {
            for (int direction = 0; direction < 4; direction++) {
                var offset = SynapheiaRepeatBakedModel.tangentOffset(part.face, direction);
                BlockPos neighbour = new BlockPos(offset.x(), offset.y(), offset.z());
                var cache = new SynapheiaNeighbourCache(pos -> pos.equals(BlockPos.ORIGIN) ? stair
                        : pos.equals(neighbour) ? Blocks.STONE.getDefaultState() : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
                checkReverseMask(cache, stair, part.face, rule, part, direction, context);
                sourceScenes++;
            }
        }
    }

    private static void geometry(BlockState state, List<double[]> boxes, String context) {
        List<Surface> surfaces = SynapheiaMultifaceConnections.surfaces(state);
        for (Direction face : Direction.values()) {
            int axis = face.getAxis().ordinal(), a = (axis + 1) % 3, b = (axis + 2) % 3;
            var planes = coordinates(boxes, axis);
            var aa = new ArrayList<>(coordinates(boxes, a));
            var bb = new ArrayList<>(coordinates(boxes, b));
            for (double plane : planes) for (int i = 1; i < aa.size(); i++) for (int j = 1; j < bb.size(); j++) {
                double[] p = new double[3]; p[axis] = plane;
                p[a] = (aa.get(i - 1) + aa.get(i)) / 2; p[b] = (bb.get(j - 1) + bb.get(j)) / 2;
                double[] inside = p.clone(), outside = p.clone();
                inside[axis] -= component(face) * .0000001; outside[axis] += component(face) * .0000001;
                boolean expected = occupied(boxes, inside) && !occupied(boxes, outside);
                boolean actual = surfaces.stream().anyMatch(s -> s.face == face && contains(s, p, axis));
                require(actual == expected, "Adapter differs from authored model " + context + "/" + face
                        + "/" + java.util.Arrays.toString(p) + " expected=" + expected);
                surfaceSamples++;
            }
        }
    }

    private static boolean contains(Surface surface, double[] p, int axis) {
        if (Math.abs(coordinate(surface.points[0], axis) - p[axis]) > .0000001) return false;
        for (int a = 0; a < 3; a++) if (a != axis) {
            double min = Double.POSITIVE_INFINITY, max = Double.NEGATIVE_INFINITY;
            for (Point point : surface.points) { min = Math.min(min, coordinate(point, a)); max = Math.max(max, coordinate(point, a)); }
            if (p[a] < min || p[a] > max) return false;
        }
        return true;
    }
    private static TreeSet<Double> coordinates(List<double[]> boxes, int axis) {
        var values = new TreeSet<Double>();
        for (double[] box : boxes) { values.add(box[axis] == 0 ? 0.0 : box[axis]); values.add(box[axis + 3] == 0 ? 0.0 : box[axis + 3]); }
        return values;
    }
    private static boolean occupied(List<double[]> boxes, double[] p) {
        return boxes.stream().anyMatch(box -> p[0] > box[0] && p[1] > box[1] && p[2] > box[2]
                && p[0] < box[3] && p[1] < box[4] && p[2] < box[5]);
    }
    private static double coordinate(Point p, int axis) { return axis == 0 ? p.x() : axis == 1 ? p.y() : p.z(); }
    private static int component(Direction face) { return face.getOffsetX() + face.getOffsetY() + face.getOffsetZ(); }
    private static int axis(SynapheiaRepeatBakedModel.Offset o) { return o.x() != 0 ? 0 : o.y() != 0 ? 1 : 2; }
    @SuppressWarnings({"rawtypes", "unchecked"}) private static BlockState with(BlockState state, String name, String value) {
        Property property = state.getBlock().getStateManager().getProperty(name);
        return state.with(property, (Comparable) property.parse(value).orElseThrow());
    }
    private static Block fixture(String form, Block block) {
        Identifier id = new Identifier("erydon", "glacium_trim_bronze_" + form);
        Block registered = Registry.register(Registries.BLOCK, id, block);
        registered.getStateManager().getStates().forEach(BlockState::initShapeCache);
        return registered;
    }
    private static SynapheiaManifest.Rule rule(Identifier stair) {
        return new SynapheiaManifest.Rule(new Identifier("erydon", "trim_connection_probe"), "fixture",
                SynapheiaManifest.Method.OVERLAY_CTM, IntStream.range(0, 47).mapToObj(i -> new Identifier("minecraft",
                "optifine/ctm/overlay/trim/bronze/" + i)).toList(), Set.of(Direction.values()),
                Set.of(Registries.BLOCK.getId(Blocks.STONE), stair), Set.of(), SynapheiaManifest.OverlayShape.SOURCE,
                SynapheiaManifest.OverlayConnection.RULE, true, 20);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
