package com.oliver.erydon.client.model;

import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.EktabronLayout;
import com.oliver.erydon.client.pom.ColumnMeshNormalTransport;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.api.renderer.v1.model.SpriteFinder;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.EncodingFormat;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.MutableQuadViewImpl;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.render.model.BakedQuad;
import net.minecraft.client.resource.metadata.AnimationResourceMetadata;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteContents;
import net.minecraft.client.texture.SpriteDimensions;
import net.minecraft.util.Identifier;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Properties;
import java.util.Set;

/** Native Indigo and Axiom mesh contracts, without starting a client or creating a JAR. */
public final class EktabronMeshLaunchChecks {
    private EktabronMeshLaunchChecks() { }

    public static void run() throws Exception {
        if (RendererAccess.INSTANCE.getRenderer() == null) RendererAccess.INSTANCE.registerRenderer(IndigoRenderer.INSTANCE);
        long started = System.nanoTime();
        EktabronMeshGeometry geometry = new EktabronMeshGeometry();
        EktabronBlock block = new EktabronBlock(AbstractBlock.Settings.create());
        int states = 0, quads = 0;
        try (var contents = new SpriteContents(new Identifier("erydon", "ektabron_probe"),
                new SpriteDimensions(32, 32), new NativeImage(32, 32, false), AnimationResourceMetadata.EMPTY)) {
            Sprite sprite = new TestSprite(contents);
            EktabronBakedModel model = new EktabronBakedModel(metadata(sprite), geometry);
            EktabronBakedModel otherMaterial = new EktabronBakedModel(metadata(sprite), geometry);
            var meshes = EktabronBakedModel.class.getDeclaredField("meshes"); meshes.setAccessible(true);
            require(meshes.get(model) != null && meshes.get(model) == meshes.get(otherMaterial),
                    "Materials did not share the prepared, untextured geometry");
            require(!model.useAmbientOcclusion(), "Carved mesh lost the scoped smooth-light policy");
            for (int part = 0; part < EktabronLayout.PART_COUNT; part++) for (var section : EktabronBlock.Section.values()) {
                BlockState state = block.getDefaultState().with(EktabronBlock.PART, part).with(EktabronBlock.SECTION, section);
                List<BakedQuad> baked = model.getQuads(state, null, Random.create(0));
                require(baked == model.getQuads(state, null, Random.create(1)), "Axiom fallback geometry was rebuilt during a query");
                require(!baked.isEmpty(), "A saved Ektabron corner became invisible");
                Mesh emitted = emit(model, state, false);
                int[] index = {0};
                emitted.forEach(quad -> {
                    require(index[0] < baked.size(), "Native mesh had more records than the cached Axiom view");
                    BakedQuad counterpart = baked.get(index[0]++);
                    require(ColumnMeshNormalTransport.isColumn(quad.tag()), "Carved corner normal tag was lost");
                    var plane = ColumnMeshNormalTransport.projectionFace(quad.tag());
                    require(plane == counterpart.getFace(), "Native and Axiom texture projection differs");
                    require(plane == SynapheiaRepeatBakedModel.repeatProjectionFace(new Identifier("erydon", "aganite_ektabron"),
                            quad.lightFace(), quad.nominalFace(), quad.tag()), "Synapheia ignored the carved source texture plane");
                    require(plane == SynapheiaRepeatBakedModel.repeatProjectionFace(new Identifier("erydon", "aganite_aged_ektabron"),
                            quad.lightFace(), quad.nominalFace(), quad.tag()), "Aged Ektabron lost source texture projection");
                    require(triangleArea(quad, 0, 1, 2) > 0, "Native NORMAL first triangle collapsed");
                    require(triangleArea(quad, 1, 2, 3) > 0, "Native FLIP first triangle collapsed");
                    int[] data = counterpart.getVertexData();
                    for (int vertex = 0; vertex < 4; vertex++) {
                        require(quad.hasNormal(vertex), "Scooped geometry lost its smooth corner normals");
                        require(quad.x(vertex) >= 0 && quad.x(vertex) <= 1 && quad.y(vertex) >= 0 && quad.y(vertex) <= 1
                                && quad.z(vertex) >= 0 && quad.z(vertex) <= 1, "Mesh escaped its owning block cell");
                        require(quad.x(vertex) == Float.intBitsToFloat(data[vertex * 8])
                                && quad.y(vertex) == Float.intBitsToFloat(data[vertex * 8 + 1])
                                && quad.z(vertex) == Float.intBitsToFloat(data[vertex * 8 + 2]), "Native and Axiom positions differ");
                        require(Math.abs(quad.u(vertex) - Float.intBitsToFloat(data[vertex * 8 + 4])) < .000002
                                && Math.abs(quad.v(vertex) - Float.intBitsToFloat(data[vertex * 8 + 5])) < .000002,
                                "Native and Axiom atlas phase differs");
                        double length = quad.normalX(vertex) * quad.normalX(vertex) + quad.normalY(vertex) * quad.normalY(vertex)
                                + quad.normalZ(vertex) * quad.normalZ(vertex);
                        require(Math.abs(length - 1) <= 2 * Math.sqrt(3) / 127 + 3.0 / (127 * 127),
                                "Packed groove normal exceeds its signed-byte quantization bound");
                    }
                });
                require(index[0] == baked.size(), "Native and Axiom mesh counts differ");
                quads += baked.size(); states++;
            }
            List<BakedQuad> item = model.getQuads(null, null, Random.create(0));
            require(item == model.getQuads(block.getDefaultState(), null, Random.create(0)), "Item icon is not the actual D1 carved model");
            int[] itemCount = {0}; emit(model, null, true).forEach(quad -> itemCount[0]++);
            require(itemCount[0] == item.size(), "Item and placed preview geometry differ");
        }
        System.out.println("ERYDON_EKTABRON_MESH_OK states=" + states + " nativeAxiomQuads=" + quads
                + " sharedGeometry=true cellBounds=true smoothNormals=true projection=world item=carved preparation_ns="
                + (System.nanoTime() - started) + " frameRateMeasured=false");
        repeatEmission(geometry);
    }

    /** Runs the real repeat wrapper, real new family rules and a deterministic atlas fixture. */
    private static void repeatEmission(EktabronMeshGeometry geometry) throws Exception {
        Field current = SynapheiaService.class.getDeclaredField("current"); current.setAccessible(true);
        Field finder = SynapheiaRepeatBakedModel.class.getDeclaredField("spriteFinder"); finder.setAccessible(true);
        Object previousSnapshot = current.get(null), previousFinder = finder.get(null);
        int[] applied = {0}, horizontalJoins = {0}, verticalJoins = {0};
        EnumMap<Direction, Integer> faces = new EnumMap<>(Direction.class);
        Set<Integer> tilesSeen = new HashSet<>();
        List<SpriteContents> contents = new ArrayList<>();
        try {
            for (boolean aged : new boolean[]{false, true}) {
                String material = aged ? "aganite_aged" : "aganite";
                Identifier id = new Identifier("erydon", material + "_ektabron");
                EktabronBlock block = registered(id);
                Identifier resource = new Identifier("minecraft", "synapheia/erydon/" + material + "/a_ektabron.properties");
                Properties properties = new Properties();
                try (InputStream input = EktabronMeshLaunchChecks.class.getResourceAsStream("/assets/" + resource.getNamespace() + "/" + resource.getPath())) {
                    require(input != null, "Real Ektabron material rule missing from the prepared classpath: " + resource);
                    properties.load(input);
                }
                SynapheiaManifest.Rule rule = SynapheiaManifest.parseRule(resource, "production-classpath", properties,
                        SynapheiaManifest.parseBlocks(properties.getProperty("matchBlocks")));
                require(rule.blocks().contains(id) && rule.method() == SynapheiaManifest.Method.REPEAT && rule.tiles().size() == 36,
                        "New Ektabron rule does not cover its exact registered material/finish");
                Sprite source = sprite(new Identifier("erydon", "block/" + (aged ? "aganite_block_aged" : "aganite_block")), 40, contents);
                List<Sprite> tiles = new ArrayList<>();
                for (int tile = 0; tile < 36; tile++) tiles.add(sprite(rule.tiles().get(tile), tile, contents));
                var handles = new ReloadSpriteHandles.Builder<SynapheiaManifest.Rule, List<Sprite>>()
                        .bind(rule, rule.tiles(), () -> List.copyOf(tiles)).build();
                var plan = SynapheiaBlockPlan.compile(id, List.of(rule));
                var snapshot = new SynapheiaService.Snapshot(SynapheiaService.current().generation(), Map.of(id, List.of(rule)),
                        Map.of(id, plan), 1, 0, "production-classpath", handles);
                current.set(null, snapshot);
                finder.set(null, (SpriteFinder) Proxy.newProxyInstance(SpriteFinder.class.getClassLoader(), new Class<?>[]{SpriteFinder.class},
                        (proxy, method, args) -> source));
                var wrapped = new SynapheiaRepeatBakedModel(new EktabronBakedModel(metadata(source), geometry),
                        new ModelIdentifier(id, ""), plan, snapshot);
                for (int diameter : new int[]{1, 4, 6, 8}) for (BlockPos origin : new BlockPos[]{BlockPos.ORIGIN, new BlockPos(-17, -7, -19)}) {
                    Map<BlockPos, BlockState> world = new HashMap<>();
                    for (int y = 0; y < 3; y++) for (var part : EktabronLayout.parts(diameter)) {
                        BlockPos position = origin.add(part.x(), y, part.z());
                        world.put(position, block.getDefaultState().with(EktabronBlock.PART,
                                        EktabronLayout.partIndex(diameter, part.x(), part.z()))
                                .with(EktabronBlock.SECTION, y == 0 ? EktabronBlock.Section.BOTTOM
                                        : y == 2 ? EktabronBlock.Section.TOP : EktabronBlock.Section.MIDDLE));
                    }
                    Map<String, PhaseSample> sharedVertices = new HashMap<>();
                    for (var entry : world.entrySet()) {
                        BlockPos position = entry.getKey();
                        Mesh emitted = emit(wrapped, entry.getValue(), position, world);
                        emitted.forEach(quad -> {
                            Direction plane = ColumnMeshNormalTransport.projectionFace(quad.tag());
                            require(plane != null, "Real CTM repeat lost the corner-frame/source-plane tag");
                            int selected = expectedTile(textureCell(position, plane, quad), plane);
                            Sprite tile = tiles.get(selected);
                            for (int vertex = 0; vertex < 4; vertex++) {
                                double u = (quad.u(vertex) - tile.getMinU()) / (tile.getMaxU() - tile.getMinU());
                                double v = (quad.v(vertex) - tile.getMinV()) / (tile.getMaxV() - tile.getMinV());
                                require(u >= -.00001 && u <= 1.00001 && v >= -.00001 && v <= 1.00001,
                                        "Actual repeat did not select its world tile's atlas rectangle: " + id + "/" + position + "/" + plane);
                                double phaseU = selected % 6 + u, phaseV = selected / 6 + v;
                                require(phaseDistance(phaseU, worldU(plane, quad, vertex, position)) < .0011
                                                && phaseDistance(phaseV, worldV(plane, quad, vertex, position)) < .0011,
                                        "Actual repeat changed the cell's world-projected UV phase");
                                String key = plane + "/" + Math.round((position.getX() + quad.x(vertex)) * 1.e6)
                                        + "/" + Math.round((position.getY() + quad.y(vertex)) * 1.e6)
                                        + "/" + Math.round((position.getZ() + quad.z(vertex)) * 1.e6);
                                PhaseSample sample = new PhaseSample(phaseU, phaseV, position);
                                PhaseSample previous = sharedVertices.putIfAbsent(key, sample);
                                if (previous != null && !previous.owner.equals(position)) {
                                    require(phaseDistance(previous.u, sample.u) < .0022 && phaseDistance(previous.v, sample.v) < .0022,
                                            "Actual CTM phase jumps across joined pieces: " + id + "/" + key);
                                    if (previous.owner.getY() != position.getY()) verticalJoins[0]++;
                                    else horizontalJoins[0]++;
                                }
                            }
                            applied[0]++; faces.merge(plane, 1, Integer::sum); tilesSeen.add(selected);
                        });
                    }
                }
            }
            require(applied[0] > 10_000 && faces.size() == 6 && tilesSeen.size() == 36,
                    "Actual repeat fixture missed material processing, a face direction or a world-repeat phase");
            require(horizontalJoins[0] > 100 && verticalJoins[0] > 100, "Repeat phase proof did not cross real horizontal/vertical ownership joins");
            System.out.println("ERYDON_EKTABRON_CTM_EMISSION_OK processedQuads=" + applied[0] + " sharedHorizontalVertices="
                    + horizontalJoins[0] + " sharedVerticalVertices=" + verticalJoins[0]
                    + " faces=" + faces.size() + " repeatTiles=" + tilesSeen.size()
                    + " materials=normal/aged origins=positive/negative productionRules=true visualsVerified=false");
        } finally {
            current.set(null, previousSnapshot); finder.set(null, previousFinder);
            contents.forEach(SpriteContents::close);
        }
    }

    private record PhaseSample(double u, double v, BlockPos owner) { }
    private static double phaseDistance(double a, double b) {
        double difference = Math.abs(a - b) % 6;
        return Math.min(difference, 6 - difference);
    }
    private static int expectedTile(BlockPos pos, Direction face) {
        int x = switch (face) { case NORTH -> -pos.getX() - 1; case EAST -> -pos.getZ() - 1;
            case WEST -> pos.getZ(); default -> pos.getX(); };
        int y = switch (face) { case UP -> pos.getZ(); case DOWN -> -pos.getZ() - 1; default -> -pos.getY(); };
        return Math.floorMod(y, 6) * 6 + Math.floorMod(x, 6);
    }
    private static BlockPos textureCell(BlockPos pos, Direction face, QuadView quad) {
        double minS = Double.POSITIVE_INFINITY, minT = Double.POSITIVE_INFINITY;
        for (int vertex = 0; vertex < 4; vertex++) {
            double s = face.getAxis() == Direction.Axis.X ? quad.z(vertex) : quad.x(vertex);
            double t = face.getAxis() == Direction.Axis.Y ? quad.z(vertex) : quad.y(vertex);
            minS = Math.min(minS, Math.abs(s - Math.rint(s)) <= .001 ? Math.rint(s) : s);
            minT = Math.min(minT, Math.abs(t - Math.rint(t)) <= .001 ? Math.rint(t) : t);
        }
        int s = (int) Math.floor(minS), t = (int) Math.floor(minT);
        return pos.add(face.getAxis() == Direction.Axis.X ? 0 : s,
                face.getAxis() == Direction.Axis.Y ? 0 : t,
                face.getAxis() == Direction.Axis.Y ? t : face.getAxis() == Direction.Axis.X ? s : 0);
    }
    private static double worldU(Direction face, QuadView quad, int vertex, BlockPos pos) {
        return switch (face) { case NORTH -> -pos.getX() - quad.x(vertex); case EAST -> -pos.getZ() - quad.z(vertex);
            case WEST -> pos.getZ() + quad.z(vertex); default -> pos.getX() + quad.x(vertex); };
    }
    private static double worldV(Direction face, QuadView quad, int vertex, BlockPos pos) {
        return switch (face) { case UP -> pos.getZ() + quad.z(vertex); case DOWN -> -pos.getZ() - quad.z(vertex);
            default -> 1 - pos.getY() - quad.y(vertex); };
    }
    private static EktabronBlock registered(Identifier id) {
        var existing = Registries.BLOCK.get(id);
        if (existing instanceof EktabronBlock ektabron) return ektabron;
        require(existing == Blocks.AIR, "Probe must not replace an unrelated registered block");
        return Registry.register(Registries.BLOCK, id, new EktabronBlock(AbstractBlock.Settings.copy(Blocks.STONE)));
    }
    private static Sprite sprite(Identifier id, int atlasIndex, List<SpriteContents> opened) {
        SpriteContents contents = new SpriteContents(id, new SpriteDimensions(16, 16),
                new NativeImage(16, 16, false), AnimationResourceMetadata.EMPTY);
        opened.add(contents);
        return new Sprite(new Identifier("erydon", "ektabron_ctm_probe_atlas"), contents, 1024, 64, atlasIndex * 16, 16) { };
    }

    private static Mesh emit(BakedModel model, BlockState state, BlockPos pos, Map<BlockPos, BlockState> blocks) {
        var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
        List<RenderContext.QuadTransform> transforms = new ArrayList<>();
        QuadEmitter emitter = new CaptureEmitter(builder.getEmitter(), transforms);
        RenderContext context = (RenderContext) Proxy.newProxyInstance(RenderContext.class.getClassLoader(), new Class<?>[]{RenderContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getEmitter" -> emitter;
                    case "pushTransform" -> { transforms.add((RenderContext.QuadTransform) args[0]); yield null; }
                    case "popTransform" -> { transforms.remove(transforms.size() - 1); yield null; }
                    case "hasTransform" -> !transforms.isEmpty();
                    case "isFaceCulled" -> false;
                    default -> throw new AssertionError("Unexpected repeat-emission context query " + method.getName());
                });
        BlockRenderView view = (BlockRenderView) Proxy.newProxyInstance(BlockRenderView.class.getClassLoader(), new Class<?>[]{BlockRenderView.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getBlockState" -> blocks.getOrDefault(args[0], Blocks.AIR.getDefaultState());
                    case "getFluidState" -> blocks.getOrDefault(args[0], Blocks.AIR.getDefaultState()).getFluidState();
                    case "getBlockEntity" -> null;
                    default -> throw new AssertionError("Unexpected repeat-emission world query " + method.getName());
                });
        model.emitBlockQuads(view, state, pos, () -> Random.create(0), context);
        require(transforms.isEmpty(), "Actual Synapheia wrapper leaked an Ektabron transform");
        return builder.build();
    }

    private static BakedModel metadata(Sprite sprite) {
        return (BakedModel) Proxy.newProxyInstance(BakedModel.class.getClassLoader(), new Class<?>[]{BakedModel.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getParticleSprite" -> sprite;
                    case "getQuads" -> List.of();
                    case "hasDepth", "isSideLit" -> true;
                    case "useAmbientOcclusion", "isBuiltin", "isVanillaAdapter" -> false;
                    default -> null;
                });
    }

    private static Mesh emit(EktabronBakedModel model, BlockState state, boolean item) {
        var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
        List<RenderContext.QuadTransform> transforms = new ArrayList<>();
        QuadEmitter emitter = new CaptureEmitter(builder.getEmitter(), transforms);
        RenderContext context = (RenderContext) Proxy.newProxyInstance(RenderContext.class.getClassLoader(), new Class<?>[]{RenderContext.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "getEmitter" -> emitter;
                    case "pushTransform" -> { transforms.add((RenderContext.QuadTransform) args[0]); yield null; }
                    case "popTransform" -> { transforms.remove(transforms.size() - 1); yield null; }
                    case "hasTransform" -> !transforms.isEmpty();
                    default -> throw new AssertionError("Unexpected Ektabron renderer fallback: " + method.getName());
                });
        if (item) model.emitItemQuads(null, () -> Random.create(0), context);
        else model.emitBlockQuads(null, state, BlockPos.ORIGIN, () -> Random.create(0), context);
        require(transforms.isEmpty(), "Ektabron material transform leaked into another model");
        return builder.build();
    }

    private static final class CaptureEmitter extends MutableQuadViewImpl {
        private final QuadEmitter output;
        private final List<RenderContext.QuadTransform> transforms;
        CaptureEmitter(QuadEmitter output, List<RenderContext.QuadTransform> transforms) {
            this.output = output; this.transforms = transforms; data = new int[EncodingFormat.TOTAL_STRIDE]; clear();
        }
        @Override public void emitDirectly() {
            for (int i = transforms.size() - 1; i >= 0; i--)
                if (!transforms.get(i).transform(this)) return;
            output.copyFrom(this).emit();
        }
    }
    private static final class TestSprite extends Sprite {
        TestSprite(SpriteContents contents) { super(new Identifier("erydon", "ektabron_atlas"), contents, 256, 256, 64, 96); }
    }
    private static float triangleArea(QuadView quad, int a, int b, int c) {
        float x1 = quad.x(b) - quad.x(a), y1 = quad.y(b) - quad.y(a), z1 = quad.z(b) - quad.z(a);
        float x2 = quad.x(c) - quad.x(a), y2 = quad.y(c) - quad.y(a), z2 = quad.z(c) - quad.z(a);
        float x = y1 * z2 - z1 * y2, y = z1 * x2 - x1 * z2, z = x1 * y2 - y1 * x2;
        return x * x + y * y + z * z;
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
