package com.oliver.erydon.client.model;

import com.google.common.cache.CacheBuilder;
import com.google.common.cache.CacheLoader;
import com.google.common.cache.LoadingCache;
import com.google.gson.JsonParser;
import com.oliver.erydon.block.GeorgianWallPierFooting;
import com.oliver.erydon.block.GothicWallLayout;
import com.oliver.erydon.block.GothicWallLayout.Arm;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadEmitter;
import net.minecraft.client.texture.Sprite;
import net.minecraft.util.math.Direction;

import java.io.Reader;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/** Indexed, material-independent tracery. Prepared sections contain no world or sprite references.
 * Positions and smooth corner normals come from the same clipped boundaries on both half-rails. */
final class GothicWallMesh {
    private static final double QUARTER = Math.PI / 2;
    private final Map<String, Vertex[]> meshes = new HashMap<>();
    private final LoadingCache<GothicWallLayout, Section> prepared = CacheBuilder.newBuilder()
            .maximumWeight(320_000).weigher((GothicWallLayout k, Section s) -> s.faces.length)
            .build(CacheLoader.from(this::prepare));
    private final Section icon;

    GothicWallMesh(Reader source) {
        var root = JsonParser.parseReader(source).getAsJsonObject();
        var points = root.remove("points").getAsJsonArray();
        Vertex[] vertices = new Vertex[points.size()];
        for (int i = 0; i < vertices.length; ++i) {
            var row = points.get(i).getAsJsonArray();
            vertices[i] = new Vertex(row.get(0).getAsFloat(), row.get(1).getAsFloat(), row.get(2).getAsFloat(),
                    row.get(3).getAsFloat(), row.get(4).getAsFloat(), row.get(5).getAsFloat());
        }
        root.entrySet().forEach(entry -> {
            var indices = entry.getValue().getAsJsonArray();
            Vertex[] corners = new Vertex[indices.size()];
            if (corners.length % 3 != 0) throw new IllegalArgumentException("Incomplete Gothic wall triangle");
            for (int i=0; i<corners.length; ++i) corners[i] = vertices[indices.get(i).getAsInt()];
            meshes.put(entry.getKey(), corners);
        });
        var one = section(new GothicWallLayout(true, 0, GeorgianWallPierFooting.FLAT,
                List.of(new Arm(1,0,0,false,0))));
        List<Vertex> item = new ArrayList<>();
        for (int sign : new int[]{1,-1}) {
            for (Vertex v : one.vertices) item.add(new Vertex(.5f + sign*(v.x-1)*.59f, v.y*.59f,
                    .5f+sign*(v.z-.5f)*.59f, sign*v.nx, v.ny, sign*v.nz));
        }
        icon = new Section(item);
    }

    Section section(GothicWallLayout layout) { return prepared.getUnchecked(layout); }
    Section icon() { return icon; }

    record Vertex(float x, float y, float z, float nx, float ny, float nz) {}

    static final class Section {
        final Vertex[] vertices;
        final Direction[] faces;
        Section(List<Vertex> corners) {
            vertices = corners.toArray(Vertex[]::new);
            faces = new Direction[vertices.length / 3];
            for (int i=0; i<faces.length; ++i) {
                Vertex p = vertices[3*i], a = vertices[3*i+1], b = vertices[3*i+2];
                float x=a.x-p.x, y=a.y-p.y, z=a.z-p.z, u=b.x-p.x, v=b.y-p.y, w=b.z-p.z;
                faces[i] = Direction.getFacing(y*w-z*v, z*u-x*w, x*v-y*u);
            }
        }

        void emit(QuadEmitter out, Sprite sprite) {
            for (int i=0; i<faces.length; ++i) {
                Direction face = faces[i];
                for (int j=0; j<4; ++j) {
                    Vertex p = vertices[3*i+Math.min(j,2)];
                    out.pos(j,p.x,p.y,p.z);
                    out.normal(j,p.nx,p.ny,p.nz);
                    // A real planar fallback for items. In the world Synapheia projects
                    // and clips the material in global coordinates, including obliques.
                    float u = face.getAxis()==Direction.Axis.X ? p.z : p.x;
                    float v = face.getAxis()==Direction.Axis.Y ? p.z : 1-p.y;
                    out.uv(j,.33f+.34f*u,.46f+.34f*v);
                }
                out.color(-1,-1,-1,-1);
                out.cullFace(null);
                out.nominalFace(face);
                out.spriteBake(sprite, MutableQuadView.BAKE_NORMALIZED);
                out.emit();
            }
        }
    }

    // Turn the square lantern to the nearest set of free sockets. In particular a 45-degree
    // elbow must never attach two rails to one niche, or leave a hole in an unused side.
    record Sockets(double rotation, int mask, int[] side) {
        static Sockets fit(List<Arm> arms) {
            Sockets best = null;
            double error = Double.MAX_VALUE;
            for (int step=0; step<16; ++step) {
                double rotation=step*QUARTER/16;
                int mask=0;
                int[] sides=new int[arms.size()];
                double cost = 0;
                for (int i=0; i<sides.length; ++i) {
                    double angle=arms.get(i).angle()-rotation;
                    int which=0;
                    double distance=Double.MAX_VALUE;
                    for (int side=0; side<4; ++side) {
                        if ((mask & 1<<side)!=0 && mask!=15) continue;
                        double diff=1-Math.cos(angle-(side-1)*QUARTER);
                        if (diff<distance) { distance=diff; which=side; }
                    }
                    sides[i]=which;
                    mask|=1<<which;
                    cost+=distance*(arms.get(i).height()!=0 ? 512 : 1);
                }
                if (cost<error) {
                    error=cost;
                    best=new Sockets(rotation,mask,sides);
                    if (cost<1e-12) break;
                }
            }
            return best;
        }
    }

    private Section prepare(GothicWallLayout layout) {
        List<Vertex> output = new ArrayList<>();
        boolean centre=!layout.continuous();
        double height=layout.rise()/16.0;
        double floor=layout.floor()/16.0;
        Sockets sockets=centre ? Sockets.fit(layout.arms()) : null;
        if (centre) {
            double c=Math.cos(sockets.rotation), s=Math.sin(sockets.rotation);
            double[] grade = new double[4];
            double[] offset = new double[4];
            for (int i=0; i<layout.arms().size(); ++i) {
                Arm arm = layout.arms().get(i);
                int start = arm.start(layout.rise());
                grade[sockets.side[i]] = (arm.height()-start)/8.0;
                offset[sockets.side[i]] = (start-layout.rise())/16.0;
            }
            double lift=layout.capLift();
            for (Vertex v : meshes.get((layout.pier()?"pier":"post")+sockets.mask)) {
                double a=profile(v.x,layout.pier()), b=profile(v.z,layout.pier());
                float x=(float)(.5+a*c-b*s), z=(float)(.5+a*s+b*c);
                float y=(float)(height+v.y);
                if (v.y==0) y=Math.min((float)floor,layout.footing().height(x,z));
                else if (v.y>=1.035f) y+=lift;
                else {
                    // Adjust only the lip of each cut. The other sides and the
                    // roof stay plumb even when two grades share a lantern.
                    if (Math.abs(v.z)<=.09201 && Math.abs(v.x)>=.17999) {
                        int side=v.x>0 ? 1 : 3;
                        y+=offset[side]+Math.abs(a)*grade[side];
                    } else if (Math.abs(v.x)<=.09201 && Math.abs(v.z)>=.17999) {
                        int side=v.z>0 ? 2 : 0;
                        y+=offset[side]+Math.abs(b)*grade[side];
                    }
                }
                output.add(new Vertex(x,y,z,(float)(v.nx*c-v.nz*s), v.ny, (float)(v.nx*s+v.nz*c)));
            }
        }
        for (int i=0; i<layout.arms().size(); ++i) {
            Arm a=layout.arms().get(i);
            double startAngle=centre ? sockets.rotation+(sockets.side[i]-1)*QUARTER : a.angle();
            if (a.height()!=layout.rise()) {
                pitched(output,layout,a,startAngle,centre);
                continue;
            }
            double first=centre ? profile(.18,layout.pier()) : 0;
            for (int bay=0; bay<a.bays(); ++bay) {
                boolean end=centre && bay==0;
                double to=a.length()-(a.bays()-1-bay)*(a.length()-first)/a.bays();
                double from=end ? 0 : to-(a.length()-first)/a.bays();
                span(output, a, height, floor, layout.footing(), layout.pier(), end, startAngle, from, to);
            }
        }
        return new Section(output);
    }

    // Plain terminations keep the full socket width but no lantern or carved recess.
    private static double profile(double x, boolean pier) {
        return pier || Math.abs(x)<=.092 ? x : Math.copySign(.092+(Math.abs(x)-.092)*.25, x);
    }

    // A different opening is authored for each hand, grade and socket.
    // Never shear the level panels. The round lights and their mouldings
    // already sit at the correct heights in the climbing arcade.
    private void pitched(List<Vertex> output, GothicWallLayout layout, Arm arm, double startAngle, boolean centre) {
        int start=arm.start(layout.rise());
        int delta=arm.height()-start;
        double grade=delta/8.0;
        double base=start/16.0;
        double floor=layout.floor()/16.0;
        double angle=arm.angle();
        double c=Math.cos(angle), s=Math.sin(angle);
        double ca=Math.cos(startAngle), sa=Math.sin(startAngle);
        double socket=centre ? profile(.18,layout.pier()) : 0;
        double run=arm.length();
        String type=!centre ? "Rail" : layout.pier() ? "Pier" : "Post";
        String key=(delta>0?"rise":"fall")+(Math.abs(delta)==4?"27":"45")+type+(arm.closed()?"Stop":"");
        double pitch=Math.copySign(Math.abs(delta)==4?.5:1.0,delta);
        for (Vertex v : meshes.get(key)) {
            double h=v.y-v.x*pitch;
            boolean bed=Math.abs(h)<.000001;
            // The wider bottom courses actually intersect the foot at their
            // own radii. Only obliques and shifted joins need a plan adjustment.
            double radius=centre && h<.37099 && v.x<.25 ? v.x : socket;
            double t=Math.max(0,Math.min(1,(v.x-radius)/(.5-radius)));
            double x0=ca*radius-sa*v.z, z0=sa*radius+ca*v.z;
            double x1=c*run-s*v.z, z1=s*run+c*v.z;
            float x=(float)(.5+x0+(x1-x0)*t), z=(float)(.5+z0+(z1-z0)*t);
            double y=base+h+grade*v.x;
            if (bed) {
                y=floor+(arm.bottom()/16.0-floor)*t;
                if (centre && t==0) y=Math.min(y,layout.footing().height(x,z));
            }
            output.add(new Vertex(x,(float)y,z,(float)(v.nx*c-v.nz*s),v.ny,(float)(v.nx*s+v.nz*c)));
        }
    }

    private void span(List<Vertex> output, Arm arm, double centreHeight, double floor, GeorgianWallPierFooting footing,
                      boolean pier, boolean end, double startAngle, double from, double to) {
        double angle=arm.angle(), c=Math.cos(angle), s=Math.sin(angle);
        double ca=end ? Math.cos(startAngle) : c, sa=end ? Math.sin(startAngle) : s;
        double yEnd=arm.height()/16.0;
        double start=end ? profile(.18,pier) : from;
        double yStart=centreHeight+(yEnd-centreHeight)*from/arm.length();
        double rise=centreHeight+(yEnd-centreHeight)*to/arm.length()-yStart;
        double length=to-start;
        boolean abutment = arm.closed() && to == arm.length();
        String part = end ? "end" : "through";
        if (abutment || (arm.transition() && to == arm.length())) {
            part = (abutment ? "closed" : "join") + (end ? "End" : "Through");
        }
        for (Vertex v : meshes.get(part)) {
            // The plinth is stepped. Match every radius to the actual course of the pier.
            double socket=end && v.y<.371f && v.x<.25 ? v.x : end ? .18 : 0;
            double radius=end ? profile(socket,pier) : from;
            double t=end ? (v.x-socket)/(.59-socket) : v.x/.41;
            if (t<.000001) t=0;
            if (t>.999999) t=1;
            double x0=ca*radius-sa*v.z, z0=sa*radius+ca*v.z;
            double x1=c*to-s*v.z, z1=s*to+c*v.z;
            float x=(float)(.5+x0+(x1-x0)*t), z=(float)(.5+z0+(z1-z0)*t);
            double y=yStart+v.y+rise*t;
            if (v.y == 0) {
                double along = (from + (to-from)*t) / arm.length();
                y = floor + (arm.bottom()/16.0-floor)*along;
                if (end && t==0) y=Math.min(y,footing.height(x,z));
            }
            // Transport the custom fillet normals through both the rake and the turn.
            double nx=(v.nx*.41-v.ny*rise)/length, nz=v.nz;
            double inv=1/Math.sqrt(nx*nx+v.ny*v.ny+nz*nz);
            double u=ca+(c-ca)*t, w=sa+(s-sa)*t;
            output.add(new Vertex(x,(float)y,z,(float)((nx*u-nz*w)*inv),
                    (float)(v.ny*inv),(float)((nx*w+nz*u)*inv)));
        }
    }
}
