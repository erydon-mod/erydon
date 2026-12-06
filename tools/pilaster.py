"""Generate ERYDON pilaster shells, interaction solids and model bindings. Run from repo root."""
import argparse
from collections import defaultdict
import hashlib
import json
import math
from pathlib import Path

import manifold3d as md
import numpy as np
import shapely as sh
from generate_column_surround_shapes import merge_rows
from normalize_java_model_bounds import rendered_corners, rotation_matrix

J = Path("src/main/java/com/oliver/erydon")
A = Path("src/main/resources/assets/erydon")
C = A / "models/block/column/circular"
M = md.Manifold
Q = 1 << 20                       # mesh position units per block
BANDS = dict(pillar=(0, 16), base=(6, 16), base_narrow=(6, 16),
             plinth=(6, 10), capital=(0, 10), capital_narrow=(0, 10),
             capital_guilloche=(0, 7))
pending = {}


def require(ok, msg):
    if not ok:
        raise SystemExit(str(msg))


def current(p):
    return p.read_bytes() if p.exists() else None


def create(p, data):
    if not isinstance(data, str):
        data = json.dumps(data, separators=(",", ":"), allow_nan=False) + "\n"
    b = data.encode()
    old = current(p)
    require(old is None or old.replace(b"\r\n", b"\n") == b, f"new-file collision: {p}")
    pending[p] = old, old if old is not None else b


def anchor_replace(payload, old, new, path):
    import re
    spec = br"\r?\n".join(re.escape(line) for line in old.encode("utf-8").split(b"\n"))
    matches = list(re.finditer(spec, payload))
    if len(matches) != 1:
        raise ValueError(f"{path}: expected one preimage: {old[:160]!r}, found {len(matches)}")
    span = matches[0]
    vicinity = span.group() if b"\n" in span.group() else payload[span.end():].partition(b"\n")[0] + b"\n"
    newline = b"\r\n" if b"\r\n" in vicinity else b"\n"
    after = new.encode("utf-8").replace(b"\n", newline)
    return payload[:span.start()] + after + payload[span.end():]


def edit(name, digest, pairs):
    p = J / name
    raw = p.read_bytes()

    def matches(payload):
        lf = payload.replace(b"\r\n", b"\n")
        return any(hashlib.sha256(v).hexdigest() == digest
                   for v in (payload, lf, lf.replace(b"\n", b"\r\n")))

    try:
        if matches(raw):
            s = raw
            for a, b in pairs:
                s = anchor_replace(s, a, b, p)
            pending[p] = raw, s
        else:
            s = raw
            for a, b in reversed(pairs):
                s = anchor_replace(s, b, a, p)
            require(matches(s), f"preimage mismatch: {p}")
            pending[p] = raw, raw
    except ValueError as e:
        raise SystemExit(str(e)) from e


def read(p):
    return json.loads(p.read_bytes().decode("utf-8-sig"))


def elements(role):
    return read(C / f"column_circular_{role}.json")["elements"]


def shaft():
    # Sample one actual flute, not the AABB of an unrotated Blockbench strip.
    strips = []
    for e in elements("pillar"):
        if e["from"][1] < 8 < e["to"][1]:
            require(e.get("rotation", {}).get("axis", "y") == "y", "non-prismatic shaft")
            strips.append(sh.MultiPoint([(x, z) for x, _, z in rendered_corners(e)]).convex_hull)
    section = sh.union_all(strips)
    radii = []
    for i in range(9):
        t = (8-i)*math.pi/128
        ray = sh.LineString([(8, 8), (8+16*math.cos(t), 8-16*math.sin(t))])
        pts = sh.get_coordinates(section.intersection(ray))
        radii.append(float(np.linalg.norm(pts-8, axis=1).max()))
    ratios = [round(min(1, r/radii[0]), 6) for r in radii]
    require(min(ratios) < .99 and min(ratios) > .7, "unexpected circular flute")
    ring = []
    for k in range(256):
        t = k*math.pi/128
        r = 8*ratios[min(k % 16, 16-k % 16)]
        ring.append([round(r*math.cos(t), 6), round(r*math.sin(t), 6)])
    return md.CrossSection([np.array(ring)]), 8/radii[0], ratios, ring


def slab(lo, hi, front=False):
    return M.cube((128, 64 if front else 128, hi-lo)).translate(
        (-64, 0 if front else -64, lo))


def ornament(role, scale):
    boxes = []
    for e in elements(role):
        rot = e.get("rotation", {})
        require(not rot.get("rescale"), "rescaled element")
        lo, hi = np.array([e["from"], e["to"]], dtype=float)
        axis = rot.get("axis", "y")
        if axis == "y":
            # Fold the native overlap-avoidance Y staggers on half-pixel ledges.
            for v in (lo, hi):
                level = round(2*v[1])/2
                if abs(v[1]-level) <= .018:
                    v[1] = level
        if not e.get("faces") or min(hi-lo) <= 0:
            continue
        mat = np.array(rotation_matrix(axis, rot.get("angle", 0)))
        pivot = np.array(rot.get("origin", (8, 8, 8)))
        boxes.append(M.cube(hi-lo).transform(np.column_stack((mat, pivot+mat@(lo-pivot)))))
    body = M.batch_boolean(boxes, md.OpType.Add)
    # Right handed CSG coordinates: transverse X, outward depth, height.
    return body.transform([[scale,0,0,-8*scale], [0,0,-scale,8*scale], [0,1,0,0]])


def cut(poly, axis, plane, sign):
    out = []
    a = poly[-1]
    for b in poly:
        da, db = a[axis]-plane, b[axis]-plane
        if da*db < 0:
            out.append(tuple(round(x+(y-x)*da/(da-db)) for x, y in zip(a, b)))
        if sign*db >= 0:
            out.append(b)
        a = b
    return out


def shell(solid, shaft_only):
    mesh = solid.to_mesh()
    x, d, h = np.asarray(mesh.vert_properties[:, :3], dtype=float).T
    pts = np.stack((.5+x/16, h/16, 1-d/16), axis=1)
    snapped = [tuple(map(int, row)) for row in np.rint(pts*Q)]
    out = []
    volume = back = 0.
    for ids in mesh.tri_verts:
        a,b,c = pts[ids]
        n = np.cross(b-a,c-a)
        length = np.linalg.norm(n)
        if not length:
            continue
        n /= length
        tri = [snapped[i] for i in ids]
        pieces = [tri]
        # Make texture-cell-local faces even with CTM disabled; never clamp a
        # whole overhanging abacus into one sprite or manufacture a cell cap.
        for axis in (0,2):
            vals = [p[axis] for p in tri]
            for grid in range(min(vals)//Q+1, math.ceil(max(vals)/Q)):
                t = grid*Q
                pieces = [v for p in pieces for v in
                          ([cut(p,axis,t,-1),cut(p,axis,t,1)]
                           if min(q[axis] for q in p)<t<max(q[axis] for q in p) else [p])]
        normal = tuple(round(float(v), 7) for v in n)
        for p in pieces:
            for i in range(1,len(p)-1):
                face = [p[0],p[i],p[i+1]]
                a,b,c = np.array(face)/Q
                cross = np.cross(b-a,c-a)
                if cross@n <= 0:
                    continue
                volume += a@cross/6
                if all(v[2] == Q for v in face):
                    require(n[2] > .999, "reversed wall cut")
                    back += cross[2]/2
                elif shaft_only and abs(n[1]) < .5:
                    require((a-[.5,a[1],1])@n > 0, "inward flute")
                for y, sense in ((0,-1),(Q,1)):
                    if all(v[1] == y for v in face):
                        require(sense*n[1] > .999, "reversed end")
                j = face.index(min(face))
                out.append((normal, tuple(face[j:]+face[:j])))
    require(abs(volume-solid.volume()/4096)<.00005, "shell volume / winding")
    expected = solid.rotate((90,0,0)).slice(.00001).area()/256
    require(back > 0 and abs(back-expected)<.001, ("unclosed back",back,expected))
    vertices = sorted({p for _,face in out for p in face})
    index = {p:i for i,p in enumerate(vertices)}
    return [vertices, [[*n, *(index[p] for p in face)] for n,face in sorted(out)]]


def shapes(solid):
    # Conservative half-pixel cover. Project the *whole occupied layer*,
    # not just a mid-height sample (the Byzantine bands are inclined).
    bb = solid.bounding_box()
    def grid(a,b):
        return np.array([a,*[i/2 for i in range(math.floor(2*a)+1,math.ceil(2*b))
                             if a+1e-7<i/2<b-1e-7],b])
    X,D,H = [grid(bb[i],bb[i+3]) for i in range(3)]
    cells = sh.box(X[None,:-1],D[:-1,None],X[None,1:],D[1:,None])
    rows = defaultdict(list)
    masks = []
    for y,(lo,hi) in enumerate(zip(H,H[1:])):
        proj = (solid ^ slab(lo,hi)).project()
        poly = sh.Polygon()
        for ring in proj.to_polygons():
            poly = poly.symmetric_difference(sh.make_valid(sh.Polygon(ring)))
        mask = sh.relate_pattern(cells,poly,"T********")
        masks.append(mask)
        for z,row in enumerate(mask):
            ends = np.where(np.diff(np.r_[False,row,False]))[0]
            rows[y,z].extend(zip(ends[::2],ends[1::2]))
    check = np.zeros_like(masks)
    boxes = []
    for x,y,z,r,t,b in merge_rows(rows):
        check[y:t,z:b,x:r] = True
        boxes.append([8+X[x],H[y],16-D[b],8+X[r],H[t],16-D[z]])
    require(np.array_equal(check,masks), "voxel cover changed during compression")
    return boxes


def geometry():
    profile, scale, ratios, ring = shaft()
    meshes, volumes = {}, {}
    for role,(lo,hi) in BANDS.items():
        stem = profile.extrude(hi-lo).translate((0,0,lo))
        trim = None if role=="pillar" else ornament(role,scale)-slab(lo,hi)
        for degrees in ((0,) if trim is None else (0,45)):
            key = role+("_45" if degrees else "")
            solid = (stem if trim is None else stem+trim.rotate((0,0,-degrees))) ^ slab(0,16,True)
            require(solid.status()==md.Error.NoError, key)
            half = (stem ^ slab(0,16,True)).slice((lo+hi)/2)
            require((solid.slice((lo+hi)/2)-half).area()+
                    (half-solid.slice((lo+hi)/2)).area()<1e-5, "shaft discontinuity "+key)
            verts, faces = meshes[key] = shell(solid, role=="pillar")
            boxes = volumes[key] = shapes(solid)
            p = np.array(verts)/Q
            v = np.array(boxes).reshape(-1,3)/16
            for turn in range(4):
                axis,sense = ((2,1),(0,-1),(2,-1),(0,1))[turn]
                require(abs((p[:,axis].max() if sense==1 else p[:,axis].min())-
                            (1 if sense==1 else 0))<1e-6, key+" back")
                require(np.allclose(p.min(0),v.min(0),atol=2e-5) and
                        np.allclose(p.max(0),v.max(0),atol=2e-5),key+" shape extent")
                if role=="pillar":
                    require(np.isclose(np.ptp(p[:,axis]),.5) and
                            np.isclose(np.ptp(p[:,2-axis]),1), "shaft extent")
                for a in (p,v):
                    a[:,0],a[:,2] = 1-a[:,2],a[:,0].copy()
    create(A/"meshes/pilaster.json", meshes)
    create(A/"interaction_shapes/pilaster.json", volumes)
    create(A/"meshes/pilaster_seam.json",dict(ratios=ratios,
           north=[[.5+x/16,1-d/16] for x,d in ring[:129]]))


def bindings():
    sources = sorted((A/"blockstates").glob("*_column_circular.json"))
    require(len(sources)==54, "review circular material roster")
    for p in sources:
        key = p.stem+"_pilaster"
        state = read(p)
        seed = state["multipart"][0]["apply"]["model"]
        require(state=={"multipart":[{"apply":{"model":seed}}]} and
                seed.startswith("erydon:block/internal/wrapped/"), p)
        model = read(A/("models/"+seed.split(":")[1]+".json"))
        mat = p.stem.removesuffix("_column_circular")
        stone = read(C/(mat.removesuffix("_aged")+"_column_circular_pillar"+
                        ("_aged" if mat.endswith("_aged") else "")+".json"))["textures"]["stone"]
        require(model["textures"]["particle"]==stone, ("seed sprite",p))
        create(p.with_name(key+".json"),state)
        item = read(A/f"models/item/{p.stem}.json")
        display = item["display"]
        rotation = display["gui"]["rotation"]
        # Turn only the inventory view to show the fluted face of the half-column.
        rotation[1] = (rotation[1] + 180) % 360
        create(A/f"models/item/{key}.json",dict(parent="minecraft:block/block",
               textures=dict(particle=stone),display=display))


CLIENT = """package com.oliver.erydon.client.model;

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
"""


def code():
    create(J/"client/model/PilasterModel.java",CLIENT)
    anchor="    public static String largeSuffix("
    edit("block/ColumnComponents.java","6cf38c0588045457d96218849e47e6f008daec87b8ce83c07a901ea1443c7cb8",[
        (anchor,'''    public static boolean pilaster(String path) { return path.endsWith("_column_circular_pilaster"); }
    public static String pilasterSuffix(BlockState s) {
        return suffix(s) + (orientation(s) == ColumnBlock.Orientation.DIAGONAL ? "_45" : "");
    }
'''+anchor)])
    a="    static boolean isColumnBlock(String path) {\n"
    edit("client/model/ErydonModelFamilyIndex.java","50a5ad28d461f07fd8783c0f3e272ab069bfb753ecb1f6b11c87a8573fa59951",[
        (a,a+"        if (com.oliver.erydon.block.ColumnComponents.pilaster(path)) return false;\n")])
    a="        SynapheiaModelLoadingPlugin.register();"
    edit("ErydonClient.java","be9fc9292c1adb658ef7e55f5cb1a6d1ad7156ef78854016da220004138a40c4",[
        (a,"        com.oliver.erydon.client.model.PilasterModel.register();\n"+a)])
    a='id.getPath().endsWith("_column_circular_double") ||'
    edit("client/model/SynapheiaRepeatBakedModel.java","3c395aac5fb7e89f6bb8c909fc5bd673ba5068a1c2d1fd0d05248151e3776da7",[
        (a,a+" com.oliver.erydon.block.ColumnComponents.pilaster(id.getPath()) ||")])
    a="        int key = (family.ordinal() * FORM_COUNT"
    b='        String path = "assets/erydon/interaction_shapes/columns_surrounds.json";'
    edit("block/ArchitecturalInteractionShapes.java","3bff9b0f077b411240b330538dee32244f15799d1265ddb08f4cb2b747ba773c",[
        (a,'''        if (state.contains(net.minecraft.state.property.Properties.HORIZONTAL_FACING)
                && pilaster(net.minecraft.registry.Registries.BLOCK.getId(state.getBlock()).getPath())) {
            var f = state.get(net.minecraft.state.property.Properties.HORIZONTAL_FACING);
            int slot = (2 * form.ordinal() + (diagonal ? 1 : 0)) * 4 + f.getHorizontal();
            var ready = Pilasters.cache.get(slot);
            return ready != null ? ready : prepare(Pilasters.cache, slot, () -> AlcoveVoxelShapes.fromBoxes(
                    Pilasters.data.get(pilasterSuffix(state)).stream().map(box -> rotateFromNorth(box, f)).toList(), true));
        }
'''+a),
        (b,'''        return load("assets/erydon/interaction_shapes/columns_surrounds.json");
    }

    private static final class Pilasters {
        static final Map<String,List<double[]>> data = load("assets/erydon/interaction_shapes/pilaster.json");
        static final AtomicReferenceArray<VoxelShape> cache = new AtomicReferenceArray<>(8 * FORM_COUNT);
    }

    private static Map<String, List<double[]>> load(String path) {''')])


if __name__=="__main__":
    parser=argparse.ArgumentParser(description=__doc__)
    parser.add_argument("mode",choices=("plan","apply","check"))
    mode=parser.parse_args().mode
    code()
    bindings()
    geometry()
    changes=[p for p,(old,new) in pending.items() if old!=new]
    require(all(current(p)==old for p,(old,_) in pending.items()), "tree changed during preflight")
    if mode=="check":
        require(not changes, f"missing/stale: {changes[:4]}")
    elif mode=="apply":
        for p in changes:
            old,new=pending[p]
            require(current(p)==old, f"concurrent edit: {p}")
            p.parent.mkdir(parents=True,exist_ok=True)
            with p.open("xb" if old is None else "wb") as f:
                f.write(new)
    print(mode,len(changes),"changed paths;",len(pending),"paths verified")
