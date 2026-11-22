package com.oliver.erydon.client.model;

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

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.stream.IntStream;

import static com.oliver.erydon.client.model.SpiralStairCtmGeometry.Vertex;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;

/** Full native stair planes retain cube CTM even when cuboids author separate half quads. */
final class SynapheiaFullStairFaceLaunchChecks {
    private SynapheiaFullStairFaceLaunchChecks() { }

    static void run() throws Exception {
        if (RendererAccess.INSTANCE.getRenderer() == null)
            RendererAccess.INSTANCE.registerRenderer(IndigoRenderer.INSTANCE);
        Field current = SynapheiaService.class.getDeclaredField("current"); current.setAccessible(true);
        Object previous = current.get(null);
        SpriteContents contents = new SpriteContents(new Identifier("erydon", "full_stair_probe"),
                new SpriteDimensions(16, 16), new NativeImage(16, 16, false), AnimationResourceMetadata.EMPTY);
        int states = 0, fullPlanes = 0, partialControls = 0, selections = 0, emissions = 0;
        try {
            List<Sprite> sprites = IntStream.range(0, 47).mapToObj(i -> (Sprite)new ProbeSprite(contents, i)).toList();
            Reflection calls = new Reflection();
            for (String motif : List.of("trim", "guilloche", "quatrefoil", "rosette"))
                for (String metal : List.of("bronze", "silver")) {
                    String prefix = "glacium_" + motif + "_" + metal + "_";
                    Block stairs = fixture(prefix + "stairs", true), cube = fixture(prefix + "block", false);
                    Identifier stairId = Registries.BLOCK.getId(stairs), cubeId = Registries.BLOCK.getId(cube);
                    String family = motif.equals("rosette") ? "rose" : motif;
                    var rule = new SynapheiaManifest.Rule(new Identifier("erydon", "full_stair_probe"), "fixture",
                            SynapheiaManifest.Method.OVERLAY_CTM, IntStream.range(0, 47).mapToObj(i -> new Identifier("minecraft",
                            "optifine/ctm/overlay/" + family + "/" + metal + "/" + i)).toList(), Set.of(Direction.values()),
                            Set.of(stairId, cubeId), Set.of(), SynapheiaManifest.OverlayShape.SOURCE,
                            SynapheiaManifest.OverlayConnection.RULE, true, 20);
                    var plan = SynapheiaBlockPlan.compile(stairId, List.of(rule));
                    var handles = new ReloadSpriteHandles.Builder<SynapheiaManifest.Rule, List<Sprite>>()
                            .bind(rule, rule.tiles(), () -> sprites).build();
                    var snapshot = new SynapheiaService.Snapshot(SynapheiaService.current().generation(),
                            Map.of(stairId, List.of(rule)), Map.of(stairId, plan), 1, 1, "full-stair-fixture", handles);
                    current.set(null, snapshot);
                    BakedModel wrapped = (BakedModel)Proxy.newProxyInstance(BakedModel.class.getClassLoader(),
                            new Class<?>[]{BakedModel.class}, (proxy, method, arguments) -> {
                                if (method.getName().equals("getParticleSprite")) return sprites.get(0);
                                throw new AssertionError("Unexpected wrapped model access: " + method);
                            });
                    var renderer = new SynapheiaRepeatBakedModel(wrapped, new ModelIdentifier(stairId, ""), plan, snapshot);
                    for (Direction facing : Direction.Type.HORIZONTAL) for (StairShape shape : StairShape.values())
                        for (BlockHalf half : BlockHalf.values()) {
                            BlockState state = stairs.getDefaultState().with(StairsBlock.FACING, facing)
                                    .with(StairsBlock.SHAPE, shape).with(StairsBlock.HALF, half);
                            String context = stairId + "/" + facing + "/" + shape + "/" + half;
                            for (Surface part : SynapheiaMultifaceConnections.surfaces(state)) {
                                if (SynapheiaMultifaceConnections.fullBoundarySurface(state, part.face) != null) continue;
                                require(!SynapheiaRepeatBakedModel.isFullStairBoundaryFace(state, part.face, vertices(part)),
                                        "A partial native plane entered cube CTM: " + context + "/" + part.face);
                                partialControls++;
                            }
                            for (Direction face : Direction.values()) {
                                Surface whole = SynapheiaMultifaceConnections.fullBoundarySurface(state, face);
                                if (whole == null) continue;
                                require(SynapheiaRepeatBakedModel.isFullBoundaryFace(face, vertices(whole)),
                                        "Cached full plane is not an exact boundary square");
                                require(whole == SynapheiaMultifaceConnections.fullBoundarySurface(
                                        state.with(StairsBlock.WATERLOGGED, true), face), "Water duplicated full-plane geometry");
                                fullPlanes++;
                                for (int direction = 0; direction < 4; direction++) {
                                    var offset = SynapheiaRepeatBakedModel.tangentOffset(face, direction);
                                    BlockPos neighbour = new BlockPos(offset.x(), offset.y(), offset.z());
                                    var cache = new SynapheiaNeighbourCache(pos -> pos.equals(BlockPos.ORIGIN) ? state
                                            : pos.equals(neighbour) ? cube.getDefaultState() : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
                                    for (int split = 0; split < 2; split++) {
                                        List<Vertex> source = halfFace(face, split * .5F, (split + 1) * .5F);
                                        require(!SynapheiaRepeatBakedModel.isFullBoundaryFace(face, source)
                                                        && SynapheiaRepeatBakedModel.isFullStairBoundaryFace(state, face, source),
                                                "Authored base/tread split lost its canonical full plane: " + context + "/" + face);
                                        Surface physical = new Surface(source.stream().map(v -> new Point(v.x(), v.y(), v.z())).toArray(Point[]::new));
                                        int expected = SynapheiaRepeatBakedModel.surfaceConnectionMask(cache, cube.getDefaultState(), face,
                                                rule, physical, (s, f) -> { throw new AssertionError("Unexpected slope in cube fixture"); });
                                        Object selected = calls.select.invoke(renderer, cache, new LinkedHashMap<>(), state, face, rule, source,
                                                new SynapheiaCellGeometry.Cell(0, 0));
                                        require((int)value(selected, "connectionMask") == expected,
                                                "Full stair source differs from the ordinary cube plane: " + context + "/" + face
                                                        + "/split=" + split + "/direction=" + direction);
                                        selections++;
                                        Object captured = calls.capture.newInstance(face, face, null, null, -1, 947, source, null);
                                        Object overlay = calls.source.newInstance(captured, new SynapheiaCellGeometry.Cell(0, 0), rule, -1);
                                        var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
                                        int returned = (int)calls.emit.invoke(renderer, builder.getEmitter(), cache, new LinkedHashMap<>(),
                                                state, BlockPos.ORIGIN, overlay);
                                        int expectedTile = SynapheiaRepeatBakedModel.connectedTileIndex(expected);
                                        int[] count = {0};
                                        builder.build().forEach(q -> {
                                            float u = 0; for (int i = 0; i < 4; i++) u += q.u(i) / 4;
                                            require((int)Math.floor(u * 47) == expectedTile,
                                                    "Actual split full-face emission selected another CTM tile: " + context + "/" + face);
                                            require(q.tag() == 947, "Full-face emission lost its source tag"); count[0]++;
                                        });
                                        require(returned == 1 && count[0] == 1, "Split full-face emission was dropped or multiplied: " + context);
                                        emissions++;
                                    }
                                }
                            }
                            states++;
                        }
                }
            require(states == 320 && fullPlanes > 320 && partialControls > 0 && emissions == selections,
                    "Full stair face matrix incomplete");
            System.out.println("ERYDON_FULL_STAIR_FACES_OK states=" + states + " canonical_full_planes=" + fullPlanes
                    + " partial_plane_controls=" + partialControls + " split_cube_parity_selections=" + selections
                    + " actual_split_emissions=" + emissions + " (all motifs/metals/facings/corners/halves)");
        } finally { current.set(null, previous); contents.close(); }
    }

    private static List<Vertex> halfFace(Direction face, float lo, float hi) {
        float plane = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        Point[] points = new Point[4];
        for (int i = 0; i < 4; i++) {
            float s = i == 1 || i == 2 ? 1 : 0, t = i >= 2 ? hi : lo;
            points[i] = switch (face.getAxis()) { case X -> new Point(plane, t, s);
                case Y -> new Point(s, plane, t); case Z -> new Point(s, t, plane); };
        }
        return vertices(new Surface(face, points));
    }
    private static List<Vertex> vertices(Surface surface) {
        List<Point> points = new ArrayList<>(List.of(surface.points));
        Point n = points.get(1).minus(points.get(0)).cross(points.get(2).minus(points.get(0)));
        if (n.x() * surface.face.getOffsetX() + n.y() * surface.face.getOffsetY() + n.z() * surface.face.getOffsetZ() < 0)
            Collections.reverse(points);
        return points.stream().map(p -> new Vertex(p.x(), p.y(), p.z(), -1, 0x00F000F0, false, 0, 0, 0)).toList();
    }
    private static Block fixture(String path, boolean stairs) {
        Identifier id = new Identifier("erydon", path); Block block = Registries.BLOCK.get(id);
        if (block == Blocks.AIR) {
            var settings = Block.Settings.copy(Blocks.STONE);
            block = Registry.register(Registries.BLOCK, id, stairs ? new StairsBlock(Blocks.STONE.getDefaultState(), settings) : new Block(settings));
            block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        }
        require(stairs == (block instanceof StairsBlock), "Wrong full-face fixture class: " + id); return block;
    }
    private static Object value(Object record, String name) throws Exception {
        Method method = record.getClass().getDeclaredMethod(name); method.setAccessible(true); return method.invoke(record);
    }
    private static final class ProbeSprite extends Sprite {
        ProbeSprite(SpriteContents contents, int slot) { super(new Identifier("erydon", "full_stair_atlas"), contents, 47 * 16, 16, slot * 16, 0); }
    }
    private static final class Reflection {
        final Constructor<?> capture, source;
        final Method select, emit;
        Reflection() throws Exception {
            Class<?> captured = Class.forName(SynapheiaRepeatBakedModel.class.getName() + "$CapturedQuad");
            capture = captured.getDeclaredConstructor(Direction.class, Direction.class, Direction.class, RenderMaterial.class,
                    int.class, int.class, List.class, SynapheiaManifest.Rule.class); capture.setAccessible(true);
            Class<?> overlay = Class.forName(SynapheiaRepeatBakedModel.class.getName() + "$SourceOverlay");
            source = overlay.getDeclaredConstructor(captured, SynapheiaCellGeometry.Cell.class, SynapheiaManifest.Rule.class, int.class); source.setAccessible(true);
            select = SynapheiaRepeatBakedModel.class.getDeclaredMethod("selectOverlay", SynapheiaNeighbourCache.class, Map.class,
                    BlockState.class, Direction.class, SynapheiaManifest.Rule.class, List.class, SynapheiaCellGeometry.Cell.class); select.setAccessible(true);
            emit = SynapheiaRepeatBakedModel.class.getDeclaredMethod("emitSourceOverlay", QuadEmitter.class, SynapheiaNeighbourCache.class,
                    Map.class, BlockState.class, BlockPos.class, overlay); emit.setAccessible(true);
        }
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
