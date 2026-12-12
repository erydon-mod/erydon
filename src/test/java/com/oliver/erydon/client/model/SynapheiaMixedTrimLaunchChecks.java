package com.oliver.erydon.client.model;

import com.google.gson.JsonArray;
import com.google.gson.JsonParser;
import com.oliver.erydon.block.ShallowStairsBottomBlock;
import com.oliver.erydon.block.ShallowStairsTopBlock;
import com.oliver.erydon.block.ShallowSlopeBlock;
import com.oliver.erydon.block.SlopeBlock;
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
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.nio.file.Files;
import java.nio.file.Path;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.stream.IntStream;

import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;

/** Independent exposed-edge checks for the mixed ramp/stair Trim route, without a window. */
final class SynapheiaMixedTrimLaunchChecks {
    private static final float EPS = .00001F;
    private static final float STRIPE = 7.5F / 64;
    private static int compositions, opaqueSamples, exposedSamples, maskCases;
    private static int emittedSources, emittedRibbons, fallbackFaces;
    private static int cellPatches, canonicalCellChecks, signedCellPairs;
    private static final EnumMap<Direction, Integer> JOINED_FACES = new EnumMap<>(Direction.class);

    private SynapheiaMixedTrimLaunchChecks() { }

    static void run() throws Exception {
        if (Boolean.getBoolean("erydon.trim.baseline")) {
            actualEmission();
            return;
        }
        trimArtworkContract();
        JsonArray fixtures = JsonParser.parseString(Files.readString(
                Path.of(System.getProperty("erydon.trim.geometry")))).getAsJsonArray();
        List<BlockState> straight = new ArrayList<>();
        for (var fixture : fixtures) {
            var data = fixture.getAsJsonObject();
            BlockState state = stair(data.get("form").getAsString()).getDefaultState();
            for (var property : data.getAsJsonObject("properties").entrySet())
                state = with(state, property.getKey(), property.getValue().getAsString());
            String context = data.get("form").getAsString() + "/" + data.get("state").getAsString();
            cellPhase(state, context);
            for (Direction face : Direction.Type.HORIZONTAL) {
                List<Surface> rectangles = SynapheiaMultifaceConnections.surfaces(state).stream()
                        .filter(surface -> surface.face == face && surface.onBoundary(face)).toList();
                for (int rampProfile = 0; rampProfile < 3; rampProfile++) for (boolean inverted : new boolean[]{false, true}) {
                    double high = rampProfile == 1 ? .5 : 1, low = rampProfile == 2 ? .5 : 0;
                    List<P> rampPoints = low == 0 ? List.of(new P(0,0),new P(1,0),new P(1,high))
                            : List.of(new P(0,0),new P(1,0),new P(1,high),new P(0,low));
                    Surface ramp = profile(face, mirrored(inverted, rampPoints));
                    List<SynapheiaDiagonalTrim.PlacedSurface> placed = new ArrayList<>();
                    for (Surface rectangle : rectangles)
                        placed.add(new SynapheiaDiagonalTrim.PlacedSurface(rectangle, 0, 0, 0));
                    int dx = face.getAxis() == Direction.Axis.Z ? -1 : 0;
                    int dz = face.getAxis() == Direction.Axis.X ? -1 : 0;
                    placed.add(new SynapheiaDiagonalTrim.PlacedSurface(ramp, dx, 0, dz));
                    List<List<P>> shapes = placed.stream().map(p -> projected(face, p)).toList();
                    List<Segment> boundary = exposedBoundary(shapes);
                    for (Surface rectangle : rectangles)
                        composition(face, rectangle, placed, shapes, boundary, context + "/" + face + "/profile=" + rampProfile + "/" + inverted);
                }
            }
            if (data.get("state").getAsString().contains("shape=straight")) straight.add(state);
        }
        explicitJoinedAndGapControls();
        allFaceMasks(straight);
        actualEmission();
        for (Direction face : Direction.values()) require(JOINED_FACES.getOrDefault(face, 0) > 0,
                "No real ramp/stair joined-edge assertion on " + face);
        require(compositions >= 1920 && opaqueSamples > 1000 && exposedSamples > 100,
                "Mixed composition matrix incomplete");
        require(cellPatches >= 480 && canonicalCellChecks >= 320 && signedCellPairs > 0,
                "Signed-cell/phase matrix incomplete");
        System.out.println("ERYDON_MIXED_TRIM_OK compositions=" + compositions + " opaque_samples=" + opaqueSamples
                + " exposed_edge_samples=" + exposedSamples + " physical_mask_cases=" + maskCases
                + " emitted_sources=" + emittedSources + " emitted_ribbons=" + emittedRibbons + " fallback_faces=" + fallbackFaces
                + " cell_patches=" + cellPatches + " canonical_cell_checks=" + canonicalCellChecks + " signed_cell_pairs=" + signedCellPairs
                + " joined_faces=" + JOINED_FACES + " (actual stair exteriors; all facings/halves, inside corners, gaps, treads and undersides)");
    }

    /** The finite POM decomposition may shear U only because all native channels are row-uniform. */
    private static void trimArtworkContract() throws Exception {
        Path root = Path.of(System.getProperty("erydon.trim.sourceRoot"));
        for (String metal : List.of("bronze", "silver")) for (String suffix : List.of("", "_n", "_s")) {
            Path path = root.resolve("src/main/resources/assets/minecraft/textures/optifine/ctm/overlay/trim")
                    .resolve(metal).resolve("14" + suffix + ".png");
            var image = javax.imageio.ImageIO.read(path.toFile());
            require(image != null, "Missing native Trim channel: " + path.getFileName());
            for (int y = 0; y < image.getHeight(); y++) for (int x = 1; x < image.getWidth(); x++)
                require(image.getRGB(x,y) == image.getRGB(0,y),
                        "Native Trim artwork now varies along U; review POM ribbon parameterisation: " + metal + suffix);
        }
    }

    /** Geometry/source-UV proof only: these checks do not simulate the shader's PBR transport. */
    private static void cellPhase(BlockState state, String context) {
        List<Surface> originals = SynapheiaMultifaceConnections.surfaces(state);
        List<Surface> cells = SynapheiaMultifaceConnections.cellSurfaces(state);
        require(cells == SynapheiaMultifaceConnections.cellSurfaces(state), "Cell patches are not stable: " + context);
        require(cells == SynapheiaMultifaceConnections.cellSurfaces(state.with(StairsBlock.WATERLOGGED, true)),
                "Waterlogging duplicates cell geometry: " + context);
        EnumMap<Direction, Double> originalArea = new EnumMap<>(Direction.class), splitArea = new EnumMap<>(Direction.class);
        for (Surface original : originals) originalArea.merge(original.face, surfaceArea(original), Double::sum);
        for (Surface cell : cells) {
            splitArea.merge(cell.face, surfaceArea(cell), Double::sum);
            List<P> points = projected(cell.face, cell);
            double minS = points.stream().mapToDouble(p -> p.s).min().orElseThrow();
            double maxS = points.stream().mapToDouble(p -> p.s).max().orElseThrow();
            double minT = points.stream().mapToDouble(p -> p.t).min().orElseThrow();
            double maxT = points.stream().mapToDouble(p -> p.t).max().orElseThrow();
            int cellS = (int)Math.floor((minS+maxS)*.5), cellT = (int)Math.floor((minT+maxT)*.5);
            require(minS >= cellS-.000001 && maxS <= cellS+1+.000001
                            && minT >= cellT-.000001 && maxT <= cellT+1+.000001,
                    "A cached patch crosses its signed world texture cell: " + context + "/" + cell.face);
            var phase = new SynapheiaCellGeometry.Cell(cellS, cellT);
            for (Point p : cell.points) {
                var vertex = vertex(p);
                float u = SynapheiaCellGeometry.u(cell.face, vertex, phase), v = SynapheiaCellGeometry.v(cell.face, vertex, phase);
                require(u >= 0 && u <= 1 && v >= 0 && v <= 1,
                        "Source UV left its own atlas rectangle: " + context + "/" + cell.face);
                P projected = project(cell.face, p);
                // Existing source projection intentionally snaps coordinates within
                // 0.001 blocks of a signed cell boundary. Preserve that contract;
                // the exact .001-pixel cap geometry must not change its target cell.
                float expectedU = SpiralStairCtmGeometry.u(cell.face, establishedBoundarySnap(projected.s)-cellS);
                float expectedV = SpiralStairCtmGeometry.v(cell.face, establishedBoundarySnap(projected.t)-cellT);
                require(Math.abs(u-expectedU)<.000001 && Math.abs(v-expectedV)<.000001,
                        "Cell UV differs from world projection with the established boundary snap: " + context + "/" + cell.face
                                + "/" + p + " actual=" + u + "," + v + " expected=" + expectedU + "," + expectedV);
            }
            if (cell.face.getAxis() != Direction.Axis.Y && strictBoundary(cell)) {
                Surface source = subregion(cell);
                require(SynapheiaMultifaceConnections.trimCellSurface(state, cell.face, source) == cell,
                        "A source subregion borrowed a different cached cell target: " + context + "/" + cell.face + "/" + cellT);
                Surface inset = new Surface(Arrays.stream(source.points).map(p -> new Point(
                        p.x()-cell.face.getOffsetX()*.00005F,p.y(),p.z()-cell.face.getOffsetZ()*.00005F)).toArray(Point[]::new));
                require(SynapheiaMultifaceConnections.trimCellSurface(state, cell.face, inset) == null,
                        "A nearby inset/safety cap borrowed the cell boundary: " + context + "/" + cell.face);
                canonicalCellChecks++;
            } else if (cell.face.getAxis() != Direction.Axis.Y && cell.onBoundary(cell.face)) {
                require(SynapheiaMultifaceConnections.trimCellSurface(state, cell.face, subregion(cell)) == null,
                        "An authored inset safety cap was mistaken for the real side plane: " + context + "/" + cell.face);
            }
            cellPatches++;
        }
        for (Direction face : Direction.values()) require(Math.abs(originalArea.getOrDefault(face,0.0)-splitArea.getOrDefault(face,0.0)) < .000001,
                "Splitting world cells changed visible face area: " + context + "/" + face);
        for (Surface negative : cells) {
            if (negative.face.getAxis() == Direction.Axis.Y || !strictBoundary(negative)) continue;
            List<P> n = projected(negative.face, negative);
            double nMinT=n.stream().mapToDouble(p->p.t).min().orElseThrow(),nMaxT=n.stream().mapToDouble(p->p.t).max().orElseThrow();
            if(nMinT>=-.000001 || Math.abs(nMaxT)>.000001) continue;
            double nMinS=n.stream().mapToDouble(p->p.s).min().orElseThrow(),nMaxS=n.stream().mapToDouble(p->p.s).max().orElseThrow();
            for(Surface positive:cells) {
                if(positive.face!=negative.face || !strictBoundary(positive))continue;
                List<P> p=projected(positive.face,positive);
                if(Math.abs(p.stream().mapToDouble(q->q.t).min().orElseThrow())>.000001)continue;
                double lo=Math.max(nMinS,p.stream().mapToDouble(q->q.s).min().orElseThrow());
                double hi=Math.min(nMaxS,p.stream().mapToDouble(q->q.s).max().orElseThrow());
                if(hi-lo<=.000001)continue;
                require(negative!=positive,"Negative and zero cells share one target object: "+context);
                require(SynapheiaMultifaceConnections.trimCellSurface(state,negative.face,subregion(negative))==negative
                                && SynapheiaMultifaceConnections.trimCellSurface(state,positive.face,subregion(positive))==positive,
                        "Negative cell selection leaked into cell zero: "+context);
                int s=(int)Math.floor((lo+hi)*.5);
                var lowerPhase=new SynapheiaCellGeometry.Cell(s,-1);var upperPhase=new SynapheiaCellGeometry.Cell(s,0);
                float plane=negative.face.getDirection()==Direction.AxisDirection.POSITIVE?1:0;
                Point boundary=negative.face.getAxis()==Direction.Axis.X?new Point(plane,0,(float)((lo+hi)*.5))
                        :new Point((float)((lo+hi)*.5),0,plane);
                require(lowerPhase.offsetY(negative.face)==-1 && upperPhase.offsetY(negative.face)==0,
                        "The negative world-cell offset was wrapped to cell zero: "+context);
                float lowerV=SynapheiaCellGeometry.v(negative.face,vertex(boundary),lowerPhase);
                float upperV=SynapheiaCellGeometry.v(negative.face,vertex(boundary),upperPhase);
                require(Math.abs(Math.abs(lowerV-upperV)-1)<.000001,
                        "The same world boundary did not retain opposite atlas edges in adjacent signed cells: "+context);
                signedCellPairs++;
            }
        }
    }
    private static float establishedBoundarySnap(double world) {
        double nearest=Math.rint(world);
        return (float)(Math.abs(world-nearest)<=.001 ? nearest : world);
    }
    private static boolean strictBoundary(Surface surface) {
        float boundary=surface.face.getDirection()==Direction.AxisDirection.POSITIVE?1:0;
        for(Point p:surface.points)if(Math.abs(coordinate(p,surface.face.getAxis().ordinal())-boundary)>.000001)return false;
        return true;
    }
    private static double surfaceArea(Surface surface) {
        double area = 0;
        for (int i = 1; i + 1 < surface.points.length; i++) {
            Point cross = surface.points[i].minus(surface.points[0]).cross(surface.points[i + 1].minus(surface.points[0]));
            area += Math.sqrt(cross.dot(cross)) / 2;
        }
        return area;
    }
    private static Surface subregion(Surface surface) {
        Point a=lerp(surface.points[0],surface.points[1],.25F),b=lerp(surface.points[0],surface.points[1],.75F);
        Point last = surface.points[surface.points.length - 1];
        Point d=lerp(last,surface.points[2],.25F),c=lerp(last,surface.points[2],.75F);
        return new Surface(lerp(a,d,.25F),lerp(b,c,.25F),lerp(b,c,.75F),lerp(a,d,.75F));
    }
    private static SpiralStairCtmGeometry.Vertex vertex(Point p){return new SpiralStairCtmGeometry.Vertex(p.x(),p.y(),p.z(),-1,0x00F000F0,false,0,0,0);}

    /** The real source emitter must clip every strip and preserve all six ordinary face paths. */
    private static void actualEmission() throws Exception {
        if (RendererAccess.INSTANCE.getRenderer() == null)
            RendererAccess.INSTANCE.registerRenderer(IndigoRenderer.INSTANCE);
        BlockState stair = stair("stairs").getDefaultState().with(StairsBlock.FACING, Direction.EAST)
                .with(StairsBlock.HALF, BlockHalf.BOTTOM);
        Block ramp = ramp();
        Identifier stairId = Registries.BLOCK.getId(stair.getBlock()), rampId = Registries.BLOCK.getId(ramp);
        var rule = rule(stairId, rampId);
        Field current = SynapheiaService.class.getDeclaredField("current"); current.setAccessible(true);
        Object previousSnapshot = current.get(null);
        Field shapeField = SynapheiaSlopeConnections.class.getDeclaredField("SHAPES"); shapeField.setAccessible(true);
        @SuppressWarnings("unchecked") var shapeCache = (AtomicReferenceArray<List<Surface>>)shapeField.get(null);
        Map<Integer,List<Surface>> savedShapes = new LinkedHashMap<>();
        Method select = SynapheiaRepeatBakedModel.class.getDeclaredMethod("selectOverlay", SynapheiaNeighbourCache.class,
                Map.class, BlockState.class, Direction.class, SynapheiaManifest.Rule.class, List.class);
        select.setAccessible(true);
        Class<?> capturedType = Class.forName(SynapheiaRepeatBakedModel.class.getName()+"$CapturedQuad");
        var capture = capturedType.getDeclaredConstructor(Direction.class,Direction.class,Direction.class,
                RenderMaterial.class,int.class,int.class,List.class,SynapheiaManifest.Rule.class); capture.setAccessible(true);
        Class<?> sourceType = Class.forName(SynapheiaRepeatBakedModel.class.getName()+"$SourceOverlay");
        var overlay = sourceType.getDeclaredConstructor(capturedType,SynapheiaCellGeometry.Cell.class,SynapheiaManifest.Rule.class,int.class);
        overlay.setAccessible(true);
        Method emit = SynapheiaRepeatBakedModel.class.getDeclaredMethod("emitSourceOverlay",QuadEmitter.class,
                SynapheiaNeighbourCache.class,Map.class,BlockState.class,BlockPos.class,sourceType); emit.setAccessible(true);
        try(var contents = new SpriteContents(new Identifier("erydon","mixed_trim_emission_probe"),new SpriteDimensions(16,16),
                new NativeImage(16,16,false),AnimationResourceMetadata.EMPTY)) {
            List<Sprite> sprites=IntStream.range(0,47).mapToObj(i -> (Sprite)new ProbeSprite(contents,i)).toList();
            var handles=new ReloadSpriteHandles.Builder<SynapheiaManifest.Rule,List<Sprite>>()
                    .bind(rule,rule.tiles(),()->sprites).build();
            var plan=SynapheiaBlockPlan.compile(stairId,List.of(rule));
            var snapshot=new SynapheiaService.Snapshot(SynapheiaService.current().generation(),Map.of(stairId,List.of(rule)),
                    Map.of(stairId,plan),0,1,"fixture",handles); current.set(null,snapshot);
            BakedModel wrapped=(BakedModel)Proxy.newProxyInstance(BakedModel.class.getClassLoader(),new Class<?>[]{BakedModel.class},
                    (proxy,method,args)->{if(method.getName().equals("getParticleSprite"))return sprites.get(0);throw new AssertionError("Unexpected model call "+method);});
            var renderer=new SynapheiaRepeatBakedModel(wrapped,new ModelIdentifier(stairId,""),plan,snapshot);
            // Isolated half-block fronts/risers and fractional treads receive a physical perimeter.
            // Other isolated planes retain their ordinary physical-mask path.
            for(Surface surface:SynapheiaMultifaceConnections.surfaces(stair)) {
                var vertices=vertices(surface,0,1);
                var cache=new SynapheiaNeighbourCache(pos->pos.equals(BlockPos.ORIGIN)?stair:Blocks.AIR.getDefaultState(),BlockPos.ORIGIN);
                Object selected=select.invoke(renderer,cache,new LinkedHashMap<>(),stair,surface.face,rule,vertices);
                boolean frontOrRiser=surface.face==stair.get(StairsBlock.FACING).getOpposite()
                        && Math.abs(Arrays.stream(surface.points).mapToDouble(Point::y).max().orElseThrow()
                        -Arrays.stream(surface.points).mapToDouble(Point::y).min().orElseThrow()-.5)<EPS;
                boolean fractionalTread=surface.face==Direction.UP
                        && (Arrays.stream(surface.points).mapToDouble(Point::x).max().orElseThrow()
                        -Arrays.stream(surface.points).mapToDouble(Point::x).min().orElseThrow()<1-EPS
                        || Arrays.stream(surface.points).mapToDouble(Point::z).max().orElseThrow()
                        -Arrays.stream(surface.points).mapToDouble(Point::z).min().orElseThrow()<1-EPS);
                if(frontOrRiser || fractionalTread) {
                    require(value(selected,"trimSurface")!=null,"Eligible isolated half-block front/riser/tread lost its perimeter: "+surface.face);
                    require((int)value(selected,"connectionMask")==255 && (int)value(selected,"tileIndex")==26,
                            "The isolated physical perimeter did not retain its border-free substrate");
                } else {
                    require(value(selected,"trimSurface")==null,"Another isolated stair face entered diagonal composition: "+surface.face);
                    int expected=SynapheiaRepeatBakedModel.surfaceConnectionMask(cache,stair,surface.face,rule,surface,(state,family)->List.of());
                    require((int)value(selected,"connectionMask")==expected,"Isolated six-face fallback mask changed: "+surface.face);
                }
                Object captured=capture.newInstance(surface.face,surface.face,surface.onBoundary(surface.face)?surface.face:null,
                        null,-1,713,vertices,null);
                Object source=overlay.newInstance(captured,new SynapheiaCellGeometry.Cell(0,0),rule,-1);
                var builder=RendererAccess.INSTANCE.getRenderer().meshBuilder();
                require(!SynapheiaMultifaceConnections.isInternalInlayRiser(stair, surface.face, vertices),
                        "A standard stair's half-block face was incorrectly suppressed as a quarter-step riser");
                require((int)emit.invoke(renderer,builder.getEmitter(),cache,new LinkedHashMap<>(),stair,BlockPos.ORIGIN,source)>0,
                        "Visible stair face emitted no overlay: "+surface.face);
                final int[] count={0}; builder.build().forEach(quad->{count[0]++;require(quad.tag()==713,"Fallback face lost its source tag");});
                require(count[0]>0,"Visible stair face emitted no mesh: "+surface.face);
                fallbackFaces++;
            }
            for(Direction face:Direction.Type.HORIZONTAL) {
                Direction rampFacing=null; List<Surface> rampSurfaces=null;
                for(Direction candidate:Direction.Type.HORIZONTAL) {
                    var mesh=rampMesh(candidate,BlockHalf.BOTTOM);
                    Surface side=mesh.stream().filter(s->s.face==face && s.onBoundary(face) && s.points.length==3).findFirst().orElse(null);
                    if(side!=null && Arrays.stream(side.points).anyMatch(p->Math.abs(project(face,p).s-1)<EPS && p.y()>.99)) {
                        rampFacing=candidate; rampSurfaces=mesh; break;
                    }
                }
                require(rampFacing!=null,"No real ramp orientation for "+face);
                BlockState slope=ramp.getDefaultState().with(SlopeBlock.FACING,rampFacing).with(SlopeBlock.HALF,BlockHalf.BOTTOM);
                int index=shapeIndex(slope);if(!savedShapes.containsKey(index))savedShapes.put(index,shapeCache.get(index));shapeCache.set(index,rampSurfaces);
                BlockPos neighbour=face.getAxis()==Direction.Axis.Z?new BlockPos(-1,0,0):new BlockPos(0,0,-1);
                var cache=new SynapheiaNeighbourCache(pos->pos.equals(BlockPos.ORIGIN)?stair
                        :pos.equals(neighbour)?slope:Blocks.AIR.getDefaultState(),BlockPos.ORIGIN);
                Map<Object,Object> selected=new LinkedHashMap<>();
                for(Surface surface:SynapheiaMultifaceConnections.surfaces(stair)) {
                    if(surface.face!=face || !surface.onBoundary(face))continue;
                    for(int strip=0;strip<2;strip++) {
                        var vertices=vertices(surface,strip*.5F,(strip+1)*.5F);
                        Object tile=select.invoke(renderer,cache,selected,stair,face,rule,vertices);
                        require(value(tile,"trimSurface")!=null,"Connected stair component did not enter mixed perimeter: "+face+"/"+strip);
                        require((int)value(tile,"tileIndex")==26,"Physical Trim must retain the connected interior tile");
                        Object captured=capture.newInstance(face,face,face,null,-1,719,vertices,null);
                        Object source=overlay.newInstance(captured,new SynapheiaCellGeometry.Cell(0,0),rule,-1);
                        var builder=RendererAccess.INSTANCE.getRenderer().meshBuilder();
                        require((int)emit.invoke(renderer,builder.getEmitter(),cache,selected,stair,BlockPos.ORIGIN,source)>0,
                                "Actual mixed source emitted no fragments");
                        double minS=vertices.stream().mapToDouble(v->project(face,v).s).min().orElseThrow();
                        double maxS=vertices.stream().mapToDouble(v->project(face,v).s).max().orElseThrow();
                        double minT=vertices.stream().mapToDouble(v->project(face,v).t).min().orElseThrow();
                        double maxT=vertices.stream().mapToDouble(v->project(face,v).t).max().orElseThrow();
                        final int[] ribbons={0},base={0};
                        builder.build().forEach(quad->{
                            float meanU=0;
                            for(int vertex=0;vertex<4;vertex++) {
                                meanU+=quad.u(vertex)/4;
                                P p=new P(face.getAxis()==Direction.Axis.X?quad.z(vertex):quad.x(vertex),quad.y(vertex));
                                require(p.s>=minS-EPS*4 && p.s<=maxS+EPS*4 && p.t>=minT-EPS*4 && p.t<=maxT+EPS*4,
                                        "Mixed ribbon leaked across another source strip: "+face+"/"+p);
                                require(quad.lightmap(vertex)==0x00F000F0,"Mixed ribbon lost source lighting");
                            }
                            int tileIndex=(int)Math.floor(meanU*47);
                            if(tileIndex==14)ribbons[0]++;else if(tileIndex==26)base[0]++;else throw new AssertionError("Unexpected mixed sprite "+tileIndex);
                            require(quad.tag()==719,"Mixed ribbon lost its source tag");
                        });
                        require(base[0]>0 && ribbons[0]>0,"Mixed source strip lost its own base or perimeter: "+face+"/"+strip);
                        emittedSources++;emittedRibbons+=ribbons[0];
                    }
                }
            }
        } finally {
            for(var saved:savedShapes.entrySet())shapeCache.set(saved.getKey(),saved.getValue());
            current.set(null,previousSnapshot);
        }
    }

    private static List<SpiralStairCtmGeometry.Vertex> vertices(Surface surface,float lo,float hi) {
        Point a=surface.points[0],b=surface.points[1],c=surface.points[2],d=surface.points[3];
        Point first=lerp(a,b,lo),second=lerp(a,b,hi),third=lerp(d,c,hi),fourth=lerp(d,c,lo);
        return List.of(first,second,third,fourth).stream().map(p->new SpiralStairCtmGeometry.Vertex(p.x(),p.y(),p.z(),-1,
                0x00F000F0,false,0,0,0)).toList();
    }
    private static Point lerp(Point a,Point b,float t){return new Point(a.x()+(b.x()-a.x())*t,a.y()+(b.y()-a.y())*t,a.z()+(b.z()-a.z())*t);}
    private static P project(Direction face,SpiralStairCtmGeometry.Vertex p){return new P(face.getAxis()==Direction.Axis.X?p.z():p.x(),face.getAxis()==Direction.Axis.Y?p.z():p.y());}
    private static Object value(Object record,String name)throws Exception{Method method=record.getClass().getDeclaredMethod(name);method.setAccessible(true);return method.invoke(record);}
    private static int shapeIndex(BlockState state){return ((((ErydonSlopeModelClassifier.Family.STANDARD.ordinal()*4+state.get(SlopeBlock.FACING).getHorizontal())*5+state.get(SlopeBlock.SHAPE).ordinal())*2+state.get(SlopeBlock.HALF).ordinal())*2);}
    private static final class ProbeSprite extends Sprite{ProbeSprite(SpriteContents contents,int index){super(new Identifier("erydon","mixed_trim_emission_atlas"),contents,16*47,16,index*16,0);}}

    private static void composition(Direction face, Surface target,
                                    List<SynapheiaDiagonalTrim.PlacedSurface> placed,
                                    List<List<P>> shapes, List<Segment> boundary, String context) {
        var pieces = SynapheiaDiagonalTrim.compose(face, target, placed);
        require(pieces == SynapheiaDiagonalTrim.compose(face, target, placed), "Composition cache not reused: " + context);
        require(pieces.size() <= 256, "Unbounded mixed perimeter geometry: " + context + "/" + pieces.size());
        List<P> targetPolygon = Arrays.stream(target.points).map(p -> project(face, p)).toList();
        for (var primitive : pieces) {
            require(primitive.size() == 4, "Non-quad POM primitive: " + context);
            for (var vertex : primitive) {
                require(Float.isFinite(vertex.x()) && Float.isFinite(vertex.y()) && Float.isFinite(vertex.z())
                        && vertex.u() >= -EPS && vertex.u() <= 1 + EPS
                        && vertex.v() >= -EPS && vertex.v() <= SynapheiaDiagonalTrim.RIBBON_WIDTH + EPS,
                        "Mixed ribbon left its atlas rectangle: " + context);
                require(inside(targetPolygon, project(face, vertex), EPS * 4), "Mixed ribbon left its target polygon: " + context + "/" + project(face, vertex) + "/" + targetPolygon);
            }
            List<SynapheiaDiagonalTrim.Vertex> unique = unique(primitive);
            require(unique.size() >= 3, "Degenerate mixed ribbon: " + context);
            Point normal = new Point(0,0,0);
            for(int fan=1;fan+1<unique.size();fan++) {
                normal = new Point(unique.get(fan).x()-unique.get(0).x(),unique.get(fan).y()-unique.get(0).y(),
                        unique.get(fan).z()-unique.get(0).z()).cross(new Point(unique.get(fan+1).x()-unique.get(0).x(),
                        unique.get(fan+1).y()-unique.get(0).y(),unique.get(fan+1).z()-unique.get(0).z()));
                if(normal.dot(normal)>1e-14F)break;
            }
            require(normal.x() * face.getOffsetX() + normal.y() * face.getOffsetY() + normal.z() * face.getOffsetZ() > 0,
                    "Mixed ribbon faces inward: " + context);
            for (P sample : stripeSamples(face, unique)) {
                require(insideAny(shapes, sample, EPS * 8), "Opaque Trim escaped the visible union: " + context);
                require(distance(boundary, sample) <= STRIPE * 1.5 + .001,
                        "Opaque Trim crosses an internal shared edge: " + context + "/" + sample);
                opaqueSamples++;
            }
        }
        for (Segment edge : boundary) {
            double length = edge.b.minus(edge.a).length();
            if (length < .5) continue;
            P midpoint = edge.a.plus(edge.b).times(.5);
            P delta = edge.b.minus(edge.a).times(1 / length);
            P n = new P(-delta.t, delta.s);
            if (!insideAny(shapes, midpoint.plus(n.times(.0001)), 0)) n = n.times(-1);
            P sample = midpoint.plus(n.times(STRIPE));
            if (!inside(targetPolygon, sample, -EPS) || Math.abs(distance(boundary, sample) - STRIPE) > .0005) continue;
            require(painted(face, pieces, sample), "Exposed perimeter lost its opaque stripe: " + context + "/" + sample);
            exposedSamples++;
        }
        compositions++;
    }

    private static void explicitJoinedAndGapControls() {
        for (Direction face : Direction.Type.HORIZONTAL) for (boolean inverted : new boolean[]{false, true}) {
            Surface lower = profile(face, mirrored(inverted, List.of(new P(0, 0), new P(1, 0), new P(1, .5), new P(0, .5))));
            Surface upper = profile(face, mirrored(inverted, List.of(new P(0, .5), new P(.5, .5), new P(.5, 1), new P(0, 1))));
            for (double height : new double[]{.5, 1}) {
                Surface ramp = profile(face, mirrored(inverted, List.of(new P(0, 0), new P(1, 0), new P(1, height))));
                var joined = List.of(placed(lower), placed(upper), shifted(face, ramp, -1));
                var gap = List.of(placed(lower), placed(upper), shifted(face, ramp, -2));
                P joinedEdge = new P(STRIPE, inverted ? .75 : .25);
                require(!painted(face, SynapheiaDiagonalTrim.compose(face, lower, joined), joinedEdge),
                        "Joined lower stair/ramp edge retained Trim: " + face + "/" + inverted + "/" + height);
                require(painted(face, SynapheiaDiagonalTrim.compose(face, lower, gap), joinedEdge),
                        "A real gap did not restore the stair border: " + face + "/" + inverted + "/" + height);
                P notch = new P(.75, inverted ? .5 + STRIPE : .5 - STRIPE);
                require(painted(face, SynapheiaDiagonalTrim.compose(face, lower, joined), notch),
                        "The inside stair corner lost its Trim: " + face + "/" + inverted);
                P top = new P(.25, inverted ? STRIPE : 1 - STRIPE);
                require(painted(face, SynapheiaDiagonalTrim.compose(face, upper, joined), top),
                        "The outside stair top lost its Trim: " + face + "/" + inverted);
            }
        }
    }

    private static void allFaceMasks(List<BlockState> stairs) {
        for (int rampProfile=0;rampProfile<3;rampProfile++) {
        Block block = ramp(rampProfile);
        EnumMap<Direction,Integer> profileFaces=new EnumMap<>(Direction.class);
        for (BlockState stair : stairs) for (Direction facing : Direction.Type.HORIZONTAL) for (BlockHalf half : BlockHalf.values()) {
            BlockState slope = block.getDefaultState().with(SlopeBlock.FACING, facing).with(SlopeBlock.HALF, half);
            List<Surface> ramp = rampMesh(facing, half, rampProfile);
            var rule = rule(Registries.BLOCK.getId(stair.getBlock()), Registries.BLOCK.getId(block));
            for (Surface source : SynapheiaMultifaceConnections.surfaces(stair)) for (int direction = 0; direction < 4; direction++) {
                var offset = SynapheiaRepeatBakedModel.tangentOffset(source.face, direction);
                var edge = independentEdge(source, offset);
                if (edge == null) continue;
                int covered = 0;
                for (int sample = 0; sample < 16; sample++) {
                    Point p = edge[0].shifted(-offset.x(), -offset.y(), -offset.z());
                    Point d = edge[1].minus(edge[0]);
                    p = new Point(p.x() + d.x() * (sample + .5F) / 16,
                            p.y() + d.y() * (sample + .5F) / 16, p.z() + d.z() * (sample + .5F) / 16);
                    if (joinedAt(source.face, p, ramp)) covered++;
                }
                if (covered != 0 && covered != 16) continue; // Partial contacts are pinned by the compositor's independent union oracle.
                BlockPos neighbour = new BlockPos(offset.x(), offset.y(), offset.z());
                var cache = new SynapheiaNeighbourCache(pos -> pos.equals(BlockPos.ORIGIN) ? stair
                        : pos.equals(neighbour) ? slope : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
                int actual = SynapheiaRepeatBakedModel.surfaceConnectionMask(cache, stair, source.face, rule, source,
                        (state, family) -> ramp);
                boolean joined = (actual & 1 << (direction * 2)) != 0;
                require(joined == (covered == 16), "Actual ramp/stair physical edge differs on " + source.face + "/" + facing + "/" + half
                        + "/" + Registries.BLOCK.getId(stair.getBlock()) + "/" + offset + " covered=" + covered + " mask=" + actual);
                if (joined) {
                    JOINED_FACES.merge(source.face, 1, Integer::sum);
                    profileFaces.merge(source.face,1,Integer::sum);
                    var boundary = rule(Registries.BLOCK.getId(stair.getBlock()));
                    int blocked = SynapheiaRepeatBakedModel.surfaceConnectionMask(cache, stair, source.face, boundary, source,
                            (state, family) -> ramp);
                    require((blocked & 1 << (direction * 2)) == 0, "Different material/rule bridged a mixed edge");
                    var air = new SynapheiaNeighbourCache(pos -> pos.equals(BlockPos.ORIGIN) ? stair
                            : Blocks.AIR.getDefaultState(), BlockPos.ORIGIN);
                    require(SynapheiaRepeatBakedModel.surfaceConnectionMask(air, stair, source.face, rule, source,
                            (state, family) -> ramp) == 0, "A gap bridged a mixed edge");
                    maskCases += 2;
                }
                maskCases++;
            }
        }
        for(Direction face:Direction.values())require(profileFaces.getOrDefault(face,0)>0,
                "Ramp profile "+rampProfile+" lacks a real stair connection on "+face);
        }
    }

    private static boolean joinedAt(Direction sourceFace, Point p, List<Surface> targets) {
        Point n = new Point(sourceFace.getOffsetX(), sourceFace.getOffsetY(), sourceFace.getOffsetZ());
        for (Surface target : targets) {
            Point normal = geometricNormal(target);
            float cross = normal.cross(n).dot(normal.cross(n));
            boolean parallel = cross < EPS * EPS;
            if (parallel && normal.dot(n) <= 0) continue;
            if (parallel) {
                if (Math.abs(p.minus(target.points[0]).dot(normal)) < EPS && inside(projected(target.face, target), project(target.face, p), EPS)) return true;
            } else if (target.sloped()) {
                for (int i = 0; i < target.points.length; i++) if (pointOnSegment(p, target.points[i], target.points[(i + 1) % target.points.length])) return true;
            }
        }
        return false;
    }

    private static Point geometricNormal(Surface surface) {
        Point normal = surface.points[1].minus(surface.points[0]).cross(surface.points[2].minus(surface.points[0]));
        if (normal.x() * surface.face.getOffsetX() + normal.y() * surface.face.getOffsetY() + normal.z() * surface.face.getOffsetZ() < 0)
            normal = new Point(-normal.x(), -normal.y(), -normal.z());
        float length = (float)Math.sqrt(normal.dot(normal));
        return new Point(normal.x()/length, normal.y()/length, normal.z()/length);
    }
    private static boolean pointOnSegment(Point p, Point a, Point b) {
        Point d = b.minus(a), q = p.minus(a); float length = d.dot(d);
        if (length < EPS * EPS) return q.dot(q) < EPS * EPS;
        Point cross = d.cross(q); float t = q.dot(d)/length;
        return cross.dot(cross) < EPS * EPS * length && t >= -EPS && t <= 1 + EPS;
    }
    private static Point[] independentEdge(Surface source, SynapheiaRepeatBakedModel.Offset direction) {
        int axis = direction.x() != 0 ? 0 : direction.y() != 0 ? 1 : 2;
        int sign = direction.x() + direction.y() + direction.z();
        float boundary = sign > 0 ? 1 : 0;
        for (int i = 0; i < source.points.length; i++) {
            Point a = source.points[i], b = source.points[(i+1)%source.points.length];
            if (Math.abs(coordinate(a, axis)-boundary)<EPS && Math.abs(coordinate(b, axis)-boundary)<EPS
                    && b.minus(a).dot(b.minus(a))>EPS*EPS) return new Point[]{a,b};
        }
        return null;
    }
    private static float coordinate(Point p, int axis) { return axis == 0 ? p.x() : axis == 1 ? p.y() : p.z(); }

    private static List<Surface> rampMesh(Direction facing, BlockHalf half) {
        return rampMesh(facing,half,0);
    }
    private static List<Surface> rampMesh(Direction facing, BlockHalf half, int profile) {
        int y = switch (facing) { case EAST -> 0; case SOUTH -> 90; case WEST -> 180; case NORTH -> 270; default -> throw new AssertionError(); };
        FixedSlopeRotation rotation = FixedSlopeRotation.of(half == BlockHalf.TOP ? 180 : 0, y);
        float high=profile==1?.5F:1,low=profile==2?.5F:0;
        List<Surface> result=new ArrayList<>(List.of(rotated(rotation, Direction.UP, new Point(0,high,0),new Point(0,high,1),new Point(1,low,1),new Point(1,low,0)),
                rotated(rotation, Direction.DOWN, new Point(0,0,0),new Point(1,0,0),new Point(1,0,1),new Point(0,0,1)),
                rotated(rotation, Direction.WEST, new Point(0,0,0),new Point(0,0,1),new Point(0,high,1),new Point(0,high,0))));
        for(Direction side:List.of(Direction.NORTH,Direction.SOUTH)) {
            float z=side==Direction.NORTH?0:1;
            result.add(low==0?rotated(rotation,side,new Point(0,0,z),new Point(1,0,z),new Point(0,high,z))
                    :rotated(rotation,side,new Point(0,0,z),new Point(1,0,z),new Point(1,low,z),new Point(0,high,z)));
        }
        if(low>0)result.add(rotated(rotation,Direction.EAST,new Point(1,0,0),new Point(1,low,0),new Point(1,low,1),new Point(1,0,1)));
        return List.copyOf(result);
    }
    private static Surface rotated(FixedSlopeRotation rotation, Direction face, Point... points) {
        return new Surface(rotation.mapFace(face), Arrays.stream(points).map(p -> new Point(rotation.positionX(p.x(),p.y(),p.z()),
                rotation.positionY(p.x(),p.y(),p.z()),rotation.positionZ(p.x(),p.y(),p.z()))).toArray(Point[]::new));
    }

    private static List<Segment> exposedBoundary(List<List<P>> polygons) {
        List<Segment> result = new ArrayList<>();
        for (List<P> polygon : polygons) for (int i = 0; i < polygon.size(); i++) {
            P a = polygon.get(i), b = polygon.get((i+1)%polygon.size()), d = b.minus(a);
            double length = d.length(); if (length < EPS) continue;
            TreeSet<Double> cuts = new TreeSet<>(List.of(0.0,1.0));
            for (List<P> other : polygons) for (int j = 0; j < other.size(); j++) {
                P c = other.get(j), e = other.get((j+1)%other.size()).minus(c);
                double cross = d.cross(e);
                if (Math.abs(cross) > 1e-9) {
                    double t = c.minus(a).cross(e)/cross, u = c.minus(a).cross(d)/cross;
                    if (t > 0 && t < 1 && u >= -EPS && u <= 1+EPS) cuts.add(t);
                } else if (Math.abs(d.cross(c.minus(a))) < 1e-8) {
                    for (P endpoint : List.of(c,c.plus(e))) { double t = endpoint.minus(a).dot(d)/(length*length); if (t>0 && t<1) cuts.add(t); }
                }
            }
            var positions = new ArrayList<>(cuts);
            for (int cut = 1; cut < positions.size(); cut++) {
                double lo = positions.get(cut-1), hi = positions.get(cut);
                if ((hi-lo)*length < EPS) continue;
                P midpoint = a.plus(d.times((lo+hi)/2)), n = new P(-d.t/length,d.s/length);
                boolean left = insideAny(polygons,midpoint.plus(n.times(.000001)),0);
                boolean right = insideAny(polygons,midpoint.plus(n.times(-.000001)),0);
                if (left != right) result.add(new Segment(a.plus(d.times(lo)),a.plus(d.times(hi))));
            }
        }
        return result;
    }
    private static double distance(List<Segment> boundary, P p) {
        double min = Double.POSITIVE_INFINITY;
        for (Segment edge : boundary) { P d = edge.b.minus(edge.a); double t=Math.max(0,Math.min(1,p.minus(edge.a).dot(d)/d.dot(d))); min=Math.min(min,p.minus(edge.a.plus(d.times(t))).length()); }
        return min;
    }
    private static boolean insideAny(List<List<P>> shapes, P p, double tolerance) { return shapes.stream().anyMatch(s -> inside(s,p,tolerance)); }
    private static boolean inside(List<P> polygon, P point, double tolerance) {
        boolean result = false;
        for (int i=0,j=polygon.size()-1;i<polygon.size();j=i++) {
            P a=polygon.get(j),b=polygon.get(i),d=b.minus(a);
            double length=d.length(), t=length<1e-12?0:point.minus(a).dot(d)/(length*length);
            if (tolerance >= 0 && point.minus(a).length() <= tolerance) return true;
            if(t>=0 && t<=1 && Math.abs(d.cross(point.minus(a))) <= Math.max(0,tolerance)*length && tolerance>=0) return true;
            if((a.t>point.t)!=(b.t>point.t) && point.s<(b.s-a.s)*(point.t-a.t)/(b.t-a.t)+a.s) result=!result;
        }
        return result;
    }
    private static List<SynapheiaDiagonalTrim.Vertex> unique(List<SynapheiaDiagonalTrim.Vertex> primitive) {
        List<SynapheiaDiagonalTrim.Vertex> points = new ArrayList<>();
        for(var p:primitive) if(points.stream().noneMatch(q -> Math.abs(p.x()-q.x())<EPS && Math.abs(p.y()-q.y())<EPS && Math.abs(p.z()-q.z())<EPS)) points.add(p);
        return points;
    }
    private static List<P> stripeSamples(Direction face,List<SynapheiaDiagonalTrim.Vertex> primitive) {
        List<P> samples=new ArrayList<>();
        for(int i=0;i<primitive.size();i++) {
            var a=primitive.get(i);var b=primitive.get((i+1)%primitive.size());
            if(Math.abs(b.v()-a.v())<EPS || STRIPE<Math.min(a.v(),b.v())-EPS || STRIPE>Math.max(a.v(),b.v())+EPS) continue;
            double t=(STRIPE-a.v())/(b.v()-a.v());
            P p=project(face,a),q=project(face,b);samples.add(p.plus(q.minus(p).times(t)));
        }
        if(samples.size()>1) { P sum=new P(0,0);for(P p:samples)sum=sum.plus(p);samples.add(sum.times(1.0/samples.size())); }
        return samples;
    }
    private static boolean painted(Direction face,List<List<SynapheiaDiagonalTrim.Vertex>> pieces,P p) {
        for(var piece:pieces) {
            var vertices=unique(piece);
            for(int i=1;i+1<vertices.size();i++) {
                var av=vertices.get(0);var bv=vertices.get(i);var cv=vertices.get(i+1);
                P a=project(face,av),b=project(face,bv),c=project(face,cv);
                double den=b.minus(a).cross(c.minus(a));if(Math.abs(den)<1e-10)continue;
                double v=p.minus(a).cross(c.minus(a))/den,w=b.minus(a).cross(p.minus(a))/den,u=1-v-w;
                if(u>=-EPS && v>=-EPS && w>=-EPS) { double textureV=u*av.v()+v*bv.v()+w*cv.v(); if(textureV>=6.0/64-EPS && textureV<=9.0/64+EPS)return true; }
            }
        }
        return false;
    }
    private static List<P> projected(Direction face,Surface surface) { return Arrays.stream(surface.points).map(p -> project(face,p)).toList(); }
    private static List<P> projected(Direction face,SynapheiaDiagonalTrim.PlacedSurface placed) { return Arrays.stream(placed.surface().points).map(p -> project(face,p.shifted(placed.x(),placed.y(),placed.z()))).toList(); }
    private static P project(Direction face,Point p) { return new P(face.getAxis()==Direction.Axis.X?p.z():p.x(),face.getAxis()==Direction.Axis.Y?p.z():p.y()); }
    private static P project(Direction face,SynapheiaDiagonalTrim.Vertex p) { return new P(face.getAxis()==Direction.Axis.X?p.z():p.x(),face.getAxis()==Direction.Axis.Y?p.z():p.y()); }
    private static Surface profile(Direction face,List<P> polygon) { float plane=face.getDirection()==Direction.AxisDirection.POSITIVE?1:0;return new Surface(face,polygon.stream().map(p -> face.getAxis()==Direction.Axis.X?new Point(plane,(float)p.t,(float)p.s):new Point((float)p.s,(float)p.t,plane)).toArray(Point[]::new)); }
    private static List<P> mirrored(boolean inverted,List<P> points) { return inverted?points.stream().map(p->new P(p.s,1-p.t)).toList():points; }
    private static SynapheiaDiagonalTrim.PlacedSurface placed(Surface surface) { return new SynapheiaDiagonalTrim.PlacedSurface(surface,0,0,0); }
    private static SynapheiaDiagonalTrim.PlacedSurface shifted(Direction face,Surface surface,int s) { return new SynapheiaDiagonalTrim.PlacedSurface(surface,face.getAxis()==Direction.Axis.Z?s:0,0,face.getAxis()==Direction.Axis.X?s:0); }
    private record P(double s,double t) { P plus(P p){return new P(s+p.s,t+p.t);}P minus(P p){return new P(s-p.s,t-p.t);}P times(double f){return new P(s*f,t*f);}double dot(P p){return s*p.s+t*p.t;}double cross(P p){return s*p.t-t*p.s;}double length(){return Math.hypot(s,t);} }
    private record Segment(P a,P b) { }

    private static Block stair(String form) {
        Identifier id=new Identifier("erydon","glacium_trim_bronze_"+form);Block block=Registries.BLOCK.get(id);
        if(block!=Blocks.AIR)return block;
        block=form.equals("stairs")?new StairsBlock(Blocks.STONE.getDefaultState(),Block.Settings.copy(Blocks.STONE))
                :form.endsWith("bottom")?new ShallowStairsBottomBlock(Blocks.STONE.getDefaultState(),Block.Settings.copy(Blocks.STONE))
                :new ShallowStairsTopBlock(Blocks.STONE.getDefaultState(),Block.Settings.copy(Blocks.STONE));
        Registry.register(Registries.BLOCK,id,block);block.getStateManager().getStates().forEach(BlockState::initShapeCache);return block;
    }
    private static Block ramp() { return ramp(0); }
    private static Block ramp(int profile) { Identifier id=new Identifier("erydon","glacium_trim_bronze_"+(profile==0?"slope":profile==1?"slope_shallow_lower":"slope_shallow_upper"));Block block=Registries.BLOCK.get(id);if(block!=Blocks.AIR)return block;block=Registry.register(Registries.BLOCK,id,profile==0?new SlopeBlock(Block.Settings.copy(Blocks.STONE)):new ShallowSlopeBlock(Block.Settings.copy(Blocks.STONE),profile==1?ShallowSlopeBlock.Variant.LOWER:ShallowSlopeBlock.Variant.UPPER));block.getStateManager().getStates().forEach(BlockState::initShapeCache);return block; }
    @SuppressWarnings({"rawtypes","unchecked"}) private static BlockState with(BlockState state,String name,String value) {Property property=state.getBlock().getStateManager().getProperty(name);return state.with(property,(Comparable)property.parse(value).orElseThrow());}
    private static SynapheiaManifest.Rule rule(Identifier... blocks) {return new SynapheiaManifest.Rule(new Identifier("erydon","mixed_trim_probe"),"fixture",SynapheiaManifest.Method.OVERLAY_CTM,IntStream.range(0,47).mapToObj(i->new Identifier("minecraft","optifine/ctm/overlay/trim/bronze/"+i)).toList(),Set.of(Direction.values()),Set.of(blocks),Set.of(),SynapheiaManifest.OverlayShape.SOURCE,SynapheiaManifest.OverlayConnection.RULE,false,20);}
    private static void require(boolean condition,String message) {if(!condition)throw new AssertionError(message);}
}
