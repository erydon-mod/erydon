package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import com.oliver.erydon.block.ShallowStairsBottomBlock;
import com.oliver.erydon.block.ShallowStairsTopBlock;
import com.oliver.erydon.block.SlopeBlock;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.material.RenderMaterial;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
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
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.lang.reflect.Proxy;
import java.awt.image.BufferedImage;
import javax.imageio.ImageIO;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.EnumMap;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeSet;
import java.util.concurrent.atomic.AtomicReferenceArray;
import java.util.stream.IntStream;

import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Point;
import static com.oliver.erydon.client.model.SynapheiaSlopeConnections.Surface;

/** World-cell perimeter and folded-back regressions for every inlay motif, without a game window. */
final class SynapheiaInlayShallowJoinLaunchChecks {
    private static final double EPS = .00001;
    private static final String[] MOTIFS = {"trim", "guilloche", "quatrefoil", "rosette"};
    private static final String[] METALS = {"bronze", "silver"};
    private static final Map<Key, List<Box>> AUTHORED = new HashMap<>();
    private static final Map<String, String> MODEL_GEOMETRY = new HashMap<>();
    private static final EnumMap<Direction, Integer> FACES = new EnumMap<>(Direction.class);
    private static final int[] TILE_CARDINALS = tileCardinals();
    private static final Map<String, BufferedImage[]> TRIM_MASKS = new HashMap<>();
    private static int layouts, sourceCalls, emittedQuads, checkedEdges, joinedEdges, boundaryEdges, ownContinuations, projectedSteps, bareRisers, floatingBoundaries, foldedCases;
    private static int ownerBoundaryRisers, flightSideSources, leadingFrontSources, rearPerimeterSources, treadPerimeterSources, flightBoundarySamples, flightQuarterStepSamples, flightOpaqueSamples, retainedFlightControls;

    private SynapheiaInlayShallowJoinLaunchChecks() { }

    static void run() throws Exception {
        readAuthoredFixtures();
        readTrimMasks();
        if (RendererAccess.INSTANCE.getRenderer() == null)
            RendererAccess.INSTANCE.registerRenderer(IndigoRenderer.INSTANCE);
        try (Harness harness = new Harness()) {
            for (String motif : MOTIFS) for (String metal : METALS) {
                Family family = family(motif, metal);
                verifyAuthoredModelSharing(family);
                for (Direction facing : Direction.Type.HORIZONTAL) {
                    for (var shape : StairShape.values()) {
                        underside(harness, family, facing, shape, false);
                        underside(harness, family, facing, shape, true);
                    }
                    for (int layout = 0; layout < 4; layout++) {
                        List<Owner> owners = flight(family, facing, layout, false, false);
                        checkScene(harness, family, owners, motif + "/" + metal + "/" + facing + "/layout=" + layout);
                    }
                    checkScene(harness, family, flight(family, facing, 3, true, false), motif + "/" + metal + "/" + facing + "/real-gaps");
                    checkScene(harness, family, flight(family, facing, 2, false, true), motif + "/" + metal + "/" + facing + "/untrimmed-control");
                    checkScene(harness, family, flight(family, facing, 4, false, false), motif + "/" + metal + "/" + facing + "/floating-height-gap");
                    ownerBoundaryControls(harness, family, facing);
                }
                foldedBacks(harness, family);
            }
        }
        for (Direction face : Direction.values()) require(FACES.getOrDefault(face, 0) > 0, "No real source-cell edge checks for " + face);
        require(layouts == 224 && ownContinuations > 0 && joinedEdges > 0 && boundaryEdges > 0 && projectedSteps > 0 && bareRisers > 0 && floatingBoundaries > 0 && foldedCases > 0
                        && ownerBoundaryRisers > 0 && flightSideSources > 0 && flightBoundarySamples > 0 && flightQuarterStepSamples > 0
                        && flightOpaqueSamples > 0 && retainedFlightControls > 0 && leadingFrontSources > 0 && rearPerimeterSources > 0
                        && treadPerimeterSources > 0,
                "Inlay shallow regression matrix incomplete");
        System.out.println("ERYDON_INLAY_SHALLOW_JOINS_OK layouts=" + layouts + " source_calls=" + sourceCalls
                + " emitted_quads=" + emittedQuads + " world_cell_edges=" + checkedEdges + " joined_edges=" + joinedEdges
                + " retained_boundaries=" + boundaryEdges + " own_negative_cell_continuations=" + ownContinuations
                + " projected_tread_steps=" + projectedSteps + " bare_risers=" + bareRisers
                + " floating_gap_boundaries=" + floatingBoundaries
                + " owner_boundary_bare_risers=" + ownerBoundaryRisers + " flight_side_sources=" + flightSideSources
                + " leading_front_sources=" + leadingFrontSources
                + " rear_perimeter_sources=" + rearPerimeterSources
                + " individual_shallow_tread_perimeter_sources=" + treadPerimeterSources
                + " flight_boundary_samples=" + flightBoundarySamples + " flight_opaque_samples=" + flightOpaqueSamples
                + " opaque_quarter_step_samples=" + flightQuarterStepSamples
                + " retained_flight_controls=" + retainedFlightControls
                + " folded_back_cases=" + foldedCases + " faces=" + FACES
                + " (Trim, Guilloche, Quatrefoil and Rosette; both metals; four facings; two- and four-wide flights)");
    }

    /** Real emitted base UVs must span a single cell, even when the physical surface bends. */
    private static void underside(Harness harness, Family family, Direction facing, StairShape shape, boolean upper)
            throws Exception {
        Direction face = Direction.DOWN;
        BlockState state = family.block(upper ? "stairs_shallow_top" : "stairs_shallow_bottom").getDefaultState()
                .with(StairsBlock.FACING, facing).with(StairsBlock.SHAPE, shape);
        var parts = SynapheiaMultifaceConnections.cellSurfaces(state).stream().filter(p -> p.face == face).toList();
        require(parts.size() == (shape == StairShape.STRAIGHT ? 1 : 2), "Fragmented stair underside " + state);
        var rule = family.rule();
        var renderer = harness.renderer(state, rule);
        var cell = new SynapheiaCellGeometry.Cell(0, 0);
        // One matching neighbour at a time, and a fully open control. At a
        // turn a neighbour need only touch one of the two physical triangles.
        for (int side = -1; side < 4; side++) {
            Map<BlockPos, BlockState> scene = new HashMap<>();
            scene.put(BlockPos.ORIGIN, state);
            if (side >= 0) {
                var offset = SynapheiaRepeatBakedModel.tangentOffset(face, side);
                var edge = parts.stream().map(p -> p.boundary(offset)).filter(java.util.Objects::nonNull)
                        .findFirst().orElseThrow();
                Direction direction = Direction.fromVector(offset.x(), 0, offset.z());
                boolean up = upper;
                int dy = 0;
                if (edge.a().y() == edge.b().y()) {
                    boolean high = edge.a().y() > (upper ? .25 : -.25);
                    if (!high) direction = direction.getOpposite();
                    up = !upper;
                    dy = high ? (upper ? 1 : 0) : (upper ? 0 : -1);
                } else {
                    Point d = edge.b().minus(edge.a());
                    int sign = d.y() > 0 ? 1 : -1;
                    direction = Direction.fromVector(sign * (int)d.x(), 0, sign * (int)d.z());
                }
                var next = family.block(up ? "stairs_shallow_top" : "stairs_shallow_bottom").getDefaultState()
                        .with(StairsBlock.FACING, direction);
                scene.put(new BlockPos(offset.x(), dy, offset.z()), next);
            }
            var cache = new SynapheiaNeighbourCache(pos -> scene.getOrDefault(pos, Blocks.AIR.getDefaultState()), BlockPos.ORIGIN);
            var selected = new LinkedHashMap<>();
            int expected = side < 0 ? 0 : 1 << (side * 2);
            for (Surface part : parts) {
                List<SpiralStairCtmGeometry.Vertex> vertices = new ArrayList<>();
                for (Point point : part.points) vertices.add(new SpiralStairCtmGeometry.Vertex(
                        point.x(), point.y(), point.z(), -1, 0x00F000F0, false, 0, 0, 0));
                if (vertices.size() == 3) vertices.add(vertices.get(0));
                var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
                var source = harness.source(face, vertices, cell, rule, 829);
                harness.emit.invoke(renderer, builder.getEmitter(), cache, selected, state, BlockPos.ORIGIN, source);
                int[] count = {0};
                builder.build().forEach(quad -> {
                    count[0]++;
                    int tile = (int)Math.floor((quad.u(0) + quad.u(1) + quad.u(2) + quad.u(3)) * 47 / 4);
                    require(TILE_CARDINALS[tile] == expected, "Underside restarted at " + state
                            + " expected=" + expected + " actual=" + TILE_CARDINALS[tile]);
                    for (int i = 0; i < vertices.size(); i++) {
                        require(Math.abs(quad.u(i) * 47 - tile - SynapheiaCellGeometry.u(face, vertices.get(i), cell)) < .0001
                                && Math.abs(quad.v(i) - SynapheiaCellGeometry.v(face, vertices.get(i), cell)) < .0001,
                                "Underside UV phase changed on " + state);
                    }
                });
                require(count[0] == 1, "Missing or duplicate underside " + state);
                FACES.merge(face, 1, Integer::sum);
            }
            require(selected.size() == 1, "Bend did not share a single texture selection " + state);
        }
    }

    private static void checkScene(Harness harness, Family family, List<Owner> owners, String context) throws Exception {
        Set<Identifier> matching = family.ids();
        var rule=family.rule();
        for (Owner owner : owners) {
            if (!matching.contains(id(owner.state))) continue;
            var renderer = harness.renderer(owner.state, rule);
            var cache = new SynapheiaNeighbourCache(pos -> owners.stream().filter(o -> o.pos.equals(pos)).findFirst()
                    .map(o -> o.state).orElse(Blocks.AIR.getDefaultState()), owner.pos);
            Map<Object,Object> selected = new LinkedHashMap<>();
            flightUnderside(harness, renderer, cache, rule, owners, owner, context);
            for (Patch patch : exposedPatches(owner, owners)) {
                Object source = harness.source(patch, rule, 811);
                var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
                int fragments = (int)harness.emit.invoke(renderer, builder.getEmitter(), cache, selected, owner.state, owner.pos, source);
                boolean internalRiser=patch.face.getAxis()!=Direction.Axis.Y && Math.abs(patch.plane)>EPS && Math.abs(patch.plane-1)>EPS;
                boolean flightRiser=flightFrontRiser(owners,matching,owner,patch);
                if(internalRiser || flightRiser) {
                    final int[] count={0};builder.build().forEach(quad->count[0]++);
                    require(count[0]==0,"A connected stair riser still carries an inlay/PBR overlay: "+context+"/owner="+owner.pos+"/"+patch.face
                            +"/plane="+patch.plane+"/height="+(owner.pos.getY()+patch.minT)+".."+(owner.pos.getY()+patch.maxT));
                    bareRisers++;if(flightRiser)ownerBoundaryRisers++;continue;
                }
                require(fragments > 0, "Visible native face emitted no overlay: " + context + "/" + patch.face);
                boolean nativeHalfBoundary=halfBlockBoundary(owners,owner,patch);
                // Front and rear span 12/16 and 8/16 respectively. A neighbour
                // can clip the front to a smaller exposed band with ordinary CTM.
                boolean leadingFront=nativeHalfBoundary && patch.face==owner.state.get(StairsBlock.FACING).getOpposite()
                        && owners.stream().noneMatch(o -> o.pos.equals(owner.pos.offset(patch.face)));
                boolean slabRear=nativeHalfBoundary && patch.face==owner.state.get(StairsBlock.FACING);
                boolean fractionalTread=patch.face==Direction.UP && halfBlockSection(owners,owner,patch);
                if(family.motif.equals("trim") && (flightSide(owners,matching,owner,patch) || leadingFront || slabRear || fractionalTread)) {
                    Object chosen=harness.select.invoke(renderer,cache,selected,owner.state,patch.face,rule,patch.vertices());
                    require(value(chosen,"trimSurface")!=null,"An eligible shallow face retained rectangular-cell borders: "+context+"/"+patch.face+"/"+owner.pos);
                    checkFlightSide(builder.build(),family,owners,owner,patch,context);
                    sourceCalls++;if(fractionalTread)treadPerimeterSources++;else if(leadingFront)leadingFrontSources++;
                    else if(slabRear)rearPerimeterSources++;else flightSideSources++;continue;
                }
                final int[] count = {0};
                builder.build().forEach(quad -> {
                    count[0]++;
                    float meanU = 0;
                    double minS = Double.POSITIVE_INFINITY, maxS = Double.NEGATIVE_INFINITY;
                    double minT = Double.POSITIVE_INFINITY, maxT = Double.NEGATIVE_INFINITY;
                    for (int v = 0; v < 4; v++) {
                        meanU += quad.u(v)/4;
                        double s = component(quad.x(v),quad.y(v),quad.z(v),sAxis(patch.face));
                        double t = component(quad.x(v),quad.y(v),quad.z(v),tAxis(patch.face));
                        minS = Math.min(minS,s); maxS = Math.max(maxS,s); minT = Math.min(minT,t); maxT = Math.max(maxT,t);
                        require(s >= patch.minS-EPS*4 && s <= patch.maxS+EPS*4 && t >= patch.minT-EPS*4 && t <= patch.maxT+EPS*4,
                                "Overlay escaped the authored source face: " + context + "/" + patch.face);
                    }
                    require(quad.tag() == 811, "Inlay overlay lost its source tag");
                    int tile = (int)Math.floor(meanU*47);
                    require(tile >= 0 && tile < 47, "Invalid inlay sprite selection " + tile);
                    int cardinals = TILE_CARDINALS[tile];
                    for (int direction = 0; direction < 4; direction++) {
                        var tangent = SynapheiaRepeatBakedModel.tangentOffset(patch.face,direction);
                        boolean alongS = axis(tangent) == sAxis(patch.face);
                        boolean positive = tangent.x()+tangent.y()+tangent.z() > 0;
                        double boundary = (alongS ? patch.cellS : patch.cellT) + (positive ? 1 : 0);
                        double actualBoundary = alongS ? positive ? maxS : minS : positive ? maxT : minT;
                        if (Math.abs(actualBoundary-boundary) > EPS*4) continue;
                        // A triangle may touch the cell at one point. Sample only the
                        // real edge, excluding the empty part of its bounding box.
                        double start = Double.POSITIVE_INFINITY, end = Double.NEGATIVE_INFINITY;
                        for (int v = 0; v < 4; v++) {
                            double s = component(quad.x(v),quad.y(v),quad.z(v),sAxis(patch.face));
                            double t = component(quad.x(v),quad.y(v),quad.z(v),tAxis(patch.face));
                            if (Math.abs((alongS ? s : t) - boundary) > EPS*4) continue;
                            start = Math.min(start, alongS ? t : s);
                            end = Math.max(end, alongS ? t : s);
                        }
                        if (end - start < EPS) continue;
                        int covered = 0, own = 0, projected = 0;
                        for (int sample = 0; sample < 16; sample++) {
                            double coordinate = start+(end-start)*(sample+.5)/16;
                            double s = alongS ? boundary : coordinate;
                            double t = alongS ? coordinate : boundary;
                            V point = worldPoint(owner,patch.face,patch.plane,s,t).plus(new V(tangent.x(),tangent.y(),tangent.z()).times(.0002));
                            V inner = point.minus(normal(patch.face).times(.0002));
                            V outer = point.plus(normal(patch.face).times(.0002));
                            boolean coplanar=solid(owners,inner,matching) && !solid(owners,outer,null);
                            boolean stepped=patch.face.getAxis()==Direction.Axis.Y && projectedTreadJoin(owners,matching,owner,patch,
                                    worldPoint(owner,patch.face,patch.plane,s,t),tangent);
                            if (coplanar || stepped) {
                                covered++;
                                if (owner.contains(inner)) own++;
                                if(stepped && !coplanar)projected++;
                            }
                        }
                        require(covered == 0 || covered == 16, "A partial world-cell edge was not split before selection: " + context
                                + "/" + patch.face + "/" + owner.pos + "/" + tangent + "/" + start + ".." + end + " count=" + covered);
                        boolean expected = covered == 16;
                        if(context.endsWith("/floating-height-gap") && patch.face.getAxis()==Direction.Axis.Y) {
                            Direction flightDirection=owner.state.get(StairsBlock.FACING);
                            boolean alongFlight=tangent.x()*flightDirection.getOffsetX()+tangent.z()*flightDirection.getOffsetZ()!=0;
                            boolean nextRow=owners.stream().anyMatch(o->o.pos.getX()==owner.pos.getX()+tangent.x()
                                    && o.pos.getZ()==owner.pos.getZ()+tangent.z() && o.pos.getY()!=owner.pos.getY());
                            if(alongFlight && nextRow) {
                                require(!expected,"The independent authored volumes do not have the intended floating gap");
                                floatingBoundaries++;
                            }
                        }
                        boolean actual = (cardinals & 1 << (direction*2)) != 0;
                        require(actual == expected, "Inlay border restarts or bridges at a real world-cell edge: " + context
                                + "/owner=" + owner.pos + "/" + patch.face + "/cell=" + patch.cellS + "," + patch.cellT
                                + "/plane=" + patch.plane + "/sourceRange=" + patch.minS + ".." + patch.maxS + "," + patch.minT + ".." + patch.maxT
                                + "/emittedRange=" + minS + ".." + maxS + "," + minT + ".." + maxT
                                + "/edge=" + tangent + "/tile=" + tile + " expectedJoined=" + expected);
                        checkedEdges++; FACES.merge(patch.face,1,Integer::sum);
                        if(expected) { joinedEdges++; if(own==16)ownContinuations++;if(projected==16)projectedSteps++; } else boundaryEdges++;
                    }
                });
                require(count[0] > 0, "Visible source face emitted an empty mesh: " + context);
                sourceCalls++; emittedQuads += count[0];
            }
        }
        layouts++;
    }

    /** The X/Z tile must also continue diagonally through the middle of a complete 2x2 run. */
    private static void flightUnderside(Harness harness, SynapheiaRepeatBakedModel renderer,
            SynapheiaNeighbourCache cache, SynapheiaManifest.Rule rule, List<Owner> scene, Owner owner,
            String context) throws Exception {
        List<SpiralStairCtmGeometry.Vertex> vertices = new ArrayList<>();
        for (int[] p : new int[][]{{0,0},{1,0},{1,1},{0,1}}) vertices.add(new SpiralStairCtmGeometry.Vertex(
                p[0], (float)owner.base(p[0], p[1]), p[1], -1, 0x00F000F0, false, 0, 0, 0));
        int expected = 0;
        for (int side = 0; side < 4; side++) {
            var offset = SynapheiaRepeatBakedModel.tangentOffset(Direction.DOWN, side);
            if (levelBase(scene, owner, rule, offset.x(), offset.z())) expected |= 1 << (2*side);
        }
        for (int side = 0; side < 4; side++) {
            int next = (side + 1) & 3;
            if ((expected & (1 << (2*side))) == 0 || (expected & (1 << (2*next))) == 0) continue;
            var a = SynapheiaRepeatBakedModel.tangentOffset(Direction.DOWN, side);
            var b = SynapheiaRepeatBakedModel.tangentOffset(Direction.DOWN, next);
            if (levelBase(scene, owner, rule, a.x() + b.x(), a.z() + b.z())) expected |= 2 << (2*side);
        }
        var tile = harness.select.invoke(renderer, cache, new LinkedHashMap<>(), owner.state, Direction.DOWN, rule, vertices);
        int actual = (int)value(tile, "connectionMask");
        require(actual == expected, "Underside seam or false continuation " + context + " " + owner.pos
                + ": expected=" + expected + ", actual=" + actual);
    }

    private static boolean levelBase(List<Owner> scene, Owner owner, SynapheiaManifest.Rule rule, int dx, int dz) {
        double sourceHeight = owner.pos.getY() + owner.base(.5 + .5*dx, .5 + .5*dz);
        for (Owner other : scene) {
            if (other.pos.getX() != owner.pos.getX()+dx || other.pos.getZ() != owner.pos.getZ()+dz
                    || !rule.blocks().contains(id(other.state))) continue;
            double targetHeight = other.pos.getY() + other.base(.5 - .5*dx, .5 - .5*dz);
            if (Math.abs(sourceHeight - targetHeight) < EPS) return true;
        }
        return false;
    }

    /** Authored front/back columns prove the quarter-step contact independently of renderer masks. */
    private static FlightPair connectedFlight(List<Owner> scene,Set<Identifier> matching,Owner source) {
        if(!shallow(source.state) || source.state.get(StairsBlock.SHAPE)!=StairShape.STRAIGHT)return null;
        Direction facing=source.state.get(StairsBlock.FACING);
        for(Owner other:scene) {
            if(other==source || !matching.contains(id(other.state)) || !shallow(other.state)
                    || other.state.get(StairsBlock.SHAPE)!=StairShape.STRAIGHT || other.state.get(StairsBlock.FACING)!=facing)continue;
            int dx=other.pos.getX()-source.pos.getX(),dz=other.pos.getZ()-source.pos.getZ();
            int along=dx*facing.getOffsetX()+dz*facing.getOffsetZ();
            if(Math.abs(along)!=1 || dx!=along*facing.getOffsetX() || dz!=along*facing.getOffsetZ())continue;
            Owner near=along>0?source:other,far=along>0?other:source;
            boolean upper=id(near.state).getPath().endsWith("_stairs_shallow_top");
            if(upper==id(far.state).getPath().endsWith("_stairs_shallow_top")
                    || far.pos.getY()-near.pos.getY()!=(upper?1:0))continue;
            double x=near.pos.getX()+.5+facing.getOffsetX()*.5,z=near.pos.getZ()+.5+facing.getOffsetZ()*.5;
            var a=column(List.of(near),matching,x-facing.getOffsetX()*.0002,z-facing.getOffsetZ()*.0002);
            var b=column(List.of(far),matching,x+facing.getOffsetX()*.0002,z+facing.getOffsetZ()*.0002);
            if(a.size()!=1 || b.size()!=1)continue;
            Interval before=a.get(0),after=b.get(0);
            if(Math.min(before.high,after.high)-Math.max(before.low,after.low)<=EPS
                    || Math.abs(after.high-before.high-.25)>EPS)continue;
            return new FlightPair(near,far,before.high,after.high);
        }
        return null;
    }
    private static boolean shallow(BlockState state) {
        String path=id(state).getPath();
        return state.getBlock() instanceof StairsBlock && (path.endsWith("_stairs_shallow_bottom") || path.endsWith("_stairs_shallow_top"));
    }
    private static boolean flightFrontRiser(List<Owner> scene,Set<Identifier> matching,Owner owner,Patch patch) {
        if(patch.face.getAxis()==Direction.Axis.Y || patch.face!=owner.state.get(StairsBlock.FACING).getOpposite())return false;
        FlightPair pair=connectedFlight(scene,matching,owner);
        if(pair==null || pair.far!=owner)return false;
        double low=owner.pos.getY()+patch.minT,high=owner.pos.getY()+patch.maxT;
        return low>=pair.lowerTread-EPS && high<=pair.upperTread+EPS && high-low>EPS;
    }
    private static boolean flightSide(List<Owner> scene,Set<Identifier> matching,Owner owner,Patch patch) {
        return patch.face.getAxis()!=Direction.Axis.Y && patch.face.getAxis()!=owner.state.get(StairsBlock.FACING).getAxis()
                && connectedFlight(scene,matching,owner)!=null;
    }

    /** Merge actual visible front/back sections across authored and texture-cell cuts. */
    private static boolean halfBlockBoundary(List<Owner> scene,Owner owner,Patch source) {
        Direction facing=owner.state.get(StairsBlock.FACING);
        if(source.face.getAxis()==Direction.Axis.Y || source.face!=facing && source.face!=facing.getOpposite()
                || Math.abs(source.plane)>EPS && Math.abs(source.plane-1)>EPS)return false;
        return halfBlockSection(scene,owner,source);
    }
    private static boolean halfBlockSection(List<Owner> scene,Owner owner,Patch source) {
        double centreS=(source.minS+source.maxS)/2,centreT=(source.minT+source.maxT)/2;
        List<Interval> widths=new ArrayList<>(),heights=new ArrayList<>();
        for(Patch part:exposedPatches(owner,scene)) {
            if(part.face!=source.face || Math.abs(part.plane-source.plane)>EPS)continue;
            if(centreT>=part.minT-EPS && centreT<=part.maxT+EPS)widths.add(new Interval(part.minS,part.maxS));
            if(centreS>=part.minS-EPS && centreS<=part.maxS+EPS)heights.add(new Interval(part.minT,part.maxT));
        }
        return contiguousLength(widths,centreS)>=.5-.0001 && contiguousLength(heights,centreT)>=.5-.0001;
    }
    private static double contiguousLength(List<Interval> intervals,double centre) {
        intervals.sort((a,b)->Double.compare(a.low,b.low));
        double lo=Double.NaN,hi=Double.NaN;
        for(Interval interval:intervals) {
            if(Double.isNaN(lo) || interval.low>hi+EPS) {
                if(!Double.isNaN(lo) && centre>=lo-EPS && centre<=hi+EPS)return hi-lo;
                lo=interval.low;hi=interval.high;
            } else hi=Math.max(hi,interval.high);
        }
        return !Double.isNaN(lo) && centre>=lo-EPS && centre<=hi+EPS?hi-lo:0;
    }
    private record FlightPair(Owner near,Owner far,double lowerTread,double upperTread) { }

    /** The same native front strip is decorated again when its complementary flight is absent. */
    private static void ownerBoundaryControls(Harness harness,Family family,Direction facing)throws Exception {
        List<Owner> scene=flight(family,facing,3,false,false);
        for(Owner owner:scene) {
            FlightPair pair=connectedFlight(scene,family.ids(),owner);
            if(pair==null || pair.far!=owner)continue;
            Family otherMetal=family(family.motif,family.metal.equals("bronze")?"silver":"bronze");
            Family otherMotif=family(family.motif.equals("trim")?"guilloche":"trim",family.metal);
            Owner metalBoundary=new Owner(pair.near.pos,state(otherMetal.block("stairs_shallow_top"),facing,BlockHalf.BOTTOM),pair.near.boxes);
            Owner motifBoundary=new Owner(pair.near.pos,state(otherMotif.block("stairs_shallow_top"),facing,BlockHalf.BOTTOM),pair.near.boxes);
            List<List<Owner>> controls=List.of(List.of(owner),
                    List.of(owner,new Owner(pair.near.pos.offset(facing.getOpposite()),pair.near.state,pair.near.boxes)),
                    List.of(owner,new Owner(pair.near.pos.down(),pair.near.state,pair.near.boxes)),
                    List.of(owner,metalBoundary),List.of(owner,motifBoundary));
            boolean found=false;
            for(Patch patch:exposedPatches(owner,scene))if(flightFrontRiser(scene,family.ids(),owner,patch)) {
                found=true;
                for(int control=0;control<controls.size();control++) {
                    List<Owner> isolated=controls.get(control);
                    require(!flightFrontRiser(isolated,family.ids(),owner,patch),"Negative control still forms an authored quarter-step flight");
                    assertDecorated(harness,family,isolated,owner,patch,"front control="+control+"/"+facing);
                }
            }
            require(found,"FL3 omitted its exposed owner-boundary front riser: "+facing);
            for(Patch patch:exposedPatches(owner,scene))if(rearOrBase(patch,facing))
                assertDecorated(harness,family,scene,owner,patch,"preserved full rear/base/"+facing);
            for(Patch patch:exposedPatches(owner,List.of(owner)))if(rearOrBase(patch,facing))
                assertDecorated(harness,family,List.of(owner),owner,patch,"preserved isolated rear/base/"+facing);
        }
    }
    private static boolean rearOrBase(Patch patch,Direction facing) {
        double rear=facing.getDirection()==Direction.AxisDirection.POSITIVE?1:0;
        return patch.face==Direction.DOWN || (patch.face==facing && Math.abs(patch.plane-rear)<EPS);
    }
    private static void assertDecorated(Harness harness,Family family,List<Owner> scene,Owner owner,Patch patch,String context)throws Exception {
        var cache=new SynapheiaNeighbourCache(pos->scene.stream().filter(o->o.pos.equals(pos)).findFirst().map(o->o.state).orElse(Blocks.AIR.getDefaultState()),owner.pos);
        var rule=family.rule();var renderer=harness.renderer(owner.state,rule);var builder=RendererAccess.INSTANCE.getRenderer().meshBuilder();
        int count=(int)harness.emit.invoke(renderer,builder.getEmitter(),cache,new LinkedHashMap<>(),owner.state,owner.pos,harness.source(patch,rule,827));
        final int[] emitted={0};builder.build().forEach(quad->{require(quad.tag()==827,"Preserved face lost its source tag");emitted[0]++;});
        require(count>0 && emitted[0]>0,"Contextual flight suppression removed a legitimate exterior inlay: "+family.motif+"/"+family.metal+"/"+context+"/"+patch.face);
        retainedFlightControls++;
    }

    private static void readTrimMasks()throws Exception {
        Path root=Path.of(System.getProperty("erydon.trim.sourceRoot","."));
        for(String metal:METALS) {
            BufferedImage[] masks=new BufferedImage[47];
            for(int tile:new int[]{14,26}) {
                masks[tile]=ImageIO.read(root.resolve("src/main/resources/assets/minecraft/textures/optifine/ctm/overlay/trim/"+metal+"/"+tile+".png").toFile());
                require(masks[tile]!=null && masks[tile].getWidth()==64 && masks[tile].getHeight()==64,"Unexpected native Trim mask dimensions");
            }
            for(int y=0;y<64;y++)for(int x=0;x<64;x++)require((masks[26].getRGB(x,y)>>>24)==0,"The supposed blank substrate tile has visible Trim");
            TRIM_MASKS.put(metal,masks);
        }
    }

    /** Emitted UVs are sampled against native PNG alpha; source-cell masks alone cannot prove this contour. */
    private static void checkFlightSide(Mesh mesh,Family family,List<Owner> scene,Owner owner,Patch patch,String context) {
        List<PaintQuad> painted=new ArrayList<>();
        mesh.forEach(quad->{
            double meanU=0;for(int i=0;i<4;i++)meanU+=quad.u(i)/4;
            int tile=(int)Math.floor(meanU*47);
            require(tile==14 || tile==26,"Connected flight side used an ordinary rectangular-frame sprite: "+context+"/tile="+tile);
            List<PaintVertex> vertices=new ArrayList<>();
            for(int i=0;i<4;i++) {
                double s=component(quad.x(i),quad.y(i),quad.z(i),sAxis(patch.face));
                double t=component(quad.x(i),quad.y(i),quad.z(i),tAxis(patch.face));
                require(s>=patch.minS-EPS*4 && s<=patch.maxS+EPS*4 && t>=patch.minT-EPS*4 && t<=patch.maxT+EPS*4,"Flight ribbon escaped its actual native source patch: "+context);
                require(quad.lightmap(i)==0x00F000F0 && quad.tag()==811,"Flight ribbon lost native lighting/source ownership");
                vertices.add(new PaintVertex(new P(s+coordinate(owner.pos,sAxis(patch.face)),
                        t+coordinate(owner.pos,tAxis(patch.face))),quad.u(i)*47-tile,quad.v(i)));
            }
            painted.add(new PaintQuad(tile,vertices));
        });
        require(!painted.isEmpty(),"Connected flight side emitted no substrate");
        List<Rect> union=sideUnion(scene,family.ids(),owner,patch);
        List<SideEdge> boundary=sideBoundary(union);
        for(PaintQuad quad:painted)if(quad.tile==14)for(P sample:opaqueStripeSamples(quad)) {
            require(inUnion(union,sample),"Flight Trim painted outside its authored side union: "+context+"/"+sample);
            require(boundaryDistance(boundary,sample)<=.18,"Flight Trim painted an internal frame across the stepped union: "+context+"/"+patch.face+"/owner="+owner.pos+"/"+sample);
            flightOpaqueSamples++;
        }
        final double stripe=7.5/64;
        for(SideEdge edge:boundary)for(double fraction:new double[]{.25,.5,.75}) {
            P delta=edge.b.minus(edge.a),middle=edge.a.plus(delta.times(fraction));double length=delta.length();
            P inward=new P(-delta.t/length,delta.s/length);
            if(!inUnion(union,middle.plus(inward.times(.0002))))inward=inward.times(-1);
            P sample=middle.plus(inward.times(stripe));
            double localS=sample.s-coordinate(owner.pos,sAxis(patch.face)),localT=sample.t-coordinate(owner.pos,tAxis(patch.face));
            if(localS<=patch.minS+EPS || localS>=patch.maxS-EPS || localT<=patch.minT+EPS || localT>=patch.maxT-EPS
                    || localT<=patch.leftBase+(patch.rightBase-patch.leftBase)*(localS-patch.minS)/(patch.maxS-patch.minS)+EPS
                    || !inUnion(union,sample) || Math.abs(boundaryDistance(boundary,sample)-stripe)>.0001)continue;
            require(painted(painted,TRIM_MASKS.get(family.metal),sample),"An exposed quarter-step side perimeter lost its opaque Trim: "+context+"/"+patch.face+"/"+sample);
            flightBoundarySamples++;
            if(patch.face.getAxis()!=Direction.Axis.Y && Math.abs(delta.s)<EPS && Math.abs(length-.25)<EPS
                    && horizontalAt(boundary,edge.a) && horizontalAt(boundary,edge.b))flightQuarterStepSamples++;
        }
        emittedQuads+=painted.size();
    }
    private static List<Rect> sideUnion(List<Owner> scene,Set<Identifier> matching,Owner source,Patch sourcePatch) {
        List<Rect> result=new ArrayList<>();int normal=sourcePatch.face.getAxis().ordinal(),s=sAxis(sourcePatch.face),t=tAxis(sourcePatch.face);
        double plane=sourcePatch.plane+coordinate(source.pos,normal);
        for(Owner owner:scene)if(matching.contains(id(owner.state)))for(Patch patch:exposedPatches(owner,scene))
            if(patch.face==sourcePatch.face && Math.abs(patch.plane+coordinate(owner.pos,normal)-plane)<EPS)
                result.add(new Rect(patch.minS+coordinate(owner.pos,s),patch.maxS+coordinate(owner.pos,s),
                        patch.maxT+coordinate(owner.pos,t),patch.leftBase+coordinate(owner.pos,t), patch.rightBase+coordinate(owner.pos,t)));
        return result;
    }
    private static List<SideEdge> sideBoundary(List<Rect> union) {
        TreeSet<Double> ss=new TreeSet<>(),tt=new TreeSet<>();
        for(Rect rect:union){ss.add(rect.s0);ss.add(rect.s1);tt.add(rect.left);tt.add(rect.right);tt.add(rect.t1);}
        List<Double> s=new ArrayList<>(ss),t=new ArrayList<>(tt);List<SideEdge> result=new ArrayList<>();
        for (Rect rect : union) if (rect.left != rect.right)
            result.add(new SideEdge(new P(rect.s0, rect.left), new P(rect.s1, rect.right)));
        for(double x:s)for(int i=1;i<t.size();i++) {
            double y=(t.get(i-1)+t.get(i))/2;
            // The full-width diagonal crosses the riser grid at the midpoint of
            // the lower cell. Only a real vertical edge can own a vertical border.
            if (union.stream().noneMatch(r -> y < r.t1 && (x == r.s0 && y > r.left || x == r.s1 && y > r.right))) continue;
            if(inUnion(union,new P(x-.0002,y))!=inUnion(union,new P(x+.0002,y)))result.add(new SideEdge(new P(x,t.get(i-1)),new P(x,t.get(i))));
        }
        for(double y:t)for(int i=1;i<s.size();i++) {
            double x=(s.get(i-1)+s.get(i))/2;
            if (union.stream().noneMatch(r -> x > r.s0 && x < r.s1 && (y == r.t1 || y == r.left && y == r.right))) continue;
            if(inUnion(union,new P(x,y-.0002))!=inUnion(union,new P(x,y+.0002)))result.add(new SideEdge(new P(s.get(i-1),y),new P(s.get(i),y)));
        }
        return result;
    }
    private static boolean inUnion(List<Rect> union,P point) {
        return union.stream().anyMatch(r -> point.s >= r.s0-EPS && point.s <= r.s1+EPS
                && point.t >= r.left + (r.right-r.left)*(point.s-r.s0)/(r.s1-r.s0)-EPS && point.t <= r.t1+EPS);
    }
    private static boolean horizontalAt(List<SideEdge> boundary,P point) {
        return boundary.stream().anyMatch(edge->Math.abs(edge.a.t-edge.b.t)<EPS
                && (edge.a.minus(point).length()<EPS || edge.b.minus(point).length()<EPS));
    }
    private static double boundaryDistance(List<SideEdge> boundary,P point) {
        double min=Double.POSITIVE_INFINITY;
        for(SideEdge edge:boundary){P delta=edge.b.minus(edge.a);double along=Math.max(0,Math.min(1,point.minus(edge.a).dot(delta)/delta.dot(delta)));min=Math.min(min,point.minus(edge.a.plus(delta.times(along))).length());}
        return min;
    }
    private static List<P> opaqueStripeSamples(PaintQuad quad) {
        List<P> result=new ArrayList<>();double stripe=7.5/64;
        List<PaintVertex> vertices=visibleVertices(quad);
        for(int i=0;i<vertices.size();i++) {
            PaintVertex a=vertices.get(i),b=vertices.get((i+1)%vertices.size());
            if(Math.abs(a.v-b.v)<EPS || stripe<Math.min(a.v,b.v)-EPS || stripe>Math.max(a.v,b.v)+EPS)continue;
            result.add(a.point.plus(b.point.minus(a.point).times((stripe-a.v)/(b.v-a.v))));
        }
        if(result.size()>1){P total=new P(0,0);for(P point:result)total=total.plus(point);result.add(total.times(1.0/result.size()));}
        return result;
    }
    private static boolean painted(List<PaintQuad> quads,BufferedImage[] masks,P point) {
        for(PaintQuad quad:quads) {
            List<PaintVertex> vertices=visibleVertices(quad);
            for(int i=1;i+1<vertices.size();i++) {
            PaintVertex a=vertices.get(0),b=vertices.get(i),c=vertices.get(i+1);
            P ab=b.point.minus(a.point),ac=c.point.minus(a.point),ap=point.minus(a.point);double denominator=ab.cross(ac);
            if(Math.abs(denominator)<1e-10)continue;
            double v=ap.cross(ac)/denominator,w=ab.cross(ap)/denominator,u=1-v-w;
            if(u< -EPS || v< -EPS || w< -EPS)continue;
            int x=Math.max(0,Math.min(63,(int)Math.floor((u*a.u+v*b.u+w*c.u)*64)));
            int y=Math.max(0,Math.min(63,(int)Math.floor((u*a.v+v*b.v+w*c.v)*64)));
            if((masks[quad.tile].getRGB(x,y)>>>24)>127)return true;
            }
        }
        return false;
    }
    /** The final coincident triangle corner carries POM bounds, not a visible UV edge. */
    private static List<PaintVertex> visibleVertices(PaintQuad quad) {
        List<PaintVertex> result=new ArrayList<>();
        for(PaintVertex vertex:quad.vertices)
            if(result.stream().noneMatch(other->vertex.point.minus(other.point).length()<EPS))result.add(vertex);
        return result;
    }
    private record Rect(double s0,double s1,double t1,double left,double right) { }
    private record P(double s,double t){P plus(P p){return new P(s+p.s,t+p.t);}P minus(P p){return new P(s-p.s,t-p.t);}P times(double f){return new P(s*f,t*f);}double dot(P p){return s*p.s+t*p.t;}double cross(P p){return s*p.t-t*p.s;}double length(){return Math.hypot(s,t);}}
    private record SideEdge(P a,P b) { }
    private record PaintVertex(P point,double u,double v) { }
    private record PaintQuad(int tile,List<PaintVertex> vertices) { }

    /** Independent vertical interval overlap proves a real flight through a bare riser, not a height-only match. */
    private static boolean projectedTreadJoin(List<Owner> scene,Set<Identifier> matching,Owner source,Patch patch,V edge,
                                              SynapheiaRepeatBakedModel.Offset tangent) {
        V d=new V(tangent.x(),tangent.y(),tangent.z()).times(.0002);
        V before=edge.minus(d),after=edge.plus(d);
        double sourceHeight=source.pos.getY()+patch.plane;
        boolean up=patch.face==Direction.UP;
        for(Interval own:column(scene,matching,before.x,before.z)) {
            if(Math.abs((up?own.high:own.low)-sourceHeight)>EPS)continue;
            for(Interval target:column(scene,matching,after.x,after.z)) {
                double targetHeight=up?target.high:target.low;
                if(Math.abs(targetHeight-sourceHeight)>.50001)continue;
                if(Math.min(own.high,target.high)-Math.max(own.low,target.low)<=EPS)continue;
                V outside=new V(after.x,targetHeight+(up?.0002:-.0002),after.z);
                if(!solid(scene,outside,null))return true;
            }
        }
        return false;
    }
    private static List<Interval> column(List<Owner> scene,Set<Identifier> matching,double x,double z) {
        List<Interval> parts=new ArrayList<>();
        for(Owner owner:scene)if(matching.contains(id(owner.state)))for(Box box:owner.boxes) {
            double localX=x-owner.pos.getX(),localZ=z-owner.pos.getZ();
            if(localX>box.x0 && localX<box.x1 && localZ>box.z0 && localZ<box.z1)
                parts.add(new Interval(owner.pos.getY()+(shallow(owner.state) ? owner.base(localX,localZ) : box.y0),owner.pos.getY()+box.y1));
        }
        parts.sort(java.util.Comparator.comparingDouble(Interval::low));List<Interval> union=new ArrayList<>();
        for(Interval part:parts) {
            if(!union.isEmpty() && part.low<=union.get(union.size()-1).high+EPS) {
                Interval previous=union.remove(union.size()-1);union.add(new Interval(previous.low,Math.max(previous.high,part.high)));
            } else union.add(part);
        }
        return union;
    }
    private record Interval(double low,double high) { }

    /** The canonical 45-degree hinge is normal to a stair's back, outside its old projected tangent plane. */
    private static void foldedBacks(Harness harness, Family family) throws Exception {
        Field shapesField=SynapheiaSlopeConnections.class.getDeclaredField("SHAPES");shapesField.setAccessible(true);
        @SuppressWarnings("unchecked") var shapes=(AtomicReferenceArray<List<Surface>>)shapesField.get(null);
        Map<Integer,List<Surface>> saved=new LinkedHashMap<>();
        try {
            for(Direction facing:Direction.Type.HORIZONTAL) for(String form:List.of("stairs","stairs_shallow_bottom","stairs_shallow_top")) {
                List<BlockHalf> halves=form.equals("stairs")?List.of(BlockHalf.BOTTOM,BlockHalf.TOP):List.of(BlockHalf.BOTTOM);
                for(BlockHalf half:halves) {
                    BlockState state=state(family.block(form),facing,half);
                    List<Box> boxes=boxes(form,facing,half);
                    Patch back=backPatch(state,boxes,facing); // Bounds only; never emitted as a cross-cell authored quad.
                    Owner owner=new Owner(BlockPos.ORIGIN,state,boxes);
                    List<Patch> authoredBack=exposedPatches(owner,List.of(owner)).stream()
                            .filter(p->p.face==facing && Math.abs(p.plane-back.plane)<EPS).toList();
                    for(boolean high:new boolean[]{false,true}) {
                        double edge=high?back.maxT:back.minT;
                        if(Math.abs(edge-(high?1:0))>EPS)continue;
                        Direction slopeFacing=high?facing:facing.getOpposite();
                        BlockState slope=family.slope.getDefaultState().with(SlopeBlock.FACING,slopeFacing).with(SlopeBlock.HALF,BlockHalf.BOTTOM);
                        List<Surface> mesh=rampMesh(slopeFacing);
                        int index=shapeIndex(slope);if(!saved.containsKey(index))saved.put(index,shapes.get(index));shapes.set(index,mesh);
                        BlockPos neighbour=BlockPos.ORIGIN.offset(facing);
                        var cache=new SynapheiaNeighbourCache(pos->pos.equals(BlockPos.ORIGIN)?state
                                :pos.equals(neighbour)?slope:Blocks.AIR.getDefaultState(),BlockPos.ORIGIN);
                        var rule=family.rule();
                        int direction=edgeDirection(facing,high?Direction.UP:Direction.DOWN);
                        int expectedBit=1<<(direction*2);
                        var renderer=harness.renderer(state,rule);var selected=new LinkedHashMap<Object,Object>();
                        List<Patch> joining=authoredBack.stream().filter(p->Math.abs((high?p.maxT:p.minT)-(high?1:0))<EPS).toList();
                        require(!joining.isEmpty(),"No real source-cell patch at the folded back edge");
                        for(Patch patch:joining) {
                            Object selectedTile=harness.select.invoke(renderer,cache,selected,state,facing,rule,patch.vertices());
                            require(value(selectedTile,"trimSurface")==null,"Folded stair back entered the plain-Trim side ribbon engine");
                            require(((int)value(selectedTile,"connectionMask")&expectedBit)!=0,
                                    "Stair back failed its real 45-degree hypotenuse join: "+family.motif+"/"+family.metal+"/"+form+"/"+facing+"/"+half+"/high="+high);
                            assertFoldEmission(harness,renderer,cache,selected,state,BlockPos.ORIGIN,facing,patch.vertices(),
                                    new SynapheiaCellGeometry.Cell(patch.cellS,patch.cellT),rule,expectedBit,1,high?1:0,"stair back");
                        }
                        // The same physical back plane on a cube is the already-working reference.
                        BlockState cube=family.cube.getDefaultState();
                        var cubeCache=new SynapheiaNeighbourCache(pos->pos.equals(BlockPos.ORIGIN)?cube
                                :pos.equals(neighbour)?slope:Blocks.AIR.getDefaultState(),BlockPos.ORIGIN);
                        int cubeMask=SynapheiaRepeatBakedModel.connectionMask(cubeCache,cube,facing,rule);
                        require((cubeMask&expectedBit)!=0,"Canonical cube reference no longer joins the 45-degree face");
                        var gap=new SynapheiaNeighbourCache(pos->pos.equals(BlockPos.ORIGIN)?state:Blocks.AIR.getDefaultState(),BlockPos.ORIGIN);
                        Object isolated=harness.select.invoke(renderer,gap,new LinkedHashMap<>(),state,facing,rule,joining.get(0).vertices());
                        Surface controlSource=SynapheiaSlopeConnections.surface(joining.get(0).vertices());
                        int gapMask=SynapheiaRepeatBakedModel.surfaceConnectionMask(gap,state,facing,rule,controlSource,(s,f)->mesh);
                        require((gapMask&expectedBit)==0,"A real gap retained a physical folded stair-back join");
                        if(value(isolated,"trimSurface")==null)
                            require(((int)value(isolated,"connectionMask")&expectedBit)==0,"A real gap retained a folded CTM join");
                        else require(family.motif.equals("trim") && !form.equals("stairs") && (int)value(isolated,"tileIndex")==26,
                                "Unexpected isolated-back perimeter fallback");
                        var boundaryRule=withBlocks(rule,Set.of(id(state),Registries.BLOCK.getId(family.cube)),"without_ramp");
                        var boundaryRenderer=harness.renderer(state,boundaryRule);
                        Object stopped=harness.select.invoke(boundaryRenderer,cache,new LinkedHashMap<>(),state,facing,boundaryRule,joining.get(0).vertices());
                        int boundaryMask=SynapheiaRepeatBakedModel.surfaceConnectionMask(cache,state,facing,boundaryRule,controlSource,(s,f)->mesh);
                        require((boundaryMask&expectedBit)==0,"An unmatched material/motif crossed the physical folded stair-back edge");
                        if(value(stopped,"trimSurface")==null)
                            require(((int)value(stopped,"connectionMask")&expectedBit)==0,"An unmatched material/motif crossed the folded CTM edge");
                        else require(family.motif.equals("trim") && !form.equals("stairs") && (int)value(stopped,"tileIndex")==26,
                                "Unexpected unmatched-ramp perimeter fallback");
                        // Reciprocal: the actual 45-degree surface must agree with the stair back.
                        Surface hypotenuse=mesh.stream().filter(s->s.face==Direction.UP && s.sloped()).findFirst().orElseThrow();
                        List<SpiralStairCtmGeometry.Vertex> hypoVertices=Arrays.stream(hypotenuse.points).map(p->
                                new SpiralStairCtmGeometry.Vertex(p.x(),p.y(),p.z(),-1,0x00F000F0,false,0,0,0)).toList();
                        var reverseCache=new SynapheiaNeighbourCache(pos->pos.equals(neighbour)?slope
                                :pos.equals(BlockPos.ORIGIN)?state:Blocks.AIR.getDefaultState(),neighbour);
                        var slopeRenderer=harness.renderer(slope,rule);var reverseSelected=new LinkedHashMap<Object,Object>();
                        int reverseBit=1<<(2*edgeDirection(Direction.UP,facing.getOpposite()));
                        Object reciprocal=harness.select.invoke(slopeRenderer,reverseCache,reverseSelected,slope,Direction.UP,rule,hypoVertices);
                        require(((int)value(reciprocal,"connectionMask")&reverseBit)!=0,"The 45-degree face failed its reciprocal stair-back join: "+family.motif+"/"+form+"/"+facing);
                        int reverseAxis=facing.getAxis().ordinal(),reverseBoundary=facing.getOpposite().getDirection()==Direction.AxisDirection.POSITIVE?1:0;
                        assertFoldEmission(harness,slopeRenderer,reverseCache,reverseSelected,slope,neighbour,Direction.UP,hypoVertices,
                                new SynapheiaCellGeometry.Cell(0,0),rule,reverseBit,reverseAxis,reverseBoundary,"reciprocal hypotenuse");
                        var reverseCube=new SynapheiaNeighbourCache(pos->pos.equals(neighbour)?slope
                                :pos.equals(BlockPos.ORIGIN)?cube:Blocks.AIR.getDefaultState(),neighbour);
                        int reference=SynapheiaRepeatBakedModel.surfaceConnectionMask(reverseCube,slope,Direction.UP,rule,hypotenuse,(s,f)->mesh);
                        require((reference&reverseBit)!=0,"Reciprocal full-cube reference failed");
                        var reverseGap=new SynapheiaNeighbourCache(pos->pos.equals(neighbour)?slope:Blocks.AIR.getDefaultState(),neighbour);
                        Object noTarget=harness.select.invoke(slopeRenderer,reverseGap,new LinkedHashMap<>(),slope,Direction.UP,rule,hypoVertices);
                        require(((int)value(noTarget,"connectionMask")&reverseBit)==0,"A gap retained the reciprocal 45-degree join");
                        var reverseBoundaryRule=withBlocks(rule,Set.of(id(slope),id(cube)),"without_stair");
                        var reverseBoundaryRenderer=harness.renderer(slope,reverseBoundaryRule);
                        Object noMaterial=harness.select.invoke(reverseBoundaryRenderer,reverseCache,new LinkedHashMap<>(),slope,Direction.UP,reverseBoundaryRule,hypoVertices);
                        require(((int)value(noMaterial,"connectionMask")&reverseBit)==0,"An unmatched stair motif crossed the reciprocal 45-degree edge");
                        foldedCases+=8;
                    }
                }
            }
        } finally {for(var item:saved.entrySet())shapes.set(item.getKey(),item.getValue());}
    }

    private static SynapheiaManifest.Rule withBlocks(SynapheiaManifest.Rule base,Set<Identifier> blocks,String suffix) {
        return new SynapheiaManifest.Rule(new Identifier("erydon",base.resourceId().getPath()+"_"+suffix),base.sourcePack(),base.method(),
                base.tiles(),base.faces(),blocks,base.matchTiles(),base.overlayShape(),base.overlayConnection(),base.innerSeams(),base.priority());
    }
    private static void assertFoldEmission(Harness harness,SynapheiaRepeatBakedModel renderer,SynapheiaNeighbourCache cache,
                                           Map<Object,Object> selected,BlockState state,BlockPos pos,Direction face,
                                           List<SpiralStairCtmGeometry.Vertex> vertices,SynapheiaCellGeometry.Cell cell,
                                           SynapheiaManifest.Rule rule,int bit,int edgeAxis,double boundary,String context)throws Exception {
        var builder=RendererAccess.INSTANCE.getRenderer().meshBuilder();
        Object source=harness.source(face,vertices,cell,rule,817);
        harness.emit.invoke(renderer,builder.getEmitter(),cache,selected,state,pos,source);
        final int[] count={0};builder.build().forEach(quad->{
            double min=Double.POSITIVE_INFINITY,max=Double.NEGATIVE_INFINITY;
            float meanU=0;for(int v=0;v<4;v++) {
                double coordinate=component(quad.x(v),quad.y(v),quad.z(v),edgeAxis);min=Math.min(min,coordinate);max=Math.max(max,coordinate);meanU+=quad.u(v)/4;
            }
            if(Math.abs(min-boundary)>EPS*4 && Math.abs(max-boundary)>EPS*4)return;
            int tile=(int)Math.floor(meanU*47);require((TILE_CARDINALS[tile]&bit)!=0,"Actual "+context+" emission lost its folded join");count[0]++;
        });
        require(count[0]>0,"Actual "+context+" emitted no overlay at its physical join");
    }

    private static List<Owner> flight(Family family,Direction facing,int layout,boolean gaps,boolean untrimmed) {
        Direction width=facing.rotateYClockwise();List<Owner> owners=new ArrayList<>();int scale=gaps?2:1;
        // Include two interior treads flanked on both sides, as well as the end pieces.
        int columns = layout == 2 && !untrimmed && family.motif.equals("trim") ? 4 : 2;
        for(int row=0;row<2;row++)for(int column=0;column<columns;column++) {
            String form=layout==0||layout==4?"stairs_shallow_bottom":layout==1?"stairs_shallow_top"
                    :layout==2?(row==0?"stairs_shallow_bottom":"stairs_shallow_top")
                    :(row==0?"stairs_shallow_top":"stairs_shallow_bottom");
            int y=(layout==3||layout==4) && row==1?scale:0;
            BlockPos pos=new BlockPos(scale*(width.getOffsetX()*column+facing.getOffsetX()*row),y,
                    scale*(width.getOffsetZ()*column+facing.getOffsetZ()*row));
            boolean foreign=untrimmed && row==1 && column==1;
            owners.add(new Owner(pos,foreign?Blocks.STONE.getDefaultState():state(family.block(form),facing,BlockHalf.BOTTOM),
                    foreign?List.of(new Box(0,0,0,1,1,1)):boxes(form,facing,BlockHalf.BOTTOM)));
        }
        return owners;
    }

    /** Independent straight side projection split at the tread and Y=0. */
    private static void sidePatches(List<Patch> result, Owner owner, List<Owner> scene, Direction face) {
        double plane = face.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        boolean upper = owner.state.getBlock() instanceof ShallowStairsTopBlock;
        boolean positive = owner.state.get(StairsBlock.FACING).getDirection() == Direction.AxisDirection.POSITIVE;
        double[] cuts = {0, .5, 1};
        if (!upper) {
            V mid = worldPoint(owner, face, plane, .5, -.125);
            if (!solid(scene, mid.plus(normal(face).times(.0002)), null))
                result.add(new Patch(face, plane, 0, 1, -.5, 0, 0, -1, positive ? -.5 : 0, positive ? 0 : -.5));
        }
        for (int i = 0; i + 1 < cuts.length; i++) {
            double a = cuts[i], b = cuts[i+1];
            double start = owner.base(positive ? a : 1-a), end = owner.base(positive ? b : 1-b);
            double high = (upper ? .5 : 0) + ((a < .5) == positive ? .25 : .5);
            double lo = Math.max(start, 0), hi = Math.max(end, 0);
            V mid = worldPoint(owner, face, plane, (a+b)/2, (lo+hi+2*high)/4);
            if (!solid(scene, mid.plus(normal(face).times(.0002)), null))
                result.add(new Patch(face, plane, a, b, Math.min(lo, hi), high, 0, 0, lo, hi));
        }
    }
    private static List<Patch> exposedPatches(Owner owner,List<Owner> scene) {
        List<Patch> result=new ArrayList<>();
        for(Direction face:Direction.values()) {
            if (shallow(owner.state)) {
                if (face == Direction.DOWN) continue; // Tested on the full sloped projection in underside().
                if (face.getAxis().isHorizontal() && face.getAxis() != owner.state.get(StairsBlock.FACING).getAxis()) {
                    sidePatches(result, owner, scene, face);
                    continue;
                }
            }
            int normal=face.getAxis().ordinal(),s=sAxis(face),t=tAxis(face);
            TreeSet<Double> planes=new TreeSet<>();for(Box box:owner.boxes){planes.add(box.min(normal));planes.add(box.max(normal));}
            List<Double> ss=cuts(owner,scene,s),tt=cuts(owner,scene,t);
            for(double plane:planes)for(int si=1;si<ss.size();si++)for(int ti=1;ti<tt.size();ti++) {
                double minS=ss.get(si-1),maxS=ss.get(si),minT=tt.get(ti-1),maxT=tt.get(ti);
                if(maxS-minS<EPS || maxT-minT<EPS)continue;
                V p=worldPoint(owner,face,plane,(minS+maxS)/2,(minT+maxT)/2),n=normal(face).times(.0002);
                if(!owner.contains(p.minus(n)) || owner.contains(p.plus(n)) || solid(scene,p.plus(n),null))continue;
                result.add(new Patch(face,plane,minS,maxS,minT,maxT,(int)Math.floor((minS+maxS)/2),(int)Math.floor((minT+maxT)/2)));
            }
        }
        return result;
    }
    private static List<Double> cuts(Owner owner,List<Owner> scene,int axis) {
        double min=owner.boxes.stream().mapToDouble(b->b.min(axis)).min().orElseThrow();
        double max=owner.boxes.stream().mapToDouble(b->b.max(axis)).max().orElseThrow();
        TreeSet<Double> cuts=new TreeSet<>(List.of(min,max));
        for(Owner other:scene)for(Box b:other.boxes)for(double bound:new double[]{b.min(axis)+coordinate(other.pos,axis)-coordinate(owner.pos,axis),
                b.max(axis)+coordinate(other.pos,axis)-coordinate(owner.pos,axis)})if(bound>min && bound<max)cuts.add(bound);
        for(int grid=(int)Math.floor(min)+1;grid<max;grid++)cuts.add((double)grid);
        return new ArrayList<>(cuts);
    }
    private static Patch backPatch(BlockState state,List<Box> boxes,Direction face) {
        Owner owner=new Owner(BlockPos.ORIGIN,state,boxes);double plane=face.getDirection()==Direction.AxisDirection.POSITIVE?1:0;
        var patches=exposedPatches(owner,List.of(owner)).stream().filter(p->p.face==face && Math.abs(p.plane-plane)<EPS).toList();
        require(!patches.isEmpty(),"Missing authored stair back: "+id(state)+"/"+face);
        double minS=patches.stream().mapToDouble(p->p.minS).min().orElseThrow(),maxS=patches.stream().mapToDouble(p->p.maxS).max().orElseThrow();
        double minT=patches.stream().mapToDouble(p->p.minT).min().orElseThrow(),maxT=patches.stream().mapToDouble(p->p.maxT).max().orElseThrow();
        return new Patch(face,plane,minS,maxS,minT,maxT,0,0);
    }
    private static boolean solid(List<Owner> scene,V point,Set<Identifier> matching) {
        for(Owner owner:scene)if((matching==null || matching.contains(id(owner.state))) && owner.contains(point))return true;
        return false;
    }
    private record Owner(BlockPos pos,BlockState state,List<Box> boxes) {
        double base(double run) { return (state.getBlock() instanceof ShallowStairsTopBlock ? 0 : -.5) + run * .5; }
        double base(double x, double z) {
            Direction f = state.get(StairsBlock.FACING);
            return base(.5 + (x-.5)*f.getOffsetX() + (z-.5)*f.getOffsetZ());
        }
        boolean contains(V world) {
            V local=world.minus(new V(pos.getX(),pos.getY(),pos.getZ()));
            if (shallow(state)) {
                if (local.x <= 0 || local.x >= 1 || local.z <= 0 || local.z >= 1) return false;
                double bottom = base(local.x, local.z);
                return local.y > bottom && local.y < (state.getBlock() instanceof ShallowStairsTopBlock ? .5 : 0)
                        + (bottom < base(.5) ? .25 : .5);
            }
            for(Box b:boxes)if(b.contains(local))return true;
            return false;
        }
    }
    private record Box(double x0,double y0,double z0,double x1,double y1,double z1) {
        double min(int axis){return axis==0?x0:axis==1?y0:z0;}double max(int axis){return axis==0?x1:axis==1?y1:z1;}
        boolean contains(V p){return p.x>x0 && p.x<x1 && p.y>y0 && p.y<y1 && p.z>z0 && p.z<z1;}
    }
    private record V(double x,double y,double z){V plus(V v){return new V(x+v.x,y+v.y,z+v.z);}V minus(V v){return new V(x-v.x,y-v.y,z-v.z);}V times(double f){return new V(x*f,y*f,z*f);}}
    private record Patch(Direction face,double plane,double minS,double maxS,double minT,double maxT,int cellS,int cellT,
                         double leftBase, double rightBase) {
        Patch(Direction face,double plane,double minS,double maxS,double minT,double maxT,int cellS,int cellT) {
            this(face, plane, minS, maxS, minT, maxT, cellS, cellT, minT, minT);
        }
        List<SpiralStairCtmGeometry.Vertex> vertices(){return List.of(localPoint(face,plane,minS,leftBase),localPoint(face,plane,maxS,rightBase),
                localPoint(face,plane,maxS,maxT),localPoint(face,plane,minS,maxT)).stream().map(p->new SpiralStairCtmGeometry.Vertex((float)p.x,(float)p.y,(float)p.z,-1,0x00F000F0,false,0,0,0)).toList();}
    }
    private static V worldPoint(Owner owner,Direction face,double plane,double s,double t){return localPoint(face,plane,s,t).plus(new V(owner.pos.getX(),owner.pos.getY(),owner.pos.getZ()));}
    private static V localPoint(Direction face,double plane,double s,double t){return face.getAxis()==Direction.Axis.X?new V(plane,t,s):face.getAxis()==Direction.Axis.Y?new V(s,plane,t):new V(s,t,plane);}
    private static V normal(Direction face){return new V(face.getOffsetX(),face.getOffsetY(),face.getOffsetZ());}
    private static int sAxis(Direction face){return face.getAxis()==Direction.Axis.X?2:0;}
    private static int tAxis(Direction face){return face.getAxis()==Direction.Axis.Y?2:1;}
    private static int axis(SynapheiaRepeatBakedModel.Offset o){return o.x()!=0?0:o.y()!=0?1:2;}
    private static double component(double x,double y,double z,int axis){return axis==0?x:axis==1?y:z;}
    private static int coordinate(BlockPos p,int axis){return axis==0?p.getX():axis==1?p.getY():p.getZ();}
    private static int edgeDirection(Direction face,Direction edge){for(int i=0;i<4;i++){var o=SynapheiaRepeatBakedModel.tangentOffset(face,i);if(o.x()==edge.getOffsetX()&&o.y()==edge.getOffsetY()&&o.z()==edge.getOffsetZ())return i;}throw new AssertionError();}

    private record Key(String form,Direction facing,BlockHalf half) { }
    /** The motif fixtures may reuse Trim's authored boxes only after proving their native model chains match. */
    private static void verifyAuthoredModelSharing(Family family)throws Exception {
        Path assets=Path.of(System.getProperty("erydon.trim.sourceRoot")).resolve("src/main/resources/assets");
        for(String form:List.of("stairs","stairs_shallow_bottom","stairs_shallow_top")) {
            String actual=id(family.block(form).getDefaultState()).getPath();
            String reference="glacium_trim_"+family.metal+"_"+form;
            var variants=JsonParser.parseString(Files.readString(assets.resolve("erydon/blockstates/"+actual+".json"))).getAsJsonObject().getAsJsonObject("variants");
            var expected=JsonParser.parseString(Files.readString(assets.resolve("erydon/blockstates/"+reference+".json"))).getAsJsonObject().getAsJsonObject("variants");
            require(variants.keySet().equals(expected.keySet()),"Inlay state variants differ from authored fixture: "+actual);
            for(String state:variants.keySet()) {
                var model=variants.getAsJsonObject(state);var base=expected.getAsJsonObject(state);
                for(String rotation:List.of("x","y"))require((model.has(rotation)?model.get(rotation).getAsInt():0)==(base.has(rotation)?base.get(rotation).getAsInt():0),
                        "Inlay authored rotation differs: "+actual+"/"+state+"/"+rotation);
                require(geometrySignature(assets,model.get("model").getAsString()).equals(geometrySignature(assets,base.get("model").getAsString())),
                        "Inlay model geometry differs from native fixture: "+actual+"/"+state);
            }
        }
    }
    private static String geometrySignature(Path assets,String model)throws Exception {
        String cached=MODEL_GEOMETRY.get(model);if(cached!=null)return cached;
        String[] id=model.contains(":")?model.split(":",2):new String[]{"minecraft",model};
        if(id[0].equals("minecraft"))return "minecraft-parent:"+id[1];
        var data=JsonParser.parseString(Files.readString(assets.resolve(id[0]+"/models/"+id[1]+".json"))).getAsJsonObject();
        String signature=data.has("elements")?data.get("elements").toString():geometrySignature(assets,data.get("parent").getAsString());
        MODEL_GEOMETRY.put(model,signature);return signature;
    }
    private static void readAuthoredFixtures() throws Exception {
        for(var value:JsonParser.parseString(Files.readString(Path.of(System.getProperty("erydon.trim.geometry")))).getAsJsonArray()) {
            var data=value.getAsJsonObject();if(!data.get("state").getAsString().contains("shape=straight"))continue;
            var properties=data.getAsJsonObject("properties");Direction facing=Direction.byName(properties.get("facing").getAsString());
            BlockHalf half=properties.has("half")&&properties.get("half").getAsString().equals("top")?BlockHalf.TOP:BlockHalf.BOTTOM;
            List<Box> boxes=new ArrayList<>();for(var box:data.getAsJsonArray("boxes")){var a=box.getAsJsonArray();boxes.add(new Box(a.get(0).getAsDouble(),a.get(1).getAsDouble(),a.get(2).getAsDouble(),a.get(3).getAsDouble(),a.get(4).getAsDouble(),a.get(5).getAsDouble()));}
            String form = data.get("form").getAsString();
            if (!form.equals("stairs")) {
                // Legacy models give tread footprints and heights. End planes now
                // span 12/16 and 8/16. Owner.base handles the slope in between.
                double low = form.endsWith("top") ? .75 : .25;
                boxes = boxes.stream().filter(b -> b.y1 >= low)
                        .map(b -> new Box(b.x0, b.y1 - (b.y1 == low ? .75 : .5), b.z0, b.x1, b.y1, b.z1)).toList();
            }
            AUTHORED.put(new Key(form,facing,half),List.copyOf(boxes));
        }
        require(AUTHORED.size()==16,"Incomplete authored straight stair fixture matrix");
    }
    private static List<Box> boxes(String form,Direction facing,BlockHalf half){var result=AUTHORED.get(new Key(form,facing,form.equals("stairs")?half:BlockHalf.BOTTOM));require(result!=null,"Missing authored geometry fixture");return result;}
    private record Family(String motif,String metal,Map<String,Block> blocks,Block slope,Block cube) {
        Block block(String form){return blocks.get(form);}
        Set<Identifier> ids(){var ids=new java.util.HashSet<Identifier>();for(Block block:blocks.values())ids.add(Registries.BLOCK.getId(block));ids.add(Registries.BLOCK.getId(slope));ids.add(Registries.BLOCK.getId(cube));return Set.copyOf(ids);}
        SynapheiaManifest.Rule rule(){String tile=motif.equals("rosette")?"rose":motif;return new SynapheiaManifest.Rule(new Identifier("erydon","inlay_shallow_probe_"+motif+"_"+metal),"fixture",SynapheiaManifest.Method.OVERLAY_CTM,
                IntStream.range(0,47).mapToObj(i->new Identifier("minecraft","optifine/ctm/overlay/"+tile+"/"+metal+"/"+i)).toList(),Set.of(Direction.values()),ids(),Set.of(),SynapheiaManifest.OverlayShape.SOURCE,SynapheiaManifest.OverlayConnection.RULE,true,20);}
    }
    private static Family family(String motif,String metal){String prefix="glacium_"+motif+"_"+metal+"_";Map<String,Block> blocks=new LinkedHashMap<>();for(String form:List.of("stairs","stairs_shallow_bottom","stairs_shallow_top"))blocks.put(form,fixture(prefix+form,form));return new Family(motif,metal,blocks,fixture(prefix+"slope","slope"),fixture(prefix+"block","block"));}
    private static Block fixture(String path,String form){Identifier id=new Identifier("erydon",path);Block block=Registries.BLOCK.get(id);if(block!=Blocks.AIR)return block;block=switch(form){case"stairs"->new StairsBlock(Blocks.STONE.getDefaultState(),Block.Settings.copy(Blocks.STONE));case"stairs_shallow_bottom"->new ShallowStairsBottomBlock(Blocks.STONE.getDefaultState(),Block.Settings.copy(Blocks.STONE));case"stairs_shallow_top"->new ShallowStairsTopBlock(Blocks.STONE.getDefaultState(),Block.Settings.copy(Blocks.STONE));case"slope"->new SlopeBlock(Block.Settings.copy(Blocks.STONE));default->new Block(Block.Settings.copy(Blocks.STONE));};Registry.register(Registries.BLOCK,id,block);block.getStateManager().getStates().forEach(BlockState::initShapeCache);return block;}
    private static BlockState state(Block block,Direction facing,BlockHalf half){return block.getDefaultState().with(StairsBlock.FACING,facing).with(StairsBlock.HALF,half);}
    private static Identifier id(BlockState state){return Registries.BLOCK.getId(state.getBlock());}
    private static int[] tileCardinals(){int[] result=new int[47];Arrays.fill(result,-1);for(int mask=0;mask<256;mask++)try{int tile=SynapheiaRepeatBakedModel.connectedTileIndex(mask),cardinal=mask&85;require(result[tile]==-1||result[tile]==cardinal,"Ambiguous tile/cardinal mapping");result[tile]=cardinal;}catch(IllegalArgumentException ignored){}for(int mask:result)require(mask>=0,"Missing tile/cardinal mapping");return result;}
    private static List<Surface> rampMesh(Direction facing){int y=switch(facing){case EAST->0;case SOUTH->90;case WEST->180;case NORTH->270;default->throw new AssertionError();};var rotation=FixedSlopeRotation.of(0,y);return List.of(rotated(rotation,Direction.UP,new Point(0,1,0),new Point(0,1,1),new Point(1,0,1),new Point(1,0,0)),rotated(rotation,Direction.DOWN,new Point(0,0,0),new Point(1,0,0),new Point(1,0,1),new Point(0,0,1)),rotated(rotation,Direction.WEST,new Point(0,0,0),new Point(0,0,1),new Point(0,1,1),new Point(0,1,0)),rotated(rotation,Direction.NORTH,new Point(0,0,0),new Point(1,0,0),new Point(0,1,0)),rotated(rotation,Direction.SOUTH,new Point(0,0,1),new Point(1,0,1),new Point(0,1,1)));}
    private static Surface rotated(FixedSlopeRotation r,Direction face,Point...points){return new Surface(r.mapFace(face),Arrays.stream(points).map(p->new Point(r.positionX(p.x(),p.y(),p.z()),r.positionY(p.x(),p.y(),p.z()),r.positionZ(p.x(),p.y(),p.z()))).toArray(Point[]::new));}
    private static int shapeIndex(BlockState state){return ((((ErydonSlopeModelClassifier.Family.STANDARD.ordinal()*4+state.get(SlopeBlock.FACING).getHorizontal())*5+state.get(SlopeBlock.SHAPE).ordinal())*2+state.get(SlopeBlock.HALF).ordinal())*2);}
    private static Object value(Object record,String name)throws Exception{Method m=record.getClass().getDeclaredMethod(name);m.setAccessible(true);return m.invoke(record);}

    private static final class Harness implements AutoCloseable {
        final Field current;final Object previous;final Constructor<?> capture,overlay;final Method emit,select;
        final SpriteContents contents;final List<Sprite> sprites;
        Harness() throws Exception {
            current=SynapheiaService.class.getDeclaredField("current");current.setAccessible(true);previous=current.get(null);
            Class<?> captured=Class.forName(SynapheiaRepeatBakedModel.class.getName()+"$CapturedQuad"),source=Class.forName(SynapheiaRepeatBakedModel.class.getName()+"$SourceOverlay");
            capture=captured.getDeclaredConstructor(Direction.class,Direction.class,Direction.class,RenderMaterial.class,int.class,int.class,List.class,SynapheiaManifest.Rule.class);capture.setAccessible(true);
            overlay=source.getDeclaredConstructor(captured,SynapheiaCellGeometry.Cell.class,SynapheiaManifest.Rule.class,int.class);overlay.setAccessible(true);
            emit=SynapheiaRepeatBakedModel.class.getDeclaredMethod("emitSourceOverlay",QuadEmitter.class,SynapheiaNeighbourCache.class,Map.class,BlockState.class,BlockPos.class,source);emit.setAccessible(true);
            select=SynapheiaRepeatBakedModel.class.getDeclaredMethod("selectOverlay",SynapheiaNeighbourCache.class,Map.class,BlockState.class,Direction.class,SynapheiaManifest.Rule.class,List.class);select.setAccessible(true);
            contents=new SpriteContents(new Identifier("erydon","inlay_shallow_regression"),new SpriteDimensions(16,16),new NativeImage(16,16,false),AnimationResourceMetadata.EMPTY);
            sprites=IntStream.range(0,47).mapToObj(i->(Sprite)new ProbeSprite(contents,i)).toList();
        }
        SynapheiaRepeatBakedModel renderer(BlockState state,SynapheiaManifest.Rule rule)throws Exception {
            var plan=SynapheiaBlockPlan.compile(id(state),List.of(rule));var handles=new ReloadSpriteHandles.Builder<SynapheiaManifest.Rule,List<Sprite>>().bind(rule,rule.tiles(),()->sprites).build();
            var snapshot=new SynapheiaService.Snapshot(SynapheiaService.current().generation(),Map.of(id(state),List.of(rule)),Map.of(id(state),plan),0,1,"fixture",handles);current.set(null,snapshot);
            BakedModel wrapped=(BakedModel)Proxy.newProxyInstance(BakedModel.class.getClassLoader(),new Class<?>[]{BakedModel.class},(proxy,method,args)->{if(method.getName().equals("getParticleSprite"))return sprites.get(0);throw new AssertionError("Unexpected model method "+method);});
            return new SynapheiaRepeatBakedModel(wrapped,new ModelIdentifier(id(state),""),plan,snapshot);
        }
        Object source(Patch patch,SynapheiaManifest.Rule rule,int tag)throws Exception {return source(patch.face,patch.vertices(),new SynapheiaCellGeometry.Cell(patch.cellS,patch.cellT),rule,tag);}
        Object source(Direction face,List<SpiralStairCtmGeometry.Vertex> vertices,SynapheiaCellGeometry.Cell cell,SynapheiaManifest.Rule rule,int tag)throws Exception {Object captured=capture.newInstance(face,face,null,null,-1,tag,vertices,null);return overlay.newInstance(captured,cell,rule,-1);}
        @Override public void close()throws Exception{current.set(null,previous);contents.close();}
    }
    private static final class ProbeSprite extends Sprite{ProbeSprite(SpriteContents contents,int index){super(new Identifier("erydon","inlay_shallow_regression_atlas"),contents,16*47,16,index*16,0);}}
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
