package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockView;
import java.util.ArrayList;
import java.util.List;

/** Native EAST-facing edges and the signed incline on the other side of each end. */
public final class CopingConnections {
    public static final int WEST=1,EAST=2,NORTH=4,SOUTH=8;
    // Native flat-parent side bevel metrics; raw-model tests check all four edges.
    public static final double SIDE_BEVEL_RUN_OVERHANG=.03125;
    public static final double SIDE_BEVEL_OUTER_OVERHANG=.0671261556037529;
    public static final double SIDE_BEVEL_INNER_REACH=.038041381118820716;
    private static final double[] GRADIENTS={0,0,.5,1,2,-.5,-1,-2};
    // Keep the original low byte. Each extra pair holds signed north/south
    // pitches, either on a flat cap or across the cap at one end of a ramp.
    private static final int SIDES=8, WEST_TURN=14, EAST_TURN=20;
    private static final int[] ENDS={-1,1};
    private CopingConnections() {}

    public record HorizontalEnd(int axis,int sign,double halfLength,double halfWidth,List<CopingHorizontalMitre.Cut> cuts,double overhang) {
        public HorizontalEnd { cuts=List.copyOf(cuts); }
        public HorizontalEnd(int axis,int sign,double halfLength,double halfWidth,List<CopingHorizontalMitre.Cut> cuts) {
            this(axis,sign,halfLength,halfWidth,cuts,.125);
        }
        public double lateral(double x,double z) { return axis==0 ? z-.5 : .5-x; }
        public double run(double x,double z) { return (axis==0 ? x : z)-.5; }
        public double cut(double lateral,int branch) {
            int index=branch<0 ? 0 : branch>0 ? 2 : lateral < -halfWidth ? 0 : lateral > halfWidth ? 2 : 1;
            return cuts.get(index).at(lateral);
        }
        public int edge() { return axis==0 ? (sign<0 ? WEST : EAST) : (sign<0 ? NORTH : SOUTH); }
        public double distance(double x,double z,int branch) { return run(x,z)-cut(lateral(x,z),branch); }
        public double expansion() {
            double reach=halfLength;
            for(double lateral:new double[]{-halfWidth-overhang,-halfWidth,0,halfWidth,halfWidth+overhang})
                reach=Math.max(reach,sign*cut(lateral,0));
            return reach/halfLength;
        }
    }
    /** Named side bevels keep a fixed perimeter offset, including their inward lip. */
    public static int bevelBranch(int edge,HorizontalEnd end) {
        if(end.axis()==0) return (edge&NORTH)!=0 ? -1 : (edge&SOUTH)!=0 ? 1 : 0;
        return (edge&EAST)!=0 ? -1 : (edge&WEST)!=0 ? 1 : 0;
    }
    /** Extend joined run bounds before exact half-plane clipping; centres and cross-sections stay fixed. */
    public static CopingHorizontalMitre.Point expand(double x,double z,List<HorizontalEnd> ends) {
        double a=x,b=z;
        for(var end:ends) {
            double run=end.run(x,z);
            if(end.sign()*run>0) {
                double shift=run*(end.expansion()-1);
                if(end.axis()==0) a+=shift; else b+=shift;
            }
        }
        return new CopingHorizontalMitre.Point(a,b);
    }
    public record Joins(int key,double westCut,double eastCut,List<HorizontalEnd> horizontal) {
        public Joins { horizontal=List.copyOf(horizontal); }
        public Joins(int key) { this(key,0,1,List.of()); }
        public Joins(int key,double westCut,double eastCut) { this(key,westCut,eastCut,List.of()); }
        public int mask() { return ((key&7)!=0 ? WEST : 0) | ((key&56)!=0 ? EAST : 0)
                | ((key&64)!=0 ? NORTH : 0) | ((key&128)!=0 ? SOUTH : 0); }
        public double westGradient() { return GRADIENTS[key&7]; }
        public double eastGradient() { return GRADIENTS[(key>>3)&7]; }
        public double northGradient() { return GRADIENTS[(key>>SIDES)&7]; }
        public double southGradient() { return GRADIENTS[(key>>(SIDES+3))&7]; }
        public boolean hasCrossPitch() { return (key>>SIDES)!=0; }
        public double turnGradient(boolean west,boolean north) {
            return GRADIENTS[(key>>((west ? WEST_TURN : EAST_TURN)+(north ? 0 : 3)))&7];
        }
        public static Joins samePlane(CopingBlock.Surface profile,int mask) {
            int code=code(profile.gradient());
            return new Joins(((mask&WEST)!=0 ? code : 0) | ((mask&EAST)!=0 ? code<<3 : 0)
                    | ((mask&NORTH)!=0 ? 64 : 0) | ((mask&SOUTH)!=0 ? 128 : 0));
        }
    }

    /** Keep the existing local frame. A second ramp may join across this frame. */
    public static Direction facing(BlockView world,BlockState state,BlockPos pos) {
        Direction facing=state.get(CopingBlock.FACING);
        CopingBlock.Surface surface=state.get(CopingBlock.SURFACE);
        if(!surface.flat()) return facing;
        for(Direction direction:Direction.Type.HORIZONTAL) for(int distance=1;distance<=2;distance++) for(int y=-1;y<=1;y++) {
            Direction axis=joiningFacing(world,state,pos,pos.offset(direction,distance).up(y));
            if (axis!=null) return axis;
        }
        for(int y=-1;y<=1;y+=2) {
            Direction axis=joiningFacing(world,state,pos,pos.up(y));
            if (axis!=null) return axis;
        }
        return facing;
    }

    private static Direction joiningFacing(BlockView world,BlockState state,BlockPos pos,BlockPos owner) {
        BlockState other=world.getBlockState(owner);
        if (!sameDesign(state,other) || other.get(CopingBlock.SURFACE).flat()) return null;
        if(other.get(CopingBlock.SURFACE).aligned()) return null;
        Direction axis=other.get(CopingBlock.FACING);
        int dx=owner.getX()-pos.getX()-(other.get(CopingBlock.OFFSET) ? axis.getOffsetX() : 0);
        int dz=owner.getZ()-pos.getZ()-(other.get(CopingBlock.OFFSET) ? axis.getOffsetZ() : 0);
        return joins(state.get(CopingBlock.SURFACE),axis,other.get(CopingBlock.SURFACE),axis,dx,owner.getY()-pos.getY(),dz)!=0 ? axis : null;
    }

    public static int mask(BlockView world,BlockState state,BlockPos pos) { return resolve(world,state,pos).mask(); }

    public static boolean hasAlignedNeighbour(BlockView world,BlockPos pos) {
        return hasAlignedNeighbour(world,world.getBlockState(pos),pos);
    }
    public static boolean hasAlignedNeighbour(BlockView world,BlockState source,BlockPos pos) {
        return needsJoinedOutline(world,source,pos,null);
    }

    /** Reuse the eight-cell diagonal check for downhill tips beyond the free cap. */
    static boolean needsJoinedOutline(BlockView world,BlockState source,BlockPos pos,CopingDesign design) {
        for(int x=-1;x<=1;x++) for(int z=-1;z<=1;z++) if(x!=0 || z!=0) {
            BlockState state=world.getBlockState(pos.add(x,0,z));
            if(!sameDesign(source,state)) continue;
            var surface=state.get(CopingBlock.SURFACE);
            if(surface.aligned()) return true;
            if(design==null || surface.flat() || surface.high!=0 || surface.start!=0) continue;
            Direction downhill=state.get(CopingBlock.FACING);
            if(downhill.getOffsetX()==x && downhill.getOffsetZ()==z
                    && design.thickness()*Math.tan(Math.atan(surface.gradient())/2)>design.overhang()) return true;
        }
        return false;
    }

    public static Joins resolve(BlockView world,BlockState state,BlockPos pos) {
        return resolve(world,state,pos,facing(world,state,pos));
    }

    public static Joins resolve(BlockView world,BlockState state,BlockPos pos,Direction facing) {
        CopingBlock.Surface surface=state.get(CopingBlock.SURFACE);
        if(surface.aligned()) return horizontal(world,state,pos,facing,new Joins(0));
        BlockPos anchor=state.get(CopingBlock.OFFSET) ? pos.offset(facing.getOpposite()) : pos;
        int key=0;
        // Offset steep owners can be two cells away even when the physical ends meet.
        for(Direction direction:Direction.Type.HORIZONTAL) for(int distance=1;distance<=2;distance++) for(int y=-1;y<=1;y++)
            key=add(world,state,facing,anchor,pos.offset(direction,distance).up(y),key);
        for(int y=-1;y<=1;y+=2) key=add(world,state,facing,anchor,pos.up(y),key);
        Joins legacy=new Joins(key);
        // Horizontal fits use the full-height plane at this owner Y. Lower flat
        // caps keep height-aware legacy joins and cannot mitre with that plane.
        return surface==CopingBlock.Surface.FLAT ? horizontal(world,state,pos,facing,legacy) : legacy;
    }

    private record Candidate(int axis,int sign,int dx,int dz,int targetAxis,int targetSign,
                             CopingHorizontalMitre.Mitre mitre,double score) { }
    private static final class Neighbours {
        final BlockView world; final BlockPos origin; final BlockState[] states=new BlockState[25]; final Direction[] facings=new Direction[25];
        Neighbours(BlockView world,BlockPos origin,BlockState source,Direction facing) {
            this.world=world; this.origin=origin; states[12]=source; facings[12]=facing;
        }
        BlockState get(int x,int z) {
            int index=(x+2)*5+z+2;
            if(states[index]==null) states[index]=world.getBlockState(origin.add(x,0,z));
            return states[index];
        }
        Direction facing(int x,int z) {
            int index=(x+2)*5+z+2;
            if(facings[index]==null) facings[index]=CopingConnections.facing(world,get(x,z),origin.add(x,0,z));
            return facings[index];
        }
    }
    private static Joins horizontal(BlockView world,BlockState state,BlockPos pos,Direction facing,Joins legacy) {
        List<HorizontalEnd> ends=new ArrayList<>(); int key=legacy.key();
        Neighbours neighbours=new Neighbours(world,pos,state,facing);
        for(int axis=0;axis<(state.get(CopingBlock.SURFACE).aligned() ? 1 : 2);axis++) for(int sign:ENDS) {
            int edge=axis==0 ? (sign<0 ? WEST : EAST) : (sign<0 ? NORTH : SOUTH);
            if((legacy.mask()&edge)!=0) continue;
            Candidate best=best(neighbours,state,0,0,facing,axis,sign);
            if(best==null) continue;
            BlockState target=neighbours.get(best.dx,best.dz);
            Direction targetFacing=neighbours.facing(best.dx,best.dz);
            Candidate reverse=best(neighbours,target,best.dx,best.dz,targetFacing,best.targetAxis,best.targetSign);
            if(reverse==null || best.dx+reverse.dx!=0 || best.dz+reverse.dz!=0
                    || reverse.targetAxis!=axis || reverse.targetSign!=sign) continue;
            var rail=rail(state,facing,axis,0,0);
            HorizontalEnd end=new HorizontalEnd(axis,sign,rail.length()/2,rail.width()/2,best.mitre.sourceCuts(),
                    ((CopingBlock)state.getBlock()).design().overhang());
            ends.add(end);
            key|=switch(end.edge()) { case WEST -> 1; case EAST -> 8; case NORTH -> 64; default -> 128; };
        }
        return ends.isEmpty() ? legacy : new Joins(key,legacy.westCut(),legacy.eastCut(),ends);
    }

    private static Candidate best(Neighbours neighbours,BlockState state,int ownerX,int ownerZ,Direction facing,int axis,int sign) {
        var source=rail(state,facing,axis,0,0); Candidate best=null;
        for(int x=-1;x<=1;x++) for(int z=-1;z<=1;z++) {
            if(x==0 && z==0) continue;
            BlockState other=neighbours.get(ownerX+x,ownerZ+z);
            if(!sameDesign(state,other)) continue;
            var surface=other.get(CopingBlock.SURFACE);
            if(surface!=CopingBlock.Surface.FLAT && !surface.aligned()) continue;
            if(!state.get(CopingBlock.SURFACE).aligned() && !surface.aligned()) continue;
            for(int targetAxis=0;targetAxis<(surface.aligned() ? 1 : 2);targetAxis++) {
                var target=rail(other,neighbours.facing(ownerX+x,ownerZ+z),targetAxis,x,z);
                if(!touches(source,target)) continue;
                for(int targetSign:ENDS) {
                    var mitre=CopingHorizontalMitre.solve(source,sign,target,targetSign);
                    // A touching straight/diagonal corner can meet beyond the
                    // flat cap's original end. Bound that extension by the narrower wall's half-width, and
                    // keep one centre intersection on its original run to prevent
                    // two distant, mutually extended rails forming a false join.
                    double extension=state.get(CopingBlock.SURFACE)==CopingBlock.Surface.FLAT || surface==CopingBlock.Surface.FLAT
                            ? Math.min(source.width(),target.width())/2 : 0;
                    if(mitre==null || !mitre.reaches(extension)
                            || (mitre.sourceDistance()>source.length()/2+.00001
                                && mitre.targetDistance()>target.length()/2+.00001)
                            || !finiteEnd(source,sign,mitre.sourceCuts(),((CopingBlock)state.getBlock()).design())
                            || !finiteEnd(target,targetSign,mitre.targetCuts(),((CopingBlock)other.getBlock()).design())) continue;
                    double score=mitre.sourceDistance()+mitre.targetDistance();
                    Candidate candidate=new Candidate(axis,sign,x,z,targetAxis,targetSign,mitre,score);
                    if(best==null || score<best.score-.00001 || (equal(score,best.score)
                            && (x<best.dx || (x==best.dx && z<best.dz)))) best=candidate;
                }
            }
        }
        return best;
    }
    /** A join may extend its own end, but cannot erase the rail's opposite free end. */
    private static boolean finiteEnd(CopingHorizontalMitre.Rail rail,int sign,List<CopingHorizontalMitre.Cut> cuts,CopingDesign design) {
        double width=rail.width()/2;
        for(double p:new double[]{-width-design.overhang(),-width-.03125,-width,0,width,width+.03125,width+design.overhang()}) {
            int branch=p < -width ? 0 : p > width ? 2 : 1;
            double overhang=Math.max(0,Math.abs(p)-width);
            if(sign*cuts.get(branch).at(p)<-rail.length()/2-overhang-.00001) return false;
        }
        // Side bevels retain their authored run span. Their lateral cross-section
        // must not borrow the base's larger longitudinal overhang at the free end.
        for(var bevel:design.bevels()) {
            double bevelLimit=-rail.length()/2-bevel.runOverhang()-.00001;
            if(sign*cuts.get(0).at(-width-bevel.outerOverhang())<bevelLimit
                    || sign*cuts.get(0).at(-width+bevel.innerReach())<bevelLimit
                    || sign*cuts.get(2).at(width+bevel.outerOverhang())<bevelLimit
                    || sign*cuts.get(2).at(width-bevel.innerReach())<bevelLimit) return false;
        }
        return true;
    }

    private static CopingHorizontalMitre.Rail rail(BlockState state,Direction facing,int axis,int x,int z) {
        var surface=state.get(CopingBlock.SURFACE); var pose=surface.fit.pose(facing);
        return new CopingHorizontalMitre.Rail(x+pose.centreX(),z+pose.centreZ(),pose.yawRadians()+axis*Math.PI/2,
                axis==0 ? pose.runLength() : pose.width(),axis==0 ? pose.width() : pose.runLength());
    }

    /** Reject detached corners: SAT permits area overlap or one positive-length shared edge. */
    private static boolean touches(CopingHorizontalMitre.Rail a,CopingHorizontalMitre.Rail b) {
        double[] angles={a.yaw(),a.yaw()+Math.PI/2,b.yaw(),b.yaw()+Math.PI/2};
        double zeroAngle=Double.NaN;
        for(double angle:angles) {
            double x=Math.cos(angle),z=Math.sin(angle);
            double ar=Math.abs(Math.cos(a.yaw())*x+Math.sin(a.yaw())*z)*a.length()/2
                    +Math.abs(-Math.sin(a.yaw())*x+Math.cos(a.yaw())*z)*a.width()/2;
            double br=Math.abs(Math.cos(b.yaw())*x+Math.sin(b.yaw())*z)*b.length()/2
                    +Math.abs(-Math.sin(b.yaw())*x+Math.cos(b.yaw())*z)*b.width()/2;
            double overlap=ar+br-Math.abs((b.x()-a.x())*x+(b.z()-a.z())*z);
            if(overlap<-.00001) return false;
            if(overlap<=.00001) {
                if(Double.isFinite(zeroAngle) && Math.abs(Math.sin(angle-zeroAngle))>.00001) return false;
                zeroAngle=angle;
            }
        }
        return true;
    }

    private static int add(BlockView world,BlockState state,Direction facing,BlockPos anchor,BlockPos owner,int key) {
        BlockState other=world.getBlockState(owner);
        if (!sameDesign(state,other)) return key;
        if(other.get(CopingBlock.SURFACE).aligned()) return key;
        Direction otherFacing=other.get(CopingBlock.FACING);
        BlockPos otherAnchor=other.get(CopingBlock.OFFSET) ? owner.offset(otherFacing.getOpposite()) : owner;
        CopingBlock.Surface otherSurface=other.get(CopingBlock.SURFACE);
        var surface=state.get(CopingBlock.SURFACE);
        int mask=joins(surface,facing,otherSurface,otherFacing,otherAnchor.getX()-anchor.getX(),
                otherAnchor.getY()-anchor.getY(),otherAnchor.getZ()-anchor.getZ());
        if(mask==0) return key;
        if(mask==NORTH || mask==SOUTH) {
            key|=mask==NORTH ? 64 : 128;
            if(surface.flat() && !otherSurface.flat()) {
                double grade=otherSurface.gradient()*(otherFacing==facing.rotateYClockwise() ? 1 : -1);
                key|=code(grade)<<(mask==NORTH ? SIDES : SIDES+3);
            }
            return key;
        }
        if(!surface.flat() && otherSurface.flat()) {
            int turns=sidePitches(world,other,otherAnchor,facing);
            key|=turns<<(mask==WEST ? WEST_TURN : EAST_TURN);
        }
        double gradient=otherSurface.gradient()*(facing==otherFacing.getOpposite() ? -1 : 1);
        int code=code(gradient);
        return mask==WEST ? (key&~7)|code : (key&~56)|(code<<3);
    }

    // Only a ramp ending on a flat needs the other ramp's pitch. A flat source
    // never follows another end. A stacked steep upper can be owned above the cap.
    private static int sidePitches(BlockView world,BlockState flat,BlockPos pos,Direction facing) {
        int key=add(world,flat,facing,pos,pos.up(),0);
        for(int sign:ENDS) {
            BlockPos side=pos.offset(facing.rotateYClockwise(),sign);
            key=add(world,flat,facing,pos,side,key);
            key=add(world,flat,facing,pos,side.up(),key);
        }
        return key>>SIDES;
    }

    public static int joins(CopingBlock.Surface a,Direction facing,CopingBlock.Surface b,Direction otherFacing,int dx,int dy,int dz) {
        if(a.aligned() || b.aligned()) return 0;
        Direction cross=facing.rotateYClockwise();
        if (!b.flat() && facing.getAxis()!=otherFacing.getAxis()) {
            if(!a.flat()) return 0;
            return switch(joins(a,cross,b,otherFacing,dx,dy,dz)) {
                case WEST -> NORTH;
                case EAST -> SOUTH;
                default -> 0;
            };
        }
        int x=dx*facing.getOffsetX()+dz*facing.getOffsetZ();
        int z=dx*cross.getOffsetX()+dz*cross.getOffsetZ();
        boolean reverse=!b.flat() && facing==otherFacing.getOpposite();
        double start=reverse ? 1-b.end : b.start,end=reverse ? 1-b.start : b.end;
        double high=reverse ? b.low : b.high,low=reverse ? b.high : b.low;
        if (z==0) {
            if (equal(a.start,end+x) && equal(a.high,low+dy)) return WEST;
            if (equal(a.end,start+x) && equal(a.low,high+dy)) return EAST;
        }
        if (x==0 && equal(a.start,start) && equal(a.end,end)
                && equal(a.high,high+dy) && equal(a.low,low+dy)) {
            if (z==-1) return NORTH;
            if (z==1) return SOUTH;
        }
        return 0;
    }
    private static int code(double gradient) {
        for(int i=1;i<GRADIENTS.length;i++) if (equal(gradient,GRADIENTS[i])) return i;
        throw new IllegalArgumentException("Unsupported coping incline "+gradient);
    }
    private static boolean sameDesign(BlockState a,BlockState b) {
        return a.getBlock() instanceof CopingBlock first && b.getBlock() instanceof CopingBlock second
                && first.design()==second.design();
    }
    private static boolean equal(double a,double b) { return Math.abs(a-b)<.00001; }
}
