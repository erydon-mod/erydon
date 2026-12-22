package com.oliver.erydon.client.model;

import com.google.gson.JsonObject;
import com.oliver.erydon.block.CopingBlock;
import com.oliver.erydon.block.CopingConnections;
import com.oliver.erydon.block.CopingHorizontalFit;
import net.fabricmc.fabric.api.renderer.v1.RendererAccess;
import net.fabricmc.fabric.api.renderer.v1.mesh.Mesh;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/** Parses editable 1.21.11 geometry once per reload; joins trim the overlapping ends. */
public final class CopingGeometry {
    record Vertex(float x, float y, float z, float u, float v) {
        Vertex blend(Vertex b, float t) {
            return new Vertex(x+(b.x-x)*t, y+(b.y-y)*t, z+(b.z-z)*t, u+(b.u-u)*t, v+(b.v-v)*t);
        }
    }
    record Normal(float x, float y, float z) { }
    record Surface(List<Vertex> vertices, int edge, Direction face, boolean bandEnd, List<Normal> normals, String band) {
        Surface(List<Vertex> vertices,int edge,Direction face,boolean bandEnd,List<Normal> normals) {
            this(vertices,edge,face,bandEnd,normals,"upper_band");
        }
    }
    private final List<Surface> surfaces;
    private final Map<String,List<Vertex>> bands;
    private CopingGeometry(List<Surface> surfaces, Map<String,List<Vertex>> bands) {
        this.surfaces = List.copyOf(surfaces);
        this.bands=bands.entrySet().stream().collect(java.util.stream.Collectors.toUnmodifiableMap(
                Map.Entry::getKey,e -> List.copyOf(e.getValue())));
    }

    /** Reuse a parsed profile at another support height without changing its texture plane or normals. */
    CopingGeometry translatedY(float offset) {
        if(offset==0) return this;
        List<Surface> result=new ArrayList<>(surfaces.size());
        for(Surface surface:surfaces) result.add(new Surface(surface.vertices.stream()
                .map(v -> translatedY(v,offset)).toList(),surface.edge,surface.face,surface.bandEnd,surface.normals,surface.band));
        return new CopingGeometry(result,bands.entrySet().stream().collect(java.util.stream.Collectors.toMap(
                Map.Entry::getKey,e -> e.getValue().stream().map(v -> translatedY(v,offset)).toList())));
    }

    private static Vertex translatedY(Vertex v,float offset) {
        return new Vertex(v.x,v.y+offset,v.z,v.u,v.v);
    }

    /** Resize the flat core; translate end bevels and preserve authored overhang distances. */
    CopingGeometry fitted(CopingHorizontalFit fit) {
        if(fit==CopingHorizontalFit.AXIS) return this;
        List<Surface> result=new ArrayList<>();
        for(Surface surface:surfaces) result.add(new Surface(surface.vertices.stream()
                .map(v -> fitted(v,fit,surface.edge)).toList(),surface.edge,surface.face,surface.bandEnd,surface.normals,surface.band));
        return new CopingGeometry(result,bands.entrySet().stream().collect(java.util.stream.Collectors.toMap(
                Map.Entry::getKey,e -> e.getValue().stream().map(v -> fitted(v,fit,0)).toList())));
    }

    private static Vertex fitted(Vertex v,CopingHorizontalFit fit,int edge) {
        float x=(float)((edge&CopingConnections.WEST)!=0 ? v.x+(1-fit.runLength)/2
                : (edge&CopingConnections.EAST)!=0 ? v.x+(fit.runLength-1)/2 : fitCoordinate(v.x,fit.runLength));
        float z=(float)((edge&CopingConnections.NORTH)!=0 ? v.z+(1-fit.width)/2
                : (edge&CopingConnections.SOUTH)!=0 ? v.z+(fit.width-1)/2 : fitCoordinate(v.z,fit.width));
        return new Vertex(x,v.y,z,v.u,v.v);
    }

    static double fitCoordinate(double coordinate,double coreSize) {
        if(coordinate<0) return .5-coreSize/2+coordinate;
        if(coordinate>1) return .5+coreSize/2+coordinate-1;
        return .5+(coordinate-.5)*coreSize;
    }

    static CopingGeometry parse(JsonObject model, Identifier id, CopingBlock.Surface profile) {
        var elements = model.getAsJsonArray("elements");
        if (elements == null || elements.isEmpty()) throw new IllegalArgumentException("Empty coping model: " + id);
        List<Surface> result = new ArrayList<>();
        Map<String,List<Vertex>> bands = new java.util.HashMap<>();
        for (int elementIndex = 0; elementIndex < elements.size(); elementIndex++) {
            JsonObject element = elements.get(elementIndex).getAsJsonObject();
            String name = element.has("name") ? element.get("name").getAsString() : "";
            int edge=edgeMask(name);
            String band=element.has("erydon_coping_band") ? element.get("erydon_coping_band").getAsString() : "upper_band";
            boolean corner=element.has("erydon_coping_corner") && element.get("erydon_coping_corner").getAsBoolean();
            boolean body=!corner && unrotated(element);
            for (var face : element.getAsJsonObject("faces").entrySet()) {
                // Preserve original group indices and use the established raw parser for every rotation.
                JsonObject singleFace = model.deepCopy();
                var singleElements = singleFace.getAsJsonArray("elements");
                for (var other : singleElements) other.getAsJsonObject().add("faces", new JsonObject());
                singleElements.get(elementIndex).getAsJsonObject().getAsJsonObject("faces").add(face.getKey(), face.getValue());
                var snapshot = ErydonRawModelLoadingPlugin.surfaceSnapshots("coping_georgian", id, singleFace).get(0);
                JsonObject faceData = face.getValue().getAsJsonObject();
                int turns = faceData.has("rotation") ? Math.floorMod(faceData.get("rotation").getAsInt()/90, 4) : 0;
                List<Vertex> vertices = new ArrayList<>(4);
                for (int v = 0; v < 4; v++) {
                    float[] p = snapshot.vertexPositions()[v];
                    float[] uv = snapshot.sourceUvs()[(v+turns)%4];
                    vertices.add(new Vertex(p[0], p[1], p[2], uv[0], uv[1]));
                }
                boolean bandEnd = ((edge == CopingConnections.WEST || edge == CopingConnections.EAST)
                        && (face.getKey().equals("north") || face.getKey().equals("south")))
                        || ((edge == CopingConnections.NORTH || edge == CopingConnections.SOUTH)
                        && (face.getKey().equals("east") || face.getKey().equals("west")));
                if (edge==0 && !name.isEmpty()) bands.computeIfAbsent(name,ignored -> new ArrayList<>()).addAll(vertices);
                // An "up" face on a rotated bevel or explicit corner can face sideways.
                // Choose its plane before cutting mitres, keeping the body's continuous
                // top and underside on their authored planes through pitch changes.
                Direction direction=Direction.byName(body ? face.getKey() : snapshot.faceDirection());
                boolean profilePlane=body && direction.getAxis()==Direction.Axis.Y;
                List<Normal> normals=profilePlane ? vertices.stream()
                        .map(v -> profileNormal(profile,CopingConnections.Joins.samePlane(profile,0),direction,run(v,profile))).toList() : List.of();
                result.add(new Surface(List.copyOf(vertices), edge, direction,bandEnd,normals,band));
            }
        }
        return new CopingGeometry(result,bands);
    }

    private static int edgeMask(String name) {
        if(!name.startsWith("edge_")) return 0;
        int mask=0;
        for(String side:name.substring(5).split("_")) mask|=switch(side) {
            case "west" -> CopingConnections.WEST; case "east" -> CopingConnections.EAST;
            case "north" -> CopingConnections.NORTH; case "south" -> CopingConnections.SOUTH;
            default -> 0;
        };
        return mask;
    }

    private List<Vertex> exposedBandEnd(Surface source,CopingBlock.Surface profile) {
        List<Vertex> band=bands.get(source.band);
        if(!source.bandEnd || band==null || band.isEmpty()) return source.vertices;
        float bottom=(float)band.stream().mapToDouble(v -> normalHeight(v,profile)).min().orElseThrow();
        return clipBandEnd(source.vertices,profile,bottom);
    }

    List<Surface> joined(CopingBlock.Surface profile, int mask) {
        return joined(profile,CopingConnections.Joins.samePlane(profile,mask));
    }

    List<Surface> joined(CopingBlock.Surface profile,CopingConnections.Joins joins) {
        if(!joins.horizontal().isEmpty()) return joinedHorizontal(profile,joins);
        int mask=joins.mask();
        List<Surface> result = new ArrayList<>();
        for (Surface source : surfaces) {
            if ((source.edge & mask) != 0) continue;
            List<Vertex> vertices = source.vertices;
            // Bevel end caps share a plane with the band's sides. Keep only their exposed lower part.
            if (source.bandEnd) vertices = exposedBandEnd(source,profile);
            if ((mask & CopingConnections.WEST) != 0) vertices = clipRun(vertices,profile,(float)joins.westCut(),true);
            if ((mask & CopingConnections.EAST) != 0) vertices = clipRun(vertices,profile,(float)joins.eastCut(),false);
            if ((mask & CopingConnections.NORTH) != 0) vertices = clip(vertices, 2, 0, true);
            if ((mask & CopingConnections.SOUTH) != 0) vertices = clip(vertices, 2, 1, false);
            if (vertices.size()<3) continue;
            if (internalEnd(vertices,profile,joins)) continue;
            List<List<Vertex>> pieces=new ArrayList<>(); pieces.add(vertices);
            splitMitres(pieces,profile,joins);
            for (List<Vertex> piece:pieces) if (piece.size()>=3) {
                List<Vertex> joined=piece.stream().map(v -> mitre(v,profile,joins)).toList();
                // Keep lighting continuous at the stub's tessellation boundary.
                // Named rotated bevels retain their own sharp geometric normals.
                List<Normal> normals=source.normals.isEmpty() ? List.of() : piece.stream()
                        .map(v -> profileNormal(profile,joins,source.face,run(v,profile),v.z)).toList();
                result.add(new Surface(joined,0,source.face,source.bandEnd,normals,source.band));
            }
        }
        return result;
    }

    private static boolean internalEnd(List<Vertex> vertices,CopingBlock.Surface profile,CopingConnections.Joins joins) {
        int mask=joins.mask();
        return ((mask&CopingConnections.WEST)!=0 && vertices.stream().allMatch(v -> Math.abs(run(v,profile)-joins.westCut())<.00001))
                || ((mask&CopingConnections.EAST)!=0 && vertices.stream().allMatch(v -> Math.abs(run(v,profile)-joins.eastCut())<.00001))
                || (joins.northGradient()!=0 && vertices.stream().allMatch(v -> Math.abs(v.z)<.00001))
                || (joins.southGradient()!=0 && vertices.stream().allMatch(v -> Math.abs(v.z-1)<.00001));
    }

    // An inward Grand mitre can travel .309 blocks. Leave room for the turn
    // without folding the top back across the next strip.
    private static double stub(CopingConnections.Joins joins) { return joins.hasCrossPitch() ? .4 : .2; }

    private static void splitMitres(List<List<Vertex>> pieces,CopingBlock.Surface profile,CopingConnections.Joins joins) {
        double span=stub(joins);
        if ((joins.mask()&CopingConnections.WEST)!=0 && joins.westGradient()!=profile.gradient()) splitRun(pieces,profile,(float)span);
        if ((joins.mask()&CopingConnections.EAST)!=0 && joins.eastGradient()!=profile.gradient()) splitRun(pieces,profile,(float)(1-span));
        if(!joins.hasCrossPitch()) return;
        if(joins.northGradient()!=0 || joins.turnGradient(true,true)!=0 || joins.turnGradient(false,true)!=0) {
            splitCoordinate(pieces,Vertex::z,span);
            if(!profile.flat()) splitCoordinate(pieces,Vertex::z,0);
        }
        if(joins.southGradient()!=0 || joins.turnGradient(true,false)!=0 || joins.turnGradient(false,false)!=0) {
            splitCoordinate(pieces,Vertex::z,1-span);
            if(!profile.flat()) splitCoordinate(pieces,Vertex::z,1);
        }
    }

    private List<Surface> joinedHorizontal(CopingBlock.Surface profile,CopingConnections.Joins joins) {
        List<Surface> result=new ArrayList<>();
        int horizontalMask=joins.horizontal().stream().mapToInt(CopingConnections.HorizontalEnd::edge).reduce(0,(a,b)->a|b);
        int legacyMask=joins.mask()&~horizontalMask;
        int legacyKey=joins.key()&~(((horizontalMask&CopingConnections.WEST)!=0 ? 7 : 0)
                |((horizontalMask&CopingConnections.EAST)!=0 ? 56 : 0)
                |((horizontalMask&CopingConnections.NORTH)!=0 ? 64 : 0)|((horizontalMask&CopingConnections.SOUTH)!=0 ? 128 : 0));
        var legacyJoins=new CopingConnections.Joins(legacyKey);
        for(Surface source:surfaces) {
            if((source.edge&joins.mask())!=0) continue;
            List<Vertex> polygon=exposedBandEnd(source,profile);
            if((legacyMask&CopingConnections.WEST)!=0) polygon=clip(polygon,0,0,true);
            if((legacyMask&CopingConnections.EAST)!=0) polygon=clip(polygon,0,1,false);
            if((legacyMask&CopingConnections.NORTH)!=0) polygon=clip(polygon,2,0,true);
            if((legacyMask&CopingConnections.SOUTH)!=0) polygon=clip(polygon,2,1,false);
            if(polygon.size()<3 || internalEnd(polygon,profile,legacyJoins)) continue;
            List<List<Vertex>> pitchedPieces=new ArrayList<>(); pitchedPieces.add(polygon);
            splitMitres(pitchedPieces,profile,legacyJoins);
            for(List<Vertex> pitchedPiece:pitchedPieces) {
                polygon=pitchedPiece.stream().map(v -> mitre(v,profile,legacyJoins)).toList();
                // Extend the longitudinal body only where needed, then clip all
                // ports together. Clipping prevents a second port moving the first seam.
                polygon=polygon.stream().map(v -> {
                    var point=CopingConnections.expand(v.x,v.z,joins.horizontal());
                    return new Vertex((float)point.x(),v.y,(float)point.z(),v.u,v.v);
                }).toList();
                if(polygon.size()<3) continue;
                // Flat end faces are internal after a join; side bevels remain exposed.
                if(joins.horizontal().stream().anyMatch(end -> polygonOnEnd(source.vertices,end))) continue;
                List<List<Vertex>> pieces=new ArrayList<>(); pieces.add(polygon);
                for(var end:joins.horizontal()) {
                    if(branch(source.edge,end)==0) {
                        splitLateral(pieces,end,-end.halfWidth());
                        splitLateral(pieces,end,end.halfWidth());
                    }
                    splitRunCoordinate(pieces,end,0);
                }
                for(List<Vertex> piece:pieces) if(piece.size()>=3) {
                    List<Vertex> warped=piece;
                    for(var end:joins.horizontal()) {
                        int branch=branch(source.edge,end);
                        warped=clipPlane(warped,v -> end.distance(v.x,v.z,branch),0,end.sign()<0);
                    }
                    if(warped.size()<3) continue;
                    List<Normal> normals=source.normals.isEmpty() ? List.of() : warped.stream()
                            .map(v -> profileNormal(profile,legacyJoins,source.face,
                                    originalRun(v.x,v.y,legacyJoins.westGradient(),legacyJoins.eastGradient(),stub(legacyJoins)),
                                    originalRun(v.z,v.y,legacyJoins.northGradient(),legacyJoins.southGradient(),stub(legacyJoins)))).toList();
                    // Keep authored bevel ownership for geometric seam diagnostics.
                    // Emission uses only vertices, face and normals.
                    result.add(new Surface(warped,source.edge,source.face,source.bandEnd,normals,source.band));
                }
            }
        }
        return result;
    }
    private static double originalRun(double run,double height,double low,double high,double span) {
        if(low!=0 && run<span) {
            double k=height*Math.tan(Math.atan(low)/2);
            return (run-k)/(1-k/span);
        }
        if(high!=0 && run>1-span) {
            double k=height*Math.tan(Math.atan(high)/2);
            return (run+k*(1/span-1))/(1+k/span);
        }
        return run;
    }

    private static boolean polygonOnEnd(List<Vertex> polygon,CopingConnections.HorizontalEnd end) {
        double coordinate=end.run(polygon.get(0).x,polygon.get(0).z);
        return end.sign()*coordinate>=end.halfLength()-.00001
                && polygon.stream().allMatch(v -> Math.abs(end.run(v.x,v.z)-coordinate)<.00001);
    }
    /** A named side bevel keeps its fixed signed offset, including its small inward lip. */
    static int branch(int edge,CopingConnections.HorizontalEnd end) {
        return CopingConnections.bevelBranch(edge,end);
    }
    private static void splitLateral(List<List<Vertex>> pieces,CopingConnections.HorizontalEnd end,double at) {
        splitCoordinate(pieces,v -> end.lateral(v.x,v.z),at);
    }
    private static void splitRunCoordinate(List<List<Vertex>> pieces,CopingConnections.HorizontalEnd end,double at) {
        splitCoordinate(pieces,v -> end.run(v.x,v.z),at);
    }
    private static void splitCoordinate(List<List<Vertex>> pieces,java.util.function.ToDoubleFunction<Vertex> coordinate,double at) {
        List<List<Vertex>> split=new ArrayList<>();
        for(List<Vertex> piece:pieces) {
            boolean below=piece.stream().anyMatch(v -> coordinate.applyAsDouble(v)<at-.00001);
            boolean above=piece.stream().anyMatch(v -> coordinate.applyAsDouble(v)>at+.00001);
            if(below && above) { split.add(clipPlane(piece,coordinate,at,false)); split.add(clipPlane(piece,coordinate,at,true)); }
            else split.add(piece);
        }
        pieces.clear(); pieces.addAll(split);
    }

    private static boolean unrotated(JsonObject element) {
        if(!element.has("rotation")) return true;
        JsonObject rotation=element.getAsJsonObject("rotation");
        for(String key:List.of("angle","x","y","z"))
            if(rotation.has(key) && Math.abs(rotation.get(key).getAsDouble())>.000001) return false;
        return true;
    }

    static Normal profileNormal(CopingBlock.Surface profile,CopingConnections.Joins joins,Direction face,double run) {
        return profileNormal(profile,joins,face,run,.5);
    }

    private static Normal profileNormal(CopingBlock.Surface profile,CopingConnections.Joins joins,Direction face,double run,double z) {
        double span=stub(joins);
        double angle=Math.atan(profile.gradient());
        if((joins.mask()&CopingConnections.WEST)!=0)
            angle+=smoothWeight(1-run/span)*(Math.atan(joins.westGradient())-Math.atan(profile.gradient()))/2;
        if((joins.mask()&CopingConnections.EAST)!=0)
            angle+=smoothWeight(1-(1-run)/span)*(Math.atan(joins.eastGradient())-Math.atan(profile.gradient()))/2;
        double sign=face==Direction.DOWN ? -1 : 1;
        if(joins.hasCrossPitch()) {
            boolean north=z<.5, west=run<.5;
            double grade=profile.flat() ? (north ? joins.northGradient() : joins.southGradient()) : joins.turnGradient(west,north);
            double side=smoothWeight(1-Math.min(z,1-z)/span)*Math.atan(grade)/2;
            if(!profile.flat()) side*=smoothWeight(1-Math.min(run,1-run)/span);
            if(side!=0) {
                double x=Math.tan(angle),cross=Math.tan(side),scale=sign/Math.sqrt(1+x*x+cross*cross);
                return new Normal((float)(x*scale),(float)scale,(float)(cross*scale));
            }
        }
        return new Normal((float)(sign*Math.sin(angle)),(float)(sign*Math.cos(angle)),0);
    }

    private static double smoothWeight(double value) {
        double t=Math.max(0,Math.min(1,value));
        return t*t*(3-2*t);
    }

    Mesh mesh(Sprite sprite, CopingBlock.Surface profile, CopingConnections.Joins joins, boolean offset) {
        var builder = RendererAccess.INSTANCE.getRenderer().meshBuilder();
        QuadEmitter emitter = builder.getEmitter();
        for (Surface surface : joined(profile, joins)) {
            List<Vertex> v = surface.vertices;
            if (v.size() == 4) emit(emitter,sprite,surface,offset,0,1,2,3);
            else for (int i=1; i<v.size()-1; i++) emit(emitter,sprite,surface,offset,0,i,i+1,i+1);
        }
        return builder.build();
    }

    /** Authored longitudinal coordinate before the profile group's pitch rotation. */
    static double run(Vertex v,CopingBlock.Surface profile) {
        double gradient=profile.gradient(),normalX=gradient/Math.sqrt(1+gradient*gradient);
        return (v.x-profile.start-normalX*normalHeight(v,profile))/(profile.end-profile.start);
    }

    static Vertex mitre(Vertex v,CopingBlock.Surface profile,CopingConnections.Joins joins) {
        double u=run(v,profile),gradient=profile.gradient(),span=stub(joins);
        double shift=0;
        if ((joins.mask()&CopingConnections.WEST)!=0)
            shift+=Math.max(0,1-u/span)*Math.tan((Math.atan(joins.westGradient())-Math.atan(gradient))/2);
        if ((joins.mask()&CopingConnections.EAST)!=0)
            shift+=Math.max(0,1-(1-u)/span)*Math.tan((Math.atan(joins.eastGradient())-Math.atan(gradient))/2);
        double height=normalHeight(v,profile);
        shift*=height/Math.sqrt(1+gradient*gradient);
        double x=v.x+shift,y=v.y-gradient*shift,z=v.z;
        if(joins.hasCrossPitch()) {
            boolean north=z<.5,west=u<.5;
            double grade=profile.flat() ? (north ? joins.northGradient() : joins.southGradient()) : joins.turnGradient(west,north);
            double distance=north ? z : 1-z;
            if(grade!=0 && distance<span) {
                // The third piece must share the same top corner, including
                // the displacement across the width of the rising strip.
                double weight=profile.flat() ? 1 : Math.max(0,1-Math.min(u,1-u)/span);
                z+=weight*(1-Math.max(0,distance)/span)*height*Math.tan(Math.atan(grade)/2);
                if(!profile.flat() && distance<0) {
                    // Outside the core, the two overhanging lips meet each
                    // other on the diagonal instead of passing through it.
                    // Steep pieces run only half a block. Scale both pieces'
                    // cuts in that direction so the Grand lip cannot fold back.
                    double lip=-distance*weight,away=west ? 1 : -1,side=north ? -1 : 1;
                    double along=lip/Math.max(1,gradient),across=lip/Math.max(1,Math.abs(grade));
                    x+=away*along;
                    z+=side*(across-lip);
                    y-=(away*gradient*along+side*grade*across)/2;
                }
            }
        }
        return new Vertex((float)x,(float)y,(float)z,v.u,v.v);
    }

    private static List<Vertex> clipRun(List<Vertex> vertices,CopingBlock.Surface profile,float boundary,boolean greater) {
        return clipPlane(vertices,v -> run(v,profile),boundary,greater);
    }
    private static void splitRun(List<List<Vertex>> pieces,CopingBlock.Surface profile,float at) {
        List<List<Vertex>> split=new ArrayList<>();
        for(List<Vertex> piece:pieces) {
            boolean below=piece.stream().anyMatch(v -> run(v,profile)<at-.00001);
            boolean above=piece.stream().anyMatch(v -> run(v,profile)>at+.00001);
            if (below && above) { split.add(clipRun(piece,profile,at,false)); split.add(clipRun(piece,profile,at,true)); }
            else split.add(piece);
        }
        pieces.clear(); pieces.addAll(split);
    }
    private static List<Vertex> clipPlane(List<Vertex> input,java.util.function.ToDoubleFunction<Vertex> coordinate,double boundary,boolean greater) {
        if (input.isEmpty()) return input;
        List<Vertex> output=new ArrayList<>(); Vertex a=input.get(input.size()-1);
        double da=planeDistance(coordinate.applyAsDouble(a),boundary);
        for(Vertex b:input) {
            double db=planeDistance(coordinate.applyAsDouble(b),boundary);
            boolean insideA=greater ? da>=0 : da<=0,insideB=greater ? db>=0 : db<=0;
            if (insideA!=insideB) output.add(a.blend(b,(float)(da/(da-db))));
            if (insideB) output.add(b);
            a=b; da=db;
        }
        return output;
    }

    private static double planeDistance(double coordinate,double boundary) {
        double distance=coordinate-boundary;
        // Float rotations leave shared boundary vertices a few ULPs apart.
        // Treat those points as coplanar instead of cutting halfway up an end.
        return Math.abs(distance)<.000001 ? 0 : distance;
    }

    static void positions(QuadEmitter emitter,Surface surface,boolean offset,int... indices) {
        emitter.cullFace(null).nominalFace(surface.face).tag(CopingTexturePlane.tag(surface.face));
        for (int i=0; i<4; i++) {
            Vertex v=surface.vertices.get(indices[i]);
            emitter.pos(i,v.x-(offset ? 1 : 0),v.y,v.z);
            if(!surface.normals.isEmpty()) {
                Normal normal=surface.normals.get(indices[i]);
                emitter.normal(i,normal.x,normal.y,normal.z);
            }
        }
    }

    private static void emit(QuadEmitter emitter,Sprite sprite,Surface surface,boolean offset,int... indices) {
        positions(emitter,surface,offset,indices);
        for(int i=0;i<4;i++) {
            Vertex v=surface.vertices.get(indices[i]);
            emitter.sprite(i,0,sprite.getFrameU(v.u),sprite.getFrameV(v.v)).spriteColor(i,0,-1).lightmap(i,0);
        }
        emitter.emit();
    }

    static double normalHeight(Vertex vertex,CopingBlock.Surface profile) {
        return (vertex.y-profile.height(vertex.x))/Math.sqrt(1+profile.gradient()*profile.gradient());
    }
    private static List<Vertex> clipBandEnd(List<Vertex> input,CopingBlock.Surface profile,float boundary) {
        if (input.isEmpty()) return input;
        List<Vertex> output = new ArrayList<>();
        Vertex a=input.get(input.size()-1);
        double da=planeDistance(normalHeight(a,profile),boundary);
        for (Vertex b:input) {
            double db=planeDistance(normalHeight(b,profile),boundary);
            if ((da<=0)!=(db<=0)) output.add(a.blend(b,(float)(da/(da-db))));
            if (db<=0) output.add(b);
            a=b; da=db;
        }
        return output;
    }

    static List<Vertex> clip(List<Vertex> input, int axis, float boundary, boolean greater) {
        if (input.isEmpty()) return input;
        List<Vertex> output = new ArrayList<>();
        Vertex a=input.get(input.size()-1);
        float da=coordinate(a,axis)-boundary;
        for (Vertex b : input) {
            float db=coordinate(b,axis)-boundary;
            boolean insideA=greater ? da>=0 : da<=0, insideB=greater ? db>=0 : db<=0;
            if (insideA!=insideB) output.add(a.blend(b,da/(da-db)));
            if (insideB) output.add(b);
            a=b; da=db;
        }
        return output;
    }
    private static float coordinate(Vertex vertex,int axis) { return axis==0 ? vertex.x : vertex.z; }
}
