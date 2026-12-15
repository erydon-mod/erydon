package com.oliver.erydon.client.model;

import com.google.gson.JsonParser;
import com.oliver.erydon.block.ColumnBlock;
import com.oliver.erydon.block.DoubleCircularColumnBlock;
import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.EktabronLayout;
import com.oliver.erydon.block.LayerVerticalBlock;
import com.oliver.erydon.block.ShallowSlopeBlock;
import com.oliver.erydon.block.SlopeBlock;
import com.oliver.erydon.block.SlopeSteepBlock;
import com.oliver.erydon.block.StoneLightOcclusion;
import link.infra.indium.renderer.IndiumRenderer;
import link.infra.indium.renderer.aocalc.AoCalculator;
import link.infra.indium.renderer.mesh.EncodingFormat;
import link.infra.indium.renderer.mesh.MutableQuadViewImpl;
import link.infra.indium.renderer.render.AbstractBlockRenderContext;
import link.infra.indium.renderer.render.BlockRenderInfo;
import me.jellysquid.mods.sodium.client.model.light.data.LightDataAccess;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.material.Material;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.fabricmc.fabric.api.util.TriState;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SlabBlock;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.block.enums.SlabType;
import net.minecraft.state.property.Properties;
import net.minecraft.fluid.Fluids;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;
import net.minecraft.world.LightType;

import java.io.InputStreamReader;
import java.lang.reflect.Proxy;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.Map;

/** Actual Indium light/color output at shared native mesh vertices; no Minecraft window. */
public final class ColumnMeshLightingLaunchChecks {
    private ColumnMeshLightingLaunchChecks() { }
    private record Sample(int light,int color,BlockPos owner) { }

    public static void run() throws Exception {
        int shared=0,flatSteps=0,smoothSteps=0,maxFlat=0,maxSmooth=0;
        int minimum=255,maximum=0;
        int[] uniformProblems={0,0,0,0};
        for(boolean uniform:new boolean[]{false,true})for(String suffix:DoubleColumnMeshBaker.SUFFIXES) {
            DoubleColumnMeshGeometry.Template template;
            try(var reader=new InputStreamReader(ColumnMeshLightingLaunchChecks.class.getResourceAsStream(
                    "/assets/erydon/meshes/large_columns/"+suffix+".json"),StandardCharsets.UTF_8)) {
                template=DoubleColumnMeshGeometry.parse(JsonParser.parseReader(reader).getAsJsonObject());
            }
            boolean shaft=suffix.equals("pillar");
            Fixture fixture=new Fixture(suffix,shaft,uniform);
            LightContext context=new LightContext(fixture.world,new Cache(fixture.world));
            Map<String,Sample> flatSeen=new HashMap<>(),smoothSeen=new HashMap<>();
            int[] counts={0,0,0,0,0,255,0,255,0};
            for(int y=0;y<(shaft?3:2);y++)for(int x=0;x<2;x++)for(int z=0;z<2;z++) {
                BlockPos owner=new BlockPos(x,y,z);
                var cell=template.cell(IndigoRenderer.INSTANCE,shaft,shaft?0:y,x,z);
                cell.mesh().forEach(source->{
                    require(source.material().ambientOcclusion()==TriState.FALSE,"Column lighting correction changed the production AO policy");
                    int blockData=context.cache.get(owner);
                    require(!LightDataAccess.unpackOP(blockData)&&!LightDataAccess.unpackFO(blockData)
                                    &&!LightDataAccess.unpackFC(blockData)&&Math.abs(LightDataAccess.unpackAO(blockData)-1)<.00001,
                            "Actual partial-column block data is opaque/full or self-occluding: "+suffix+" "+owner);
                    RealQuad flat=context.shade(source,owner,false),smooth=context.shade(source,owner,true);
                    for(int vertex=0;vertex<4;vertex++) {
                        if(uniform&&(flat.lightmap(vertex)!=0x00F00000||flat.color(vertex)!=-1))uniformProblems[0]++;
                        // Deliberately rejected candidate: native forced AO produces quantized-normal cell bands.
                        if(uniform&&(smooth.lightmap(vertex)!=0x00F00000||smooth.color(vertex)!=-1)) {
                            if(uniformProblems[2]++==0) {
                                RealQuad flatNoDiffuse=context.shade(source,owner,false,true),smoothNoDiffuse=context.shade(source,owner,true,true);
                                double normalLength=source.normalX(vertex)*source.normalX(vertex)+source.normalY(vertex)*source.normalY(vertex)+source.normalZ(vertex)*source.normalZ(vertex);
                                System.out.println("ERYDON_COLUMN_UNIFORM_DETAIL style="+suffix+" owner="+owner+" vertex="+vertex
                                        +" pos="+source.x(vertex)+","+source.y(vertex)+","+source.z(vertex)
                                        +" flatLight="+Integer.toHexString(flat.lightmap(vertex))+" smoothLight="+Integer.toHexString(smooth.lightmap(vertex))
                                        +" flatColor="+Integer.toHexString(flat.color(vertex))+" smoothColor="+Integer.toHexString(smooth.color(vertex))
                                        +" normal="+source.normalX(vertex)+","+source.normalY(vertex)+","+source.normalZ(vertex)+" normalLengthSquared="+normalLength
                                        +" flags="+flat.geometryFlags()+" lightFace="+flat.lightFace()+" nominal="+flat.nominalFace()+" shade="+flat.hasShade()
                                        +" flatNoDiffuse="+Integer.toHexString(flatNoDiffuse.lightmap(vertex))+"/"+Integer.toHexString(flatNoDiffuse.color(vertex))
                                        +" smoothNoDiffuse="+Integer.toHexString(smoothNoDiffuse.lightmap(vertex))+"/"+Integer.toHexString(smoothNoDiffuse.color(vertex)));
                            }
                        }
                        require(flat.normalX(vertex)==smooth.normalX(vertex)&&flat.normalY(vertex)==smooth.normalY(vertex)
                                        &&flat.normalZ(vertex)==smooth.normalZ(vertex),"Lighting altered transported corner normals");
                        float wx=owner.getX()+source.x(vertex),wy=owner.getY()+source.y(vertex),wz=owner.getZ()+source.z(vertex);
                        String key=Math.round(wx*1000000.)+":"+Math.round(wy*1000000.)+":"+Math.round(wz*1000000.)
                                +":"+Math.round(source.normalX(vertex)*127)+":"+Math.round(source.normalY(vertex)*127)+":"+Math.round(source.normalZ(vertex)*127);
                        Sample beforeFlat=flatSeen.putIfAbsent(key,new Sample(flat.lightmap(vertex),flat.color(vertex),owner));
                        Sample beforeSmooth=smoothSeen.putIfAbsent(key,new Sample(smooth.lightmap(vertex),smooth.color(vertex),owner));
                        int light=smooth.lightmap(vertex);
                        counts[5]=Math.min(counts[5],(light>>>16)&255);counts[6]=Math.max(counts[6],(light>>>16)&255);
                        int chosen=flat.lightmap(vertex);counts[7]=Math.min(counts[7],(chosen>>>16)&255);counts[8]=Math.max(counts[8],(chosen>>>16)&255);
                        if(beforeFlat!=null&&!beforeFlat.owner.equals(owner)) {
                            int a=difference(beforeFlat.light,flat.lightmap(vertex)),b=difference(beforeSmooth.light,smooth.lightmap(vertex));
                            counts[0]++;if(a>1)counts[1]++;if(b>1)counts[2]++;
                            counts[3]=Math.max(counts[3],a);counts[4]=Math.max(counts[4],b);
                        }
                    }
                });
            }
            if(!uniform){shared+=counts[0];flatSteps+=counts[1];smoothSteps+=counts[2];maxFlat=Math.max(maxFlat,counts[3]);maxSmooth=Math.max(maxSmooth,counts[4]);
                minimum=Math.min(minimum,counts[7]);maximum=Math.max(maximum,counts[8]);}
            else {uniformProblems[1]+=counts[1];uniformProblems[3]+=counts[2];}
            System.out.println("ERYDON_COLUMN_LIGHTING_SAMPLE uniform="+uniform+" style="+suffix+" shared="+counts[0]+" flatSteps="+counts[1]
                    +" smoothSteps="+counts[2]+" maxFlatChannelStep="+counts[3]+" maxSmoothChannelStep="+counts[4]
                    +" smoothSkyRange="+counts[5]+".."+counts[6]);
        }
        require(uniformProblems[0]==0&&uniformProblems[1]==0,"Uniform sky acquired light/color/AO changes: vertices="+uniformProblems[0]+" sharedSteps="+uniformProblems[1]);
        require(shared>100&&flatSteps>100&&maxFlat>=16,"Actual flat-light negative control failed to reproduce cell steps");
        require(uniformProblems[2]>0&&uniformProblems[3]>0,"Forced-AO negative control stopped exposing the pinned renderer quantization seam");
        require(maximum-minimum>=16,"Chosen production lighting lost its real sky/block-light variation");
        continuousWorldFields();
        plinthCapsUseExteriorLight();
        plinthCapsRespectExteriorObstructions();
        roofSurfacesUseExteriorLight();
        pitchedRoofJoins();
        System.out.println("ERYDON_COLUMN_LIGHTING_OK shared="+shared+" variableFieldFlatStepsObserved="+flatSteps+" rejectedForcedAoVariableSteps="+smoothSteps
                +" chosenFlatUniformSteps="+uniformProblems[1]+" rejectedForcedAoUniformSteps="+uniformProblems[3]
                +" actualIndiumShadeQuad=true lightCache=actualBlockStates voxelOwnership=cell meshArchitecture=unchanged");
    }

    private static int difference(int a,int b) {return Math.max(Math.abs((a&255)-(b&255)),Math.abs(((a>>>16)&255)-((b>>>16)&255)));}

    private enum Field { STEP, AFFINE, FULL_SKY, DARK, TORCH_ROOF, EMISSIVE_STATE, PLINTH_CAPS,
        PLINTH_OPEN, PLINTH_VENEER, PLINTH_PILLAR, ROOF_SEALED, ROOF_OPEN, COVERED_RAMP, ROOF_JOIN }

    private static void pitchedRoofJoins() throws Exception {
        var standard = new SlopeBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque());
        var shallowLow = new ShallowSlopeBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque(), ShallowSlopeBlock.Variant.LOWER);
        var shallowHigh = new ShallowSlopeBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque(), ShallowSlopeBlock.Variant.UPPER);
        var steepLow = new SlopeSteepBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque(), SlopeSteepBlock.Variant.LOWER);
        var steepHigh = new SlopeSteepBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque(), SlopeSteepBlock.Variant.UPPER);
        var slab = new SlabBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque());
        for (var block : java.util.List.of(standard, shallowLow, shallowHigh, steepLow, steepHigh, slab)) {
            StoneLightOcclusion.register("test_roof", block);
        }
        record Run(BlockState first, BlockState second, float start, float end, float rise, float nextEnd) { }
        var runs = java.util.List.of(
                new Run(standard.getDefaultState(), standard.getDefaultState(), 0, 1, 1, 1),
                new Run(shallowLow.getDefaultState(), shallowHigh.getDefaultState(), 0, 1, .5f, 1),
                new Run(steepHigh.getDefaultState(), steepLow.getDefaultState(), .5f, 1, 1, .5f),
                new Run(steepLow.getDefaultState(), steepHigh.getDefaultState(), 0, .5f, 1, 1));
        int checks = 0;
        for (BlockHalf half : BlockHalf.values()) for (int yaw = 0; yaw < 360; yaw += 90) {
            var turn = FixedSlopeRotation.of(half == BlockHalf.TOP ? 180 : 0, yaw);
            Direction facing = turn.mapFace(Direction.EAST);
            Direction outside = turn.mapFace(Direction.UP);
            BlockPos p = new BlockPos(15, 16, -17);
            for (Run run : runs) {
                boolean stacked = run.end == .5f;
                BlockPos next = (stacked ? p : p.offset(facing)).offset(outside.getOpposite());
                var first = run.first.with(Properties.HORIZONTAL_FACING, facing).with(Properties.BLOCK_HALF, half);
                var second = run.second.with(Properties.HORIZONTAL_FACING, facing).with(Properties.BLOCK_HALF, half);
                var fixture = new Fixture("pillar", true, Field.ROOF_JOIN, p);
                fixture.roof.put(p, first);
                fixture.roof.put(next, second);
                RealQuad a = roofPlane(turn, run.start, run.end, run.rise, 0);
                RealQuad b = roofPlane(turn, stacked ? .5f : 0, run.nextEnd, 1, 1 - run.rise);
                for (boolean smooth : new boolean[]{false, true}) {
                    var context = new LightContext(fixture.world, new Cache(fixture.world));
                    RealQuad near = shadeRoof(context, fixture.world, p, a, smooth);
                    RealQuad far = shadeRoof(context, fixture.world, next, b, smooth);
                    for (int i = 0; i < 2; i++) {
                        int light = near.lightmap(3 - i) & 255;
                        require(light == 8 * 16 && light == (far.lightmap(i) & 255),
                                "Mismatched light at " + first + " / " + second + " smooth=" + smooth);
                        require((near.lightmap(i) & 255) == (8 + outside.getOffsetY()) * 16,
                                "Fix flattened the gradient across a slope");
                        checks++;
                    }
                }
                if (stacked) continue;
                // A slab sealing the next slope must not turn the current cell into an exterior sample.
                fixture.roof.put(p.offset(facing), slab.getDefaultState().with(SlabBlock.TYPE,
                        half == BlockHalf.TOP ? SlabType.TOP : SlabType.BOTTOM));
                var covered = shadeRoof(new LightContext(fixture.world, new Cache(fixture.world)), fixture.world, p, a, true);
                require((covered.lightmap(2) & 255) == (8 + outside.getOffsetY()) * 16,
                        "Lighting crossed the solid side of a slab");
            }
        }
        System.out.println("ERYDON_PITCHED_ROOF_JOINS_OK shared=" + checks);
    }

    private static RealQuad roofPlane(FixedSlopeRotation turn, float x0, float x1, float y0, float y1) {
        RealQuad q = new RealQuad();
        q.cullFace(null).nominalFace(turn.mapFace(Direction.UP));
        turn.writePosition(q, 0, x0, y0, 0);
        turn.writePosition(q, 1, x0, y0, 1);
        turn.writePosition(q, 2, x1, y1, 1);
        turn.writePosition(q, 3, x1, y1, 0);
        return q;
    }

    private static RealQuad shadeRoof(LightContext context, BlockRenderView view, BlockPos p, RealQuad plane, boolean smooth) {
        RealQuad original = context.shade(plane, p, smooth);
        BlockState state = view.getBlockState(p);
        int scope = smooth ? SynapheiaRepeatBakedModel.pushReplayLighting(view, state, p)
                : ColumnMeshLighting.pushRoof(view, p, state.get(Properties.BLOCK_HALF));
        try {
            RealQuad result = context.shade(plane, p, smooth);
            for (int i = 0; i < 4; i++) {
                require((original.lightmap(i) >>> 16) == (result.lightmap(i) >>> 16)
                        && original.color(i) == result.color(i), "Roof join changed sky or AO");
            }
            require(ColumnMeshLighting.sampleCount() <= 18, "Roof drew outside the two exterior sample planes");
            return result;
        } finally {
            ColumnMeshLighting.restore(scope);
        }
    }

    private static void roofSurfacesUseExteriorLight() throws Exception {
        BlockPos owner = new BlockPos(15, 5, -17);
        BlockState replayedRoof = new ShallowSlopeBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque(),
                ShallowSlopeBlock.Variant.UPPER).getDefaultState();
        int cases = 0;
        int oldInteriorSamples = 0;
        for (Field field : new Field[]{Field.ROOF_SEALED, Field.ROOF_OPEN, Field.COVERED_RAMP}) {
            Fixture fixture = new Fixture("pillar", true, field, owner);
            LightContext context = new LightContext(fixture.world, new Cache(fixture.world));
            for (BlockHalf half : BlockHalf.values()) {
                Direction outside = half == BlockHalf.BOTTOM ? Direction.UP : Direction.DOWN;
                boolean covered = field == Field.COVERED_RAMP && outside == Direction.UP;
                int expected = fixture.world.getLightLevel(LightType.BLOCK, owner.offset(outside)) * 16;
                for (boolean smooth : new boolean[]{false, true}) {
                    for (float rise : new float[]{.5f, 1}) {
                        RealQuad plane = new RealQuad();
                        float high = outside == Direction.UP ? rise : 1 - rise;
                        float low = outside == Direction.UP ? 0 : 1;
                        float front = outside == Direction.UP ? 0 : 1;
                        float back = 1 - front;
                        plane.pos(0, 0, high, front).pos(1, 0, high, back)
                                .pos(2, 1, low, back).pos(3, 1, low, front)
                                .cullFace(null).nominalFace(outside.getOpposite());
                        RealQuad originalBack = context.shade(plane, owner, smooth);
                        plane.nominalFace(outside);
                        RealQuad original = context.shade(plane, owner, smooth);
                        int scope = smooth
                                ? SynapheiaRepeatBakedModel.pushReplayLighting(fixture.world,
                                        replayedRoof.with(ShallowSlopeBlock.HALF, half), owner)
                                : ColumnMeshLighting.pushRoof(fixture.world, owner, half);
                        try {
                            RealQuad exterior = context.shade(plane, owner, smooth);
                            RealQuad authored = context.shade(plane, owner, smooth, false, 0, 240, false);
                            RealQuad emissive = context.shade(plane, owner, smooth, false, 0, 0, true);
                            for (int vertex = 0; vertex < 4; vertex++) {
                                int oldLight = original.lightmap(vertex);
                                if (expected == 0 && (oldLight & 255) > 0) oldInteriorSamples++;
                                int expectedLight = covered ? oldLight : (oldLight & ~255) | expected;
                                require(exterior.lightmap(vertex) == expectedLight,
                                        "The roof face mixed indoor block light or changed its native skylight");
                                require(exterior.color(vertex) == original.color(vertex), "Roof sampling changed AO or diffuse shading");
                                require((authored.lightmap(vertex) & 255) == 240, "Roof sampling discarded authored light");
                                require(emissive.lightmap(vertex) == 0x00F000F0, "Roof sampling dimmed an emissive quad");
                            }
                            plane.nominalFace(outside.getOpposite());
                            RealQuad backFace = context.shade(plane, owner, smooth);
                            for (int vertex = 0; vertex < 4; vertex++) {
                                require(backFace.lightmap(vertex) == originalBack.lightmap(vertex), "Roof sampling affected the underside");
                            }
                        } finally {
                            ColumnMeshLighting.restore(scope);
                        }
                        cases++;
                    }
                }
            }
        }
        require(oldInteriorSamples > 0, "The roof fixture did not reproduce indoor light on a dark exterior");
        System.out.println("ERYDON_ROOF_EXTERIOR_LIGHT_OK cases=" + cases + " oldIndoorSamples=" + oldInteriorSamples
                + " synapheiaReplay=true");
    }

    private static void plinthCapsUseExteriorLight() throws Exception {
        BlockPos owner = new BlockPos(15, 0, -17);
        Fixture fixture = new Fixture("pillar", true, Field.PLINTH_CAPS, owner);
        LightContext context = new LightContext(fixture.world, new Cache(fixture.world));
        EktabronMeshGeometry.Prepared geometry = new EktabronMeshGeometry().prepare(IndigoRenderer.INSTANCE);
        int[] counts = new int[2];
        for (int diameter : new int[]{1, 8}) {
            for (EktabronLayout.Part part : EktabronLayout.parts(diameter)) {
                int index = EktabronLayout.partIndex(diameter, part.x(), part.z());
                geometry.cell(index, EktabronMeshGeometry.Role.SINGLE).shell().forEach(face -> {
                    Direction exterior = face.cullFace();
                    if (exterior != Direction.UP && exterior != Direction.DOWN) return;
                    int flat = context.shade(face, owner, false).lightmap(0);
                    require(flat == (exterior == Direction.UP ? 0x007000C0 : 0x00000050),
                            "Native flat light did not use the exposed face's light");
                    int oldScope = ColumnMeshLighting.push(fixture.world, owner);
                    try {
                        if (context.chosen(face, owner).lightmap(0) != flat) counts[1]++;
                    } finally {
                        ColumnMeshLighting.restore(oldScope);
                    }
                    int plinthScope = ColumnMeshLighting.pushPlinth(fixture.world, owner);
                    try {
                        RealQuad cap = context.chosen(face, owner);
                        for (int vertex = 0; vertex < 4; vertex++) {
                            require(cap.lightmap(vertex) == flat, "Plinth cap acquired light from the stone interior");
                        }
                    } finally {
                        ColumnMeshLighting.restore(plinthScope);
                    }
                    counts[0]++;
                });
            }
        }
        require(counts[0] > 100 && counts[0] == counts[1], "Plinth exterior-light fixture missed the original cap mismatch");
        System.out.println("ERYDON_EKTABRON_CAP_LIGHT_OK caps=" + counts[0] + " oldMismatches=" + counts[1]);
    }

    private static void plinthCapsRespectExteriorObstructions() throws Exception {
        BlockPos origin = new BlockPos(15, 5, -17);
        BlockState replayedPlinth = new EktabronBlock(AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque()).getDefaultState();
        EktabronMeshGeometry.Prepared geometry = new EktabronMeshGeometry().prepare(IndigoRenderer.INSTANCE);
        for (Field field : new Field[]{Field.PLINTH_OPEN, Field.PLINTH_VENEER, Field.PLINTH_PILLAR}) {
            Fixture fixture = new Fixture("pillar", true, field, origin);
            LightContext context = new LightContext(fixture.world, new Cache(fixture.world));
            int west = plinthTopCorner(context, fixture.world, geometry, origin, 0, 0, 1, 1, null);
            int east = plinthTopCorner(context, fixture.world, geometry, origin, 1, 1, 0, 0, replayedPlinth);
            switch (field) {
                case PLINTH_OPEN -> require(west == east && west == 0x00700080,
                        "The open corner must blend both light fields equally from either cap owner");
                case PLINTH_VENEER -> require(west == 0x00B00040 && east == 0x003000C0,
                        "The light behind a thin west-facing stone wall affected the other side's cap");
                case PLINTH_PILLAR -> require(west == east && west == 0x0085006B,
                        "A solid cell darkened the open corner or made its cap seam lose continuity");
                default -> throw new AssertionError(field);
            }
        }
        System.out.println("ERYDON_EKTABRON_CAP_BOUNDARIES_OK openSeam+directionalWall+opaqueCorner=true bothLightChannels=true");
    }

    private static int plinthTopCorner(LightContext context, BlockRenderView world, EktabronMeshGeometry.Prepared geometry,
                                      BlockPos origin, int cellX, int cellZ, int x, int z, BlockState replayedState) {
        BlockPos owner = origin.add(cellX, 0, cellZ);
        int part = EktabronLayout.partIndex(8, cellX, cellZ);
        int[] result = {-1};
        int scope = replayedState == null ? ColumnMeshLighting.pushPlinth(world, owner)
                : SynapheiaRepeatBakedModel.pushReplayLighting(world, replayedState, owner);
        try {
            geometry.cell(part, EktabronMeshGeometry.Role.SINGLE).shell().forEach(face -> {
                if (face.cullFace() != Direction.UP) return;
                RealQuad shaded = context.chosen(face, owner);
                for (int i = 0; i < 4; i++) {
                    if (face.x(i) != x || face.z(i) != z) continue;
                    int light = shaded.lightmap(i);
                    require(result[0] == -1 || result[0] == light, "Clipped faces disagree at their shared cap vertex");
                    result[0] = light;
                }
            });
        } finally {
            ColumnMeshLighting.restore(scope);
        }
        require(result[0] != -1, "Plinth cap fixture missed a shared corner");
        return result[0];
    }

    /** Closed-form fields are independent of the production interpolator's grid/weight implementation. */
    private static int expected(Field field,double x,double y,double z) {
        double sky=switch(field) {case AFFINE->7.5+x+y-z;case FULL_SKY,EMISSIVE_STATE->15;default->0;};
        double block=switch(field) {case AFFINE->5+x-y;case TORCH_ROOF->14-Math.abs(x+.5)-Math.abs(y-1.5)-Math.abs(z-1.5);case EMISSIVE_STATE->15;default->0;};
        return (int)Math.round(sky*16)<<16 | (int)Math.round(block*16);
    }

    private static void continuousWorldFields() throws Exception {
        int cases=0,vertices=0,shared=0,oldSeams=0,maxStep=0,foreignChecks=0,torchVertices=0;
        BlockPos[] origins={BlockPos.ORIGIN,new BlockPos(-2,-2,-2),new BlockPos(15,0,15),new BlockPos(-17,-2,-17)};
        for(Field field:new Field[]{Field.AFFINE,Field.FULL_SKY,Field.DARK,Field.TORCH_ROOF,Field.EMISSIVE_STATE})
            for(String suffix:DoubleColumnMeshBaker.SUFFIXES) {
                boolean pillar=suffix.equals("pillar");
                if((field==Field.DARK||field==Field.TORCH_ROOF||field==Field.EMISSIVE_STATE)&&!pillar)continue;
                int originCount=field==Field.FULL_SKY||field==Field.EMISSIVE_STATE||!pillar?1:origins.length;
                for(int originIndex=0;originIndex<originCount;originIndex++) {
                    BlockPos origin=origins[originIndex];
                    DoubleColumnMeshGeometry.Template template;
                    try(var reader=new InputStreamReader(ColumnMeshLightingLaunchChecks.class.getResourceAsStream(
                            "/assets/erydon/meshes/large_columns/"+suffix+".json"),StandardCharsets.UTF_8)) {
                        template=DoubleColumnMeshGeometry.parse(JsonParser.parseReader(reader).getAsJsonObject());
                    }
                    Fixture fixture=new Fixture(suffix,pillar,field,origin);
                    LightContext context=new LightContext(fixture.world,new Cache(fixture.world));
                    Map<String,Sample> seen=new HashMap<>(),oldSeen=new HashMap<>();
                    int[] counts={0,0,0,0,0,0,0};
                    for(int y=0;y<(pillar?3:2);y++)for(int x=0;x<2;x++)for(int z=0;z<2;z++) {
                        BlockPos owner=origin.add(x,y,z);
                        require(!ColumnMeshLighting.hasScope(),"Prior cell retained its lighting scope");
                        int depth=ColumnMeshLighting.push(fixture.world,owner);
                        try {
                        template.cell(IndigoRenderer.INSTANCE,pillar,pillar?0:y,x,z).mesh().forEach(source->{
                            RealQuad old=context.shade(source,owner,false);
                            int sampled=ColumnMeshLighting.sampleCount();
                            RealQuad foreign=context.foreign(source,owner);
                            require(ColumnMeshLighting.sampleCount()==sampled,"Foreign tag sampled the continuous light field");
                            RealQuad chosen=context.chosen(source,owner);
                            RealQuad authored=field==Field.DARK?context.chosen(source,owner,0x00C00090,false):null;
                            RealQuad emissive=field==Field.DARK?context.chosen(source,owner,0,true):null;
                            for(int v=0;v<4;v++) {
                                double wx=owner.getX()+(double)source.x(v),wy=owner.getY()+(double)source.y(v),wz=owner.getZ()+(double)source.z(v);
                                int wanted=expected(field,wx-origin.getX(),wy-origin.getY(),wz-origin.getZ());
                                require(difference(chosen.lightmap(v),wanted)<=1,"Actual post-render world light differs from closed-form field: "
                                        +field+" style="+suffix+" owner="+owner+" vertex="+v+" world="+wx+","+wy+","+wz
                                        +" actual="+Integer.toHexString(chosen.lightmap(v))+" expected="+Integer.toHexString(wanted));
                                require(chosen.color(v)==-1,"Continuous light correction added color/AO under oldLighting=false");
                                require(foreign.lightmap(v)==old.lightmap(v)&&foreign.color(v)==old.color(v),"Column correction modified a foreign-tag draw");
                                for(int vertex=0;vertex<4;vertex++)require(chosen.x(vertex)==source.x(vertex)&&chosen.y(vertex)==source.y(vertex)
                                                &&chosen.z(vertex)==source.z(vertex)&&chosen.u(vertex)==source.u(vertex)&&chosen.v(vertex)==source.v(vertex)
                                                &&chosen.normalX(vertex)==old.normalX(vertex)&&chosen.normalY(vertex)==old.normalY(vertex)
                                                &&chosen.normalZ(vertex)==old.normalZ(vertex),"World-light correction changed mesh/UV/normal fields");
                                String key=Math.round(wx*1000000.)+":"+Math.round(wy*1000000.)+":"+Math.round(wz*1000000.);
                                Sample previous=seen.putIfAbsent(key,new Sample(chosen.lightmap(v),chosen.color(v),owner));
                                Sample oldPrevious=oldSeen.putIfAbsent(key,new Sample(old.lightmap(v),old.color(v),owner));
                                if(previous!=null&&!previous.owner.equals(owner)) {
                                    int step=difference(previous.light,chosen.lightmap(v));
                                    require(step<=1,"Actual continuous light has a shared-cell/chunk seam "+field+" "+origin+" "+key);
                                    counts[1]++;counts[3]=Math.max(counts[3],step);
                                    if(difference(oldPrevious.light,old.lightmap(v))>1)counts[2]++;
                                }
                                if(field==Field.TORCH_ROOF) {
                                    require((chosen.lightmap(v)>>>16)==0&&(chosen.lightmap(v)&255)>0,"Roofed torch field became full-bright or lost local light");
                                    counts[5]++;
                                }
                                if(field==Field.DARK)require(chosen.lightmap(v)==0,"Dark world was made emissive");
                                if(authored!=null)require(authored.lightmap(v)==0x00C00090,"Custom authored vertex light was overwritten");
                                if(emissive!=null)require(emissive.lightmap(v)==0x00F000F0,"Emissive material lost native full brightness");
                                counts[0]++;counts[4]++;
                            }
                        });
                        require(ColumnMeshLighting.sampleCount()<=27,"Lighting emission exceeded its 3x3x3 sampling budget");
                        } finally { ColumnMeshLighting.restore(depth); }
                        require(!ColumnMeshLighting.hasScope(),"Completed cell retained lighting scope");
                    }
                    require(counts[1]>100,"Continuous fixture missed actual shared owner vertices");
                    vertices+=counts[0];shared+=counts[1];oldSeams+=counts[2];maxStep=Math.max(maxStep,counts[3]);foreignChecks+=counts[4];torchVertices+=counts[5];cases++;
                    System.out.println("ERYDON_COLUMN_CONTINUOUS_LIGHT_SAMPLE field="+field+" style="+suffix+" origin="+origin
                            +" vertices="+counts[0]+" shared="+counts[1]+" oldFlatSeams="+counts[2]+" maxChosenStep="+counts[3]);
                }
            }
        require(cases==24&&vertices>100000&&shared>1000&&oldSeams>100&&torchVertices>1000,"Incomplete continuous-light fixture coverage "+cases);
        scopeFailureAndNesting();
        System.out.println("ERYDON_COLUMN_CONTINUOUS_LIGHT_OK cases="+cases+" vertices="+vertices+" shared="+shared+" rejectedFlatSeams="+oldSeams
                    +" maxStep="+maxStep+" foreignTagChecks="+foreignChecks+" torchUnderRoof="+torchVertices+" negativeAndChunkEdges=true closedFormExpected=true actualPostShade=true emissive+authored=preserved maxCellSamples=27");
    }

    private static void scopeFailureAndNesting() throws Exception {
        Fixture fixture=new Fixture("pillar",true,Field.DARK,BlockPos.ORIGIN);
        LightContext context=new LightContext(fixture.world,new Cache(fixture.world));
        DoubleColumnMeshGeometry.Template template;
        try(var reader=new InputStreamReader(ColumnMeshLightingLaunchChecks.class.getResourceAsStream(
                "/assets/erydon/meshes/large_columns/pillar.json"),StandardCharsets.UTF_8)) {
            template=DoubleColumnMeshGeometry.parse(JsonParser.parseReader(reader).getAsJsonObject());
        }
        boolean[] checked={false};
        template.cell(IndigoRenderer.INSTANCE,true,0,0,0).mesh().forEach(source->{
            if(checked[0])return;checked[0]=true;
            context.shade(source,BlockPos.ORIGIN,false); // Prime only the renderer's native owner/offset cache.
            int outer=ColumnMeshLighting.push(fixture.world,BlockPos.ORIGIN);
            try {
                int reads=fixture.lightReads;
                context.foreign(source,BlockPos.ORIGIN);
                require(ColumnMeshLighting.sampleCount()==0&&fixture.lightReads==reads,"Foreign tag touched the world sampler");
                int inner=ColumnMeshLighting.push(fixture.world,new BlockPos(1,0,0));
                try {context.chosen(source,new BlockPos(1,0,0));}
                finally {ColumnMeshLighting.restore(inner);}
                require(ColumnMeshLighting.hasScope()&&ColumnMeshLighting.sampleCount()==0,"Nested draw corrupted the parent cell cache");
                fixture.failLightReads=true;
                boolean failed=false;
                try {context.chosen(source,BlockPos.ORIGIN);}
                catch(LightProbeFailure expected){failed=true;}
                require(failed,"World-light exception negative control was not exercised");
            } finally {fixture.failLightReads=false;ColumnMeshLighting.restore(outer);}
            require(!ColumnMeshLighting.hasScope(),"Failed lighting draw leaked its scope");
            int recovered=ColumnMeshLighting.push(fixture.world,BlockPos.ORIGIN);
            try {
                RealQuad result=context.chosen(source,BlockPos.ORIGIN);
                for(int vertex=0;vertex<4;vertex++)require(result.lightmap(vertex)==0,"Failed draw contaminated the next cell's light");
                require(ColumnMeshLighting.sampleCount()>0&&ColumnMeshLighting.sampleCount()<=27,"Recovered draw did not resample its own world");
            } finally {ColumnMeshLighting.restore(recovered);}
            require(!ColumnMeshLighting.hasScope(),"Recovered draw leaked its scope");
        });
        require(checked[0],"Missing real mesh quad for scoped-light failure controls");
    }

    private static final class LightProbeFailure extends RuntimeException { }

    private static final class Fixture {
        final BlockRenderView world;
        final Map<BlockPos, BlockState> roof = new HashMap<>();
        int lightReads;
        boolean failLightReads;
        Fixture(String suffix,boolean shaft,boolean uniform) {
            this(suffix,shaft,uniform?Field.FULL_SKY:Field.STEP,BlockPos.ORIGIN);
        }
        Fixture(String suffix,boolean shaft,Field field,BlockPos origin) {
            var settings=AbstractBlock.Settings.copy(Blocks.STONE).nonOpaque();
            if(field==Field.EMISSIVE_STATE)settings.emissiveLighting((state,view,pos)->true);
            DoubleCircularColumnBlock block=new DoubleCircularColumnBlock(settings);
            BlockState veneer;
            if (field == Field.PLINTH_VENEER) {
                LayerVerticalBlock divider = new LayerVerticalBlock(AbstractBlock.Settings.copy(Blocks.STONE));
                StoneLightOcclusion.register("test_vertical_divider", divider);
                veneer = divider.getDefaultState().with(LayerVerticalBlock.FACING, Direction.WEST);
            } else veneer = Blocks.AIR.getDefaultState();
            world=(BlockRenderView)Proxy.newProxyInstance(BlockRenderView.class.getClassLoader(),new Class<?>[]{BlockRenderView.class},
                    (proxy,method,args)->switch(method.getName()) {
                        case "getBlockState" -> {
                            BlockPos pos=(BlockPos)args[0];
                            if (field == Field.ROOF_JOIN) yield roof.getOrDefault(pos, Blocks.AIR.getDefaultState());
                            pos=pos.subtract(origin);
                            if (field == Field.COVERED_RAMP && pos.getY() == 1) yield Blocks.STONE.getDefaultState();
                            if(field==Field.PLINTH_CAPS && pos.getY()!=0)yield Blocks.AIR.getDefaultState();
                            if (pos.getY() == 1) {
                                if (field == Field.PLINTH_VENEER) yield pos.getX() == 1 ? veneer : Blocks.AIR.getDefaultState();
                                if (field == Field.PLINTH_PILLAR && pos.getX() == 1 && pos.getZ() == 0) yield Blocks.STONE.getDefaultState();
                                if (field == Field.PLINTH_OPEN || field == Field.PLINTH_PILLAR) yield Blocks.AIR.getDefaultState();
                            }
                            if(field==Field.TORCH_ROOF&&pos.getY()>=4)yield Blocks.STONE.getDefaultState();
                            if(field==Field.TORCH_ROOF&&pos.equals(new BlockPos(-1,1,1)))yield Blocks.TORCH.getDefaultState();
                            if(pos.getX()<0||pos.getX()>1||pos.getZ()<0||pos.getZ()>1||pos.getY()<0||pos.getY()>2)yield Blocks.AIR.getDefaultState();
                            var section=shaft?DoubleCircularColumnBlock.Section.SHAFT:suffix.startsWith("base")
                                    ?pos.getY()==0?DoubleCircularColumnBlock.Section.BASE_LOWER:DoubleCircularColumnBlock.Section.BASE_UPPER
                                    :pos.getY()==0?DoubleCircularColumnBlock.Section.CAPITAL_LOWER:DoubleCircularColumnBlock.Section.CAPITAL_UPPER;
                            yield block.getDefaultState().with(DoubleCircularColumnBlock.X,pos.getX()).with(DoubleCircularColumnBlock.Z,pos.getZ())
                                    .with(DoubleCircularColumnBlock.SECTION,section)
                                    .with(DoubleCircularColumnBlock.BASE,suffix.equals("base_narrow")?ColumnBlock.BaseStyle.NARROW:ColumnBlock.BaseStyle.FULL)
                                    .with(DoubleCircularColumnBlock.CAPITAL,suffix.equals("capital_guilloche")?ColumnBlock.CapitalStyle.GUILLOCHE:
                                            suffix.equals("capital_narrow")?ColumnBlock.CapitalStyle.NARROW:ColumnBlock.CapitalStyle.GEORGIAN);
                        }
                        case "getBrightness","getLightLevel" -> {
                            if(args[0] instanceof Direction)yield 1F; // Active shader oldLighting=false; no diffuse-axis hypothesis.
                            lightReads++;
                            if(failLightReads)throw new LightProbeFailure();
                            BlockPos p=(BlockPos)args[1];
                            p=p.subtract(origin);
                            int level=switch(field) {
                                case ROOF_JOIN -> args[0] == LightType.SKY ? 10 - p.getX() : 8 + p.getY();
                                case FULL_SKY->args[0]==LightType.SKY?15:0;
                                case DARK,EMISSIVE_STATE->0;
                                case AFFINE->args[0]==LightType.SKY?8+p.getX()+p.getY()-p.getZ():5+p.getX()-p.getY();
                                case TORCH_ROOF->args[0]==LightType.SKY?0:14-Math.abs(p.getX()+1)-Math.abs(p.getY()-1)-Math.abs(p.getZ()-1);
                                case STEP->args[0]==LightType.SKY?11+p.getY()-p.getZ()+(p.getX()>0?2:0):4+p.getX()+p.getY();
                                case PLINTH_CAPS -> args[0] == LightType.SKY ? (p.getY() > 0 ? 7 : 0)
                                        : p.getY() > 0 ? 12 : p.getY() == 0 ? 2 : 5;
                                case PLINTH_OPEN, PLINTH_VENEER, PLINTH_PILLAR -> {
                                    if (p.getY() != 1 || field == Field.PLINTH_PILLAR && p.getX() == 1 && p.getZ() == 0) yield 0;
                                    yield args[0] == LightType.SKY ? (p.getX() > 0 ? 3 : 11) : (p.getX() > 0 ? 12 : 4);
                                }
                                case ROOF_SEALED, ROOF_OPEN, COVERED_RAMP -> args[0] == LightType.SKY ? 8 + p.getY()
                                        : p.getY() > 0 ? (field == Field.ROOF_OPEN ? 4 : 0) : p.getY() == 0 ? 4 : 14;
                            };
                            yield Math.max(0,Math.min(15,level));
                        }
                        case "getFluidState" -> Fluids.EMPTY.getDefaultState();
                        case "getBlockEntity","getLightingProvider" -> null;
                        case "getColor" -> 0xFFFFFF;
                        case "getHeight" -> 256;
                        case "getBottomY" -> -64;
                        default -> throw new AssertionError("Unexpected light fixture access "+method.getName());
                    });
        }
    }

    private static final class Cache extends LightDataAccess {
        private final Map<Long,Integer> values=new HashMap<>();
        Cache(BlockRenderView world){this.world=world;}
        @Override public int get(int x,int y,int z){return values.computeIfAbsent(BlockPos.asLong(x,y,z),ignored->compute(x,y,z));}
    }

    private static final class LightContext extends AbstractBlockRenderContext {
        private final LightDataAccess cache;
        LightContext(BlockRenderView world,LightDataAccess cache) throws Exception {
            this.cache=cache;
            var unsafeField=sun.misc.Unsafe.class.getDeclaredField("theUnsafe");unsafeField.setAccessible(true);
            blockInfo=(BlockRenderInfo)((sun.misc.Unsafe)unsafeField.get(null)).allocateInstance(BlockRenderInfo.class);
            blockInfo.blockView=world;blockInfo.blockPos=BlockPos.ORIGIN;blockInfo.blockState=world.getBlockState(BlockPos.ORIGIN);
            aoCalc=new AoCalculator(blockInfo,cache);
        }
        RealQuad shade(QuadView source,BlockPos pos,boolean smooth) {return shade(source,pos,smooth,false);}
        RealQuad shade(QuadView source,BlockPos pos,boolean smooth,boolean disableDiffuse) {
            return shade(source,pos,smooth,disableDiffuse,0,0,false);
        }
        RealQuad chosen(QuadView source,BlockPos pos){return chosen(source,pos,0,false);}
        RealQuad chosen(QuadView source,BlockPos pos,int authored,boolean emissive){return shade(source,pos,false,false,source.tag(),authored,emissive);}
        RealQuad foreign(QuadView source,BlockPos pos){return shade(source,pos,false,false,0x0DAE0000,0,false);}
        private RealQuad shade(QuadView source,BlockPos pos,boolean smooth,boolean disableDiffuse,int tag,int authored,boolean emissive) {
            blockInfo.blockPos=pos;blockInfo.blockState=blockInfo.blockView.getBlockState(pos);aoCalc.clear();
            RealQuad quad=new RealQuad();
            quad.material(IndiumRenderer.INSTANCE.materialFinder().ambientOcclusion(smooth?TriState.TRUE:TriState.FALSE).disableDiffuse(disableDiffuse).emissive(emissive).find());
            quad.cullFace(source.cullFace()).nominalFace(source.nominalFace()).tag(tag);
            for(int vertex=0;vertex<4;vertex++) {
                quad.pos(vertex,source.x(vertex),source.y(vertex),source.z(vertex)).uv(vertex,source.u(vertex),source.v(vertex))
                        .normal(vertex,source.normalX(vertex),source.normalY(vertex),source.normalZ(vertex)).color(vertex,-1).lightmap(vertex,authored);
            }
            shadeQuad(quad,false,smooth,emissive);return quad;
        }
        @Override protected LightDataAccess getLightCache(){return cache;}
        @Override protected void bufferQuad(MutableQuadViewImpl quad,Material material){throw new AssertionError("Lighting fixture must stop before buffer output");}
    }

    private static final class RealQuad extends MutableQuadViewImpl {
        RealQuad(){data=new int[EncodingFormat.TOTAL_STRIDE];clear();}
        @Override public void emitDirectly(){throw new AssertionError("Unexpected lighting fixture emission");}
    }
    private static void require(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
