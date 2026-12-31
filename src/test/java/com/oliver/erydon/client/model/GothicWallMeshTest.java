package com.oliver.erydon.client.model;

import com.oliver.erydon.block.GeorgianWallPierFooting;
import com.oliver.erydon.block.GothicWallLayout;
import com.oliver.erydon.block.GothicWallLayout.Arm;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

import static org.junit.jupiter.api.Assertions.*;

final class GothicWallMeshTest {
    private static GothicWallMesh mesh() throws IOException {
        try (var stream = GothicWallMeshTest.class.getResourceAsStream("/assets/erydon/meshes/gothic_wall.json")) {
            assertNotNull(stream);
            return new GothicWallMesh(new InputStreamReader(stream, StandardCharsets.UTF_8));
        }
    }

    private static GothicWallLayout layout(boolean pier, int rise, Arm... arms) {
        return new GothicWallLayout(pier, rise, GeorgianWallPierFooting.FLAT, List.of(arms));
    }

    private static Set<String> edge(GothicWallMesh.Section section, double x) {
        var points = new HashSet<String>();
        for (var p : section.vertices) {
            if (Math.abs(p.x()-x)<1e-5) points.add(Math.round(p.y()*100000)+"/"+Math.round(p.z()*100000));
        }
        assertTrue(points.size() >= 26, "The bed, mullion and coping must all reach the seam");
        return points;
    }

    @Test void actualTwoBlockBayFitsBudgetWithBothPiersAndNoSplitRose() throws IOException {
        var mesh = mesh();
        var left = mesh.section(layout(true,0,new Arm(1,0,0,false,1)));
        var right = mesh.section(layout(true,0,new Arm(-1,0,0,false,1)));
        var centre = mesh.section(layout(false,0,new Arm(-1,0,0,false,-1),new Arm(1,0,0,false,-1)));
        assertTrue(edge(left,1.09).size()>=60, "Level panels meet through a small quatrefoil");
        assertEquals(edge(left,1.09),edge(centre,.09));
        assertEquals(edge(right,-.09),edge(centre,.91));
        int count = left.faces.length + right.faces.length + centre.faces.length;
        assertTrue(count<=6600,"Bay with piers: " + count);
        assertTrue(mesh.icon().faces.length>0);
        assertSame(left,mesh.section(layout(true,0,new Arm(1,0,0,false,1))));
    }

    @Test void flightBedsMeetOnTheSamePlaneAndTheLandingReturnsToLevel() throws IOException {
        var mesh = mesh();
        var up = new Arm(1,0,8,false,0);
        var down = new Arm(-1,0,-8,false,0);
        var straight = layout(false,0,down,up);
        assertEquals(-8,straight.floor());
        var landing = layout(true,0,down,new Arm(0,1,0,false,0));
        assertEquals(-8,landing.floor());
        var entry = layout(false,4,up,new Arm(-1,0,0,false,0));
        assertEquals(0,entry.floor());
        var half = layout(false,4,up,new Arm(-1,0,0,false,0,false,-8));
        assertEquals(-4,half.floor());
        var level = layout(false,0,new Arm(1,0,0,false,0),new Arm(-1,0,0,false,0));
        assertEquals(0,level.floor());
        assertEquals(edge(mesh.section(straight),1),edge(mesh.section(landing),0).stream()
                .map(key -> { int split=key.indexOf('/');
                    return (Integer.parseInt(key.substring(0,split))+100000)+key.substring(split);
                }).collect(java.util.stream.Collectors.toSet()));
        check(mesh.section(entry));
        check(mesh.section(half));
    }

    @Test void shallowEntrancesShareAnIntactMullionAndLandingBed() throws IOException {
        var mesh = mesh();
        for (int sign : List.of(-1,1)) {
            int bed = sign < 0 ? -7 : 0;
            var landing = new Arm(-1,0,0,false,0,false,bed,true);
            var through = layout(false,0,landing,new Arm(1,0,0,false,0));
            var slope = layout(false,sign*4,new Arm(1,0,0,false,0,false,bed,true),
                    new Arm(-1,0,sign*8,false,0));
            var seam = edge(mesh.section(slope),1);
            assertEquals(seam,edge(mesh.section(through),0));
            assertEquals(seam,edge(mesh.section(layout(true,0,landing)),0));
            assertEquals(44,seam.size());
        }
    }

    @Test void climbingLightsStayRoundAndCentredAboveLevelImposts() throws IOException {
        var mesh = mesh();
        for (int direction : List.of(-1,1)) {
            for (int rise : List.of(0,4)) {
                int centre = direction*rise;
                var flight = mesh.section(layout(false,centre,new Arm(1,0,8*direction,false,0),
                        new Arm(-1,0,2*centre-8*direction,false,0)));
                double grade = direction*(8-rise)/8.0;
                double radius = rise == 0 ? .070 : .073;
                for (double x : new double[]{-.375,-.125,.125,.375}) {
                    double y = centre/16.0+grade*x;
                    // All eight samples of the circular setting lie in the
                    // vertical face. A sheared opening fails on both sides.
                    for (int k=0; k<8; ++k) {
                        double a = k*Math.PI/4;
                        vertex(flight,.5+x+radius*Math.cos(a),y+.78+radius*Math.sin(a),.522);
                    }
                    for (int side : new int[]{-1,1}) vertex(flight,.5+x+side*.0925,y+.573,.522);
                }
                if (rise==0) {
                    var foot = mesh.section(layout(true,0,new Arm(1,0,8,false,0)));
                    var head = mesh.section(layout(true,0,new Arm(-1,0,-8,false,0)));
                    assertTrue(foot.faces.length + flight.faces.length + head.faces.length <= 6600);
                }
            }
        }
    }

    private static void vertex(GothicWallMesh.Section section,double x,double y,double z) {
        for (var p : section.vertices)
            if (Math.abs(p.x()-x)<1e-5 && Math.abs(p.y()-y)<1e-5 && Math.abs(p.z()-z)<1e-5) return;
        fail("Missing profile point " + x + ", " + y + ", " + z);
    }

    @Test void shallowPierKeepsTheDeckLevelAndCarriesTheHalfGradeIntoTheStone() throws IOException {
        var mesh = mesh();
        for (int sign : List.of(-1,1)) {
            var slope = new Arm(1,0,sign*8,false,0,false,sign*8-8,false,true);
            var flat = new Arm(-1,0,0,false,0,false,sign<0 ? -7 : 0,true);
            var landing = layout(true,0,slope,flat);
            assertEquals(sign*4,slope.start(landing.rise()));
            assertEquals(0,flat.start(landing.rise()));
            assertEquals(sign>0 ? .34 : 0,landing.capLift(),1e-6);
            var section = mesh.section(landing);
            check(section);
            vertex(section,.68,1+.34*sign,.546);
            vertex(section,.32,1,.546);
            vertex(section,.84,.78+.42*sign+.073,.522);
            var rail = layout(false,-4*sign,new Arm(-1,0,-8*sign,false,0),new Arm(1,0,0,false,0,false,-8));
            assertEquals(edge(section,1),edge(mesh.section(rail),0).stream().map(key -> {
                int split=key.indexOf('/');
                return (Integer.parseInt(key.substring(0,split))+100000*sign)+key.substring(split);
            }).collect(java.util.stream.Collectors.toSet()));
        }
    }

    @Test void piercedSideIsCutAroundBothHandsOfTheSlopingCoping() throws IOException {
        var mesh = mesh();
        for (boolean pier : List.of(false,true)) {
            for (int centre : List.of(-4,0,4)) {
                for (int end : List.of(-8,0,8)) {
                    if (Math.abs(end-centre)>8) continue;
                    var layout = layout(pier, centre, new Arm(1,0,end,false,0));
                    var section = mesh.section(layout);
                    double x = pier ? .68 : .614;
                    double cut = centre/16.0+(end-centre)/8.0*(x-.5);
                    int triangles = 0;
                    boolean left = false, right = false;
                    for (int i=0; i<section.vertices.length; i+=3) {
                        var a=section.vertices[i];
                        var b=section.vertices[i+1];
                        var c=section.vertices[i+2];
                        if (Math.abs(a.x()-x)>1e-5 || Math.abs(b.x()-x)>1e-5 || Math.abs(c.x()-x)>1e-5) continue;
                        double normal = (b.y()-a.y())*(c.z()-a.z()) - (c.y()-a.y())*(b.z()-a.z());
                        assertTrue(normal>1e-9,"Folded pier face " + layout);
                        triangles++;
                        for (var p : List.of(a,b,c)) {
                            if (Math.abs(p.y()-cut-1) > 1e-5) continue;
                            left |= Math.abs(p.z()-.454) < 1e-5;
                            right |= Math.abs(p.z()-.546) < 1e-5;
                        }
                    }
                    assertTrue(triangles>0 && left && right, "Coping does not meet the cut " + layout);
                }
            }
        }
    }

    @Test void allSocketsRakesAndHandsHaveOrientedTriangles() throws IOException {
        var mesh = mesh();
        for (boolean pier : List.of(false,true)) {
            for (int turn=0; turn<4; ++turn) {
                int x = new int[]{1,0,-1,0}[turn], z = new int[]{0,1,0,-1}[turn];
                for (int rise : List.of(-4,0,4)) {
                    for (int end : List.of(-8,0,8)) {
                        check(mesh.section(layout(pier,rise,new Arm(x,z,end,false,0),new Arm(-z,x,0,false,0))));
                    }
                }
                check(mesh.section(layout(pier,0,new Arm(x-z,z+x,0,false,0),new Arm(-x,z,0,false,0))));
                for (int hand : List.of(-1,1))
                    check(mesh.section(layout(pier,0,new Arm(2*x-hand*z,2*z+hand*x,0,false,0))));
                check(mesh.section(layout(pier,0,new Arm(x,z,0,true,0))));
            }
            check(mesh.section(layout(pier,0)));
        }
    }

    private static void check(GothicWallMesh.Section section) {
        assertTrue(section.faces.length>0);
        for (int i=0; i<section.vertices.length; i+=3) {
            var p=section.vertices[i];
            var q=section.vertices[i+1];
            var r=section.vertices[i+2];
            float a=q.x()-p.x(), b=q.y()-p.y(), c=q.z()-p.z();
            float u=r.x()-p.x(), v=r.y()-p.y(), w=r.z()-p.z();
            double area=Math.abs(b*w-c*v)+Math.abs(c*u-a*w)+Math.abs(a*v-b*u);
            if (!(area>1e-10) || !Float.isFinite(p.nx()+p.ny()+p.nz()))
                fail("Collapsed triangle: " + p + " " + q + " " + r);
        }
    }
}
