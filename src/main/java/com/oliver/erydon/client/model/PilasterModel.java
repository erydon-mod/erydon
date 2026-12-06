package com.oliver.erydon.client.model;

import com.google.gson.*;
import com.oliver.erydon.block.ColumnComponents;
import com.oliver.erydon.client.pom.ColumnMeshNormalTransport;
import net.fabricmc.fabric.api.client.model.loading.v1.PreparableModelLoadingPlugin;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.mesh.*;
import net.fabricmc.fabric.api.renderer.v1.model.ForwardingBakedModel;
import net.fabricmc.fabric.api.renderer.v1.render.RenderContext;
import net.minecraft.block.BlockState;
import net.minecraft.client.render.model.*;
import net.minecraft.client.texture.Sprite;
import net.minecraft.client.util.ModelIdentifier;
import net.minecraft.item.ItemStack;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.*;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.BlockRenderView;
import java.util.*;
import java.util.concurrent.*;
import java.util.function.Supplier;

public final class PilasterModel extends ForwardingBakedModel {
    record Face(Direction dir,float nx,float ny,float nz,float[][] v) {
        void draw(QuadEmitter e) {
            for(int i=0;i<4;i++) {
                float[] p=v[i%3];
                e.pos(i,p[0],p[1],p[2]).uv(i,p[3],p[4]).normal(i,nx,ny,nz).color(i,-1);
            }
            // Component culling shapes aren't full-face masks for projecting ornaments.
            e.cullFace(null).nominalFace(dir).tag(ColumnMeshNormalTransport.tag(dir)).emit();
        }
        BakedQuad bake(Sprite s) {
            int[] a=new int[32];
            for(int i=0;i<4;i++) {
                float[] p=v[i%3]; int j=i*8;
                for(int k=0;k<3;k++) a[j+k]=Float.floatToIntBits(p[k]);
                a[j+3]=-1;
                a[j+4]=Float.floatToIntBits(s.getFrameU(16*p[3]));
                a[j+5]=Float.floatToIntBits(s.getFrameV(16*p[4]));
                a[j+7]=(Math.round(nx*127)&255)|((Math.round(ny*127)&255)<<8)|((Math.round(nz*127)&255)<<16);
            }
            return new BakedQuad(a,-1,dir,s,true);
        }
    }
    record Pose(List<Face> faces,Mesh mesh) {}
    private final Map<String,Pose[]> roles;
    private final Map<Pose,List<BakedQuad>> preview=Collections.synchronizedMap(new IdentityHashMap<>());
    private final RenderContext.QuadTransform texture;
    PilasterModel(BakedModel seed,Map<String,Pose[]> roles) {
        wrapped=seed; this.roles=roles;
        texture=q->{q.spriteBake(seed.getParticleSprite(),MutableQuadView.BAKE_NORMALIZED);return true;};
    }
    static Pose pose(JsonArray src,int turns) {
        var pts=src.get(0).getAsJsonArray();
        var renderer=RendererAccess.INSTANCE.getRenderer();
        var builder=renderer==null?null:renderer.meshBuilder();
        List<Face> faces=new ArrayList<>();
        for(var el:src.get(1).getAsJsonArray()) {
            var a=el.getAsJsonArray();
            float nx=a.get(0).getAsFloat(),ny=a.get(1).getAsFloat(),nz=a.get(2).getAsFloat();
            Direction dir=Direction.getFacing(nx,ny,nz);
            for(int k=0;k<turns;k++){float old=nx;nx=-nz;nz=old;if(dir.getAxis()!=Direction.Axis.Y)dir=dir.rotateYClockwise();}
            float[][] v=new float[3][5];
            for(int i=0;i<3;i++) {
                var pt=pts.get(a.get(i+3).getAsInt()).getAsJsonArray();
                float[] p=v[i];
                for(int k=0;k<3;k++)p[k]=pt.get(k).getAsInt()/1048576f;
                for(int k=0;k<turns;k++){float old=p[0];p[0]=1-p[2];p[2]=old;}
                p[3]=switch(dir){case NORTH->1-p[0];case EAST->1-p[2];case WEST->p[2];default->p[0];};
                p[4]=switch(dir){case UP->p[2];case DOWN->1-p[2];default->1-p[1];};
            }
            for(int k=3;k<=4;k++){
                int cell=(int)Math.floor(((double)v[0][k]+v[1][k]+v[2][k])/3);
                for(float[] p:v)p[k]-=cell;
            }
            var face=new Face(dir,nx,ny,nz,v);
            faces.add(face);
            if(builder!=null)face.draw(builder.getEmitter());
        }
        return new Pose(List.copyOf(faces),builder==null?null:builder.build());
    }
    public static void register() {
        Identifier phase=new Identifier("erydon","pilaster_geometry");
        PreparableModelLoadingPlugin.<JsonObject>register((rm,ex)->CompletableFuture.supplyAsync(()->{
            var id=new Identifier("erydon","meshes/pilaster.json");
            try(var r=rm.getResource(id).orElseThrow().getReader()){return JsonParser.parseReader(r).getAsJsonObject();}
            catch(java.io.IOException e){throw new IllegalStateException(id.toString(),e);}
        },ex),(data,ctx)->{
            Map<String,Pose[]> roles=new HashMap<>();
            data.entrySet().forEach(entry->{
                Pose[] p=new Pose[4]; Direction f=Direction.NORTH;
                for(int k=0;k<4;k++,f=f.rotateYClockwise())p[f.getHorizontal()]=pose(entry.getValue().getAsJsonArray(),k);
                roles.put(entry.getKey(),p);
            });
            var cache=new DynamicBakedModelCache();
            var event=ctx.modifyModelAfterBake();
            event.addPhaseOrdering(phase,SynapheiaModelLoadingPlugin.CTM_PHASE);
            event.register(phase,(model,c)->c.id() instanceof ModelIdentifier id && "erydon".equals(id.getNamespace())
                    && ColumnComponents.pilaster(id.getPath()) ? cache.wrap(id,model,m->new PilasterModel(m,roles)):model);
        });
    }
    private Pose pose(BlockState s){
        return roles.get(s==null?"base":ColumnComponents.pilasterSuffix(s))
                [(s==null?Direction.NORTH:s.get(Properties.HORIZONTAL_FACING)).getHorizontal()];
    }
    @Override public boolean isVanillaAdapter(){return false;}
    private void emit(RenderContext ctx,Pose p){
        ctx.pushTransform(texture);
        try{if(p.mesh!=null)p.mesh.outputTo(ctx.getEmitter());else for(Face f:p.faces)f.draw(ctx.getEmitter());}
        finally{ctx.popTransform();}
    }
    @Override public void emitBlockQuads(BlockRenderView w,BlockState s,BlockPos p,Supplier<Random> r,RenderContext c){emit(c,pose(s));}
    @Override public void emitItemQuads(ItemStack s,Supplier<Random> r,RenderContext c){emit(c,pose(null));}
    @Override public List<BakedQuad> getQuads(BlockState s,Direction f,Random r){
        return f!=null?List.of():preview.computeIfAbsent(pose(s),p->p.faces.stream().map(q->q.bake(getParticleSprite())).toList());
    }
}
