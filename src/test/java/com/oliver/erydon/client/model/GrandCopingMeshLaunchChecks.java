package com.oliver.erydon.client.model;

import com.oliver.erydon.block.CopingBlock;
import com.oliver.erydon.block.CopingDesign;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.fabricmc.fabric.api.renderer.v1.model.SpriteFinder;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.fabricmc.fabric.impl.client.indigo.renderer.IndigoRenderer;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.EncodingFormat;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.MutableQuadViewImpl;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.client.render.model.BakedModel;
import net.minecraft.client.texture.NativeImage;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.texture.SpriteContents;
import net.minecraft.client.texture.SpriteDimensions;
import net.minecraft.client.resource.metadata.AnimationResourceMetadata;
import net.minecraft.resource.DirectoryResourcePack;
import net.minecraft.resource.LifecycledResourceManagerImpl;
import net.minecraft.resource.ResourceType;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;

import java.lang.reflect.Proxy;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** The production loader, placed renderer and real Indigo mesh decoder retain Grand's triangular caps. */
public final class GrandCopingMeshLaunchChecks {
    private record Quad(float[][] points,Direction plane,Direction light,Vec3d[] normals) { }

    public static void run(CopingBlock original,CopingBlock grand) throws Exception {
        if(RendererAccess.INSTANCE.getRenderer()==null) RendererAccess.INSTANCE.registerRenderer(IndigoRenderer.INSTANCE);
        String anchor="assets/erydon/authoring_models/block/coping/georgian_grand/coping_georgian_grand_flat.json";
        Path root=Path.of(GrandCopingMeshLaunchChecks.class.getClassLoader().getResource(anchor).toURI());
        for(int i=0;i<Path.of(anchor).getNameCount();i++) root=root.getParent();
        try(var resources=new LifecycledResourceManagerImpl(ResourceType.CLIENT_RESOURCES,List.of(new DirectoryResourcePack("erydon",root,true)));
            var contents=new SpriteContents(new Identifier("erydon","block/glacium_block"),new SpriteDimensions(16,16),
                    new NativeImage(16,16,false),AnimationResourceMetadata.EMPTY)) {
            var designs=CopingModelLoadingPlugin.load(resources,Runnable::run).join();
            require(designs.size()==2 && designs.get(CopingDesign.GEORGIAN_GRAND).size()==CopingBlock.Surface.values().length,
                    "The production coping loader omitted a design or support profile");
            Sprite sprite=new Sprite(new Identifier("erydon","grand_coping_probe_atlas"),contents,64,64,16,32) {};
            BakedModel particle=(BakedModel) Proxy.newProxyInstance(BakedModel.class.getClassLoader(),new Class<?>[]{BakedModel.class},
                    (proxy,method,args) -> {
                        if(method.getName().equals("getParticleSprite")) return sprite;
                        if(method.getReturnType()==boolean.class) return true;
                        throw new AssertionError("Unexpected source model query "+method);
                    });
            var renderer=new CopingBakedModel(particle,designs.get(CopingDesign.GEORGIAN_GRAND));
            pitchCorners(original,new CopingBakedModel(particle,designs.get(CopingDesign.GEORGIAN)),sprite);
            pitchCorners(grand,renderer,sprite);
            Identifier id=new Identifier("erydon","glacium_coping_georgian_grand");
            int cases=0,triangles=0,projectionWitnesses=0;
            for(var profile:CopingBlock.Surface.values()) for(Direction facing:Direction.Type.HORIZONTAL) {
                BlockState state=grand.getDefaultState().with(CopingBlock.SURFACE,profile).with(CopingBlock.FACING,facing);
                List<Quad> emitted=emit(renderer,state,Map.of(BlockPos.ORIGIN,state),sprite);
                require(!emitted.isEmpty(),"A Grand support profile disappeared: "+profile+" "+facing);
                var fallback=renderer.getQuads(state,null,Random.create(0));
                require(emitted.size()==fallback.size(),"Fabric and Axiom lost different Grand faces");
                int capTriangles=0;
                for(int q=0;q<emitted.size();q++) {
                    var quad=emitted.get(q); int[] data=fallback.get(q).getVertexData();
                    for(int vertex=0;vertex<4;vertex++) for(int axis=0;axis<3;axis++)
                        require(Math.abs(quad.points[vertex][axis]-Float.intBitsToFloat(data[vertex*8+axis]))<.000003,
                                "Grand Fabric/Axiom positions diverged: "+profile+" "+facing);
                    require(quad.plane!=null,"Grand lost its texture plane tag");
                    if(unique(quad.points)==3) {
                        Vec3d normal=areaVector(quad.points);
                        require(normal.length()>2e-9,"A cap triangle collapsed during mesh replay");
                        if(!profile.aligned()) {
                            double projected=normal.dotProduct(Vec3d.of(quad.plane.getVector()));
                            require(projected>=normal.length()/Math.sqrt(3)-1e-9,
                                    "Corner texture projected edge-on: "+profile+" "+facing+" "+quad.plane);
                        }
                        // The ordered vertex comparison above also preserves winding;
                        // a renderer reversal cannot pass as the same triangle.
                        capTriangles++;
                    }
                    require(SynapheiaRepeatBakedModel.repeatProjectionFace(id,quad.light,null,CopingTexturePlane.tag(quad.plane))==quad.plane,
                            "CTM projected a Grand cap using its slanted lighting face");
                    if(quad.light!=quad.plane) projectionWitnesses++;
                }
                require(capTriangles>=32,"Real mesh emission lost an authored triangular corner: "+profile+" "+facing+" count="+capTriangles);
                triangles+=capTriangles; cases++;
            }
            for(Direction facing:Direction.Type.HORIZONTAL) {
                BlockState state=grand.getDefaultState().with(CopingBlock.FACING,facing);
                Map<BlockPos,BlockState> cluster=new HashMap<>(); cluster.put(BlockPos.ORIGIN,state);
                for(Direction direction:Direction.Type.HORIZONTAL) cluster.put(BlockPos.ORIGIN.offset(direction),state);
                List<Quad> joined=emit(renderer,state,cluster,sprite);
                require(!joined.isEmpty(),"Joining all Grand edges removed the cap body");
                require(joined.stream().noneMatch(q -> unique(q.points)==3),"A fully concealed free-corner cap remained in a joined cluster");
                cases++;
            }
            require(projectionWitnesses>0,"CTM plane proof never exercised a slanted face");
            System.out.println("ERYDON_GRAND_COPING_MESH_OK cases="+cases+" retainedTriangles="+triangles
                    +" slantedTexturePlaneWitnesses="+projectionWitnesses
                    +" FabricAxiomOrderedPositions=3e-6 winding=preserved allFacings=true productionLoader=bothDesigns");
        }
    }

    private static void pitchCorners(CopingBlock block,CopingBakedModel renderer,Sprite sprite) throws Exception {
        int cases=0;
        for(Direction a:Direction.Type.HORIZONTAL) for(Direction b:List.of(a.rotateYClockwise(),a.rotateYCounterclockwise())) {
            for(var pair:List.of(new double[]{1,1},new double[]{-1,-1},new double[]{1,-1},
                    new double[]{.5,2},new double[]{-2,1},new double[]{-2,-1},new double[]{.5,-.5})) {
                boolean half=pair[0]==.5 && pair[1]==-.5;
                var flat=block.getDefaultState().with(CopingBlock.SURFACE,half ? CopingBlock.Surface.FLAT_HALF : CopingBlock.Surface.FLAT);
                Map<BlockPos,BlockState> blocks=new HashMap<>();
                blocks.put(BlockPos.ORIGIN,flat);
                BlockPos first=ramp(blocks,flat,a,pair[0],half),second=ramp(blocks,flat,b,pair[1],half);
                double h=block.design().thickness();
                double ka=Math.tan(Math.atan(pair[0])/2),kb=Math.tan(Math.atan(pair[1])/2);
                Vec3d up=new Vec3d(0,1,0),da=Vec3d.of(a.getVector()),db=Vec3d.of(b.getVector());
                Vec3d corner=new Vec3d(.5,h+(half ? -.5 : 0),.5).add(da.multiply(.5+h*ka)).add(db.multiply(.5+h*kb));
                Vec3d normal=up.add(da.multiply(ka)).add(db.multiply(kb)).normalize();
                for(BlockPos owner:blocks.keySet()) {
                    var mesh=emit(renderer,blocks.get(owner),blocks,sprite,owner);
                    String label=block.design()+" "+a+"/"+b+" "+java.util.Arrays.toString(pair)+" owner="+owner;
                    require(hasTopVertex(mesh,corner,normal),"Three-way coping tip or lighting seam lost: "+label);
                    if(!owner.equals(second)) require(hasTopVertex(mesh,corner.subtract(db.multiply(.4+h*kb)),
                            up.add(da.multiply(ka)).normalize()),"First coping seam lost: "+label);
                    if(!owner.equals(first)) require(hasTopVertex(mesh,corner.subtract(da.multiply(.4+h*ka)),
                            up.add(db.multiply(kb)).normalize()),"Second coping seam lost: "+label);
                    if(!owner.equals(BlockPos.ORIGIN)) {
                        checkSideProjection(mesh,owner.equals(first) ? a : b,label);
                        // The outside top edge of the base (Grand's lower lip)
                        // must turn once, at the same point on the two slopes.
                        double band=(block.design()==CopingDesign.GEORGIAN ? 1.944 : 4.594)/16;
                        double ra=block.design().overhang()/Math.max(1,Math.abs(pair[0]));
                        double rb=block.design().overhang()/Math.max(1,Math.abs(pair[1]));
                        Vec3d lip=corner.add(da.multiply(ra+(band-h)*ka)).add(db.multiply(rb+(band-h)*kb))
                                .add(0,band-h-(pair[0]*ra+pair[1]*rb)/2,0);
                        require(mesh.stream().filter(q -> q.plane==Direction.UP).flatMap(q -> java.util.Arrays.stream(q.points))
                                .anyMatch(p -> lip.squaredDistanceTo(p[0],p[1],p[2])<1e-9),"Unmatched corner overhang: "+label);
                    }
                }
                cases++;
            }
        }
        System.out.println("ERYDON_COPING_PITCH_CORNERS_OK "+block.design()+" corners="+cases);
    }

    private static BlockPos ramp(Map<BlockPos,BlockState> blocks,BlockState flat,Direction side,double grade,boolean half) {
        var profile=Math.abs(grade)==1 ? CopingBlock.Surface.SLOPE : Math.abs(grade)==2
                ? (grade>0 ? CopingBlock.Surface.STEEP_LOWER : CopingBlock.Surface.STEEP_UPPER)
                : ((grade>0)==half ? CopingBlock.Surface.SHALLOW_LOWER : CopingBlock.Surface.SHALLOW_UPPER);
        boolean offset=grade==-2;
        BlockPos owner=(offset ? BlockPos.ORIGIN : BlockPos.ORIGIN.offset(side)).up(grade<0 && !half ? 1 : 0);
        blocks.put(owner,flat.with(CopingBlock.SURFACE,profile).with(CopingBlock.FACING,grade<0 ? side.getOpposite() : side)
                .with(CopingBlock.OFFSET,offset));
        return owner;
    }

    private static boolean hasTopVertex(List<Quad> mesh,Vec3d target,Vec3d normal) {
        for(var quad:mesh) if(quad.plane==Direction.UP) for(int i=0;i<4;i++) {
            var v=quad.points[i];
            if(target.squaredDistanceTo(v[0],v[1],v[2])<1e-9 && quad.normals[i]!=null && normal.distanceTo(quad.normals[i])<.016)
                return true;
        }
        return false;
    }

    private static List<Quad> emit(CopingBakedModel renderer,BlockState state,Map<BlockPos,BlockState> blocks,Sprite sprite) throws Exception {
        return emit(renderer,state,blocks,sprite,BlockPos.ORIGIN);
    }

    private static List<Quad> emit(CopingBakedModel renderer,BlockState state,Map<BlockPos,BlockState> blocks,Sprite sprite,BlockPos owner) throws Exception {
        var builder=IndigoRenderer.INSTANCE.meshBuilder(); var destination=builder.getEmitter();
        var transforms=new ArrayDeque<RenderContext.QuadTransform>();
        QuadEmitter emitter=new MutableQuadViewImpl() {
            { data=new int[EncodingFormat.TOTAL_STRIDE]; clear(); }
            @Override public void emitDirectly() {
                for(var transform:transforms) if(!transform.transform(this)) return;
                destination.copyFrom(this).emit();
            }
        };
        SpriteFinder finder=(SpriteFinder) Proxy.newProxyInstance(SpriteFinder.class.getClassLoader(),new Class<?>[]{SpriteFinder.class},
                (proxy,method,args) -> sprite);
        RenderContext context=(RenderContext) Proxy.newProxyInstance(RenderContext.class.getClassLoader(),new Class<?>[]{RenderContext.class},
                (proxy,method,args) -> switch(method.getName()) {
                    case "getEmitter" -> emitter;
                    case "pushTransform" -> {
                        var transform=(RenderContext.QuadTransform)args[0];
                        if(transform instanceof WorldAlignedYRotation) {
                            var field=WorldAlignedYRotation.class.getDeclaredField("spriteFinder"); field.setAccessible(true); field.set(transform,finder);
                        }
                        transforms.push(transform); yield null;
                    }
                    case "popTransform" -> { transforms.pop(); yield null; }
                    case "hasTransform" -> !transforms.isEmpty();
                    case "isFaceCulled" -> false;
                    default -> throw new AssertionError("Unexpected Grand render context query "+method);
                });
        BlockRenderView view=(BlockRenderView) Proxy.newProxyInstance(BlockRenderView.class.getClassLoader(),new Class<?>[]{BlockRenderView.class},
                (proxy,method,args) -> switch(method.getName()) {
                    case "getBlockState" -> blocks.getOrDefault(args[0],Blocks.AIR.getDefaultState());
                    case "getFluidState" -> blocks.getOrDefault(args[0],Blocks.AIR.getDefaultState()).getFluidState();
                    case "getBlockEntity" -> null;
                    default -> throw new AssertionError("Unexpected Grand neighbour query "+method);
                });
        renderer.emitBlockQuads(view,state,owner,() -> Random.create(0),context);
        require(transforms.isEmpty(),"Grand renderer leaked a transform");
        List<Quad> result=new ArrayList<>();
        builder.build().forEach(quad -> {
            float[][] points=new float[4][3];
            Vec3d[] normals=new Vec3d[4];
            for(int vertex=0;vertex<4;vertex++) {
                points[vertex][0]=owner.getX()+quad.x(vertex);
                points[vertex][1]=owner.getY()+quad.y(vertex);
                points[vertex][2]=owner.getZ()+quad.z(vertex);
                if(quad.hasNormal(vertex)) normals[vertex]=new Vec3d(quad.normalX(vertex),quad.normalY(vertex),quad.normalZ(vertex));
            }
            result.add(new Quad(points,CopingTexturePlane.face(quad.tag()),quad.lightFace(),normals));
        });
        return result;
    }

    private static int unique(float[][] points) {
        List<float[]> found=new ArrayList<>();
        for(var point:points) if(found.stream().noneMatch(other -> Math.abs(other[0]-point[0])<.0000001
                && Math.abs(other[1]-point[1])<.0000001 && Math.abs(other[2]-point[2])<.0000001)) found.add(point);
        return found.size();
    }
    private static void checkSideProjection(List<Quad> mesh,Direction run,String label) {
        Vec3d cross=Vec3d.of(run.rotateYClockwise().getVector());
        int bevels=0;
        for(var quad:mesh) {
            Vec3d normal=areaVector(quad.points);
            // The broad 67.5-degree side bevels retain their slope outside the mitre.
            double side=normal.dotProduct(cross);
            if(Math.abs(Math.abs(side)/normal.length()-Math.sin(Math.toRadians(67.5)))<.0001) {
                require(quad.plane==(side>0 ? run.rotateYClockwise() : run.rotateYCounterclockwise()),
                        "Coping bevel projected across its narrow edge: "+label);
                bevels++;
            }
        }
        require(bevels>0,"No sloping side bevels checked: "+label);
    }

    private static Vec3d areaVector(float[][] p) {
        Vec3d a=new Vec3d(p[1][0]-p[0][0],p[1][1]-p[0][1],p[1][2]-p[0][2]);
        Vec3d b=new Vec3d(p[2][0]-p[0][0],p[2][1]-p[0][1],p[2][2]-p[0][2]);
        return a.crossProduct(b);
    }
    private static void require(boolean condition,String message) { if(!condition) throw new AssertionError(message); }
}
