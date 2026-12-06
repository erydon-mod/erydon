package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;

/** Pitched caps occupy part of the supporting cell; raycast their owning cell too. */
public final class CopingRaycast {
    private CopingRaycast() { }
    public static BlockHitResult closest(BlockView world, Vec3d start, Vec3d end, BlockPos cell,
                                          BlockState support, BlockHitResult original) {
        BlockHitResult neighbourHit=original;
        if (original != null && support.getBlock() instanceof CopingBlock
                && original.getBlockPos().equals(cell) && !contains(cell, original.getPos())) neighbourHit = null;
        // All finite touching fit pairs stay within two owner cells, including
        // sharp mixed-width corners. Skip this lookup above the thin cap slab.
        if(touchesCapSlab(start,end,cell,0)) for(int x=-2;x<=2;x++) for(int z=-2;z<=2;z++) if(x!=0 || z!=0) {
            BlockPos owner=cell.add(x,0,z); BlockState state=world.getBlockState(owner);
            if(state.getBlock() instanceof CopingBlock && (state.get(CopingBlock.SURFACE).aligned()
                    || state.get(CopingBlock.SURFACE)==CopingBlock.Surface.FLAT))
                neighbourHit=candidate(world,start,end,cell,owner,state,neighbourHit);
        }
        // A lower slab cap is owned one cell above its visible half-height band.
        // Include neighbouring owners so its overhang is targetable through air.
        if (touchesCapSlab(start,end,cell,.5)) for (int x=-1;x<=1;x++) for (int z=-1;z<=1;z++) {
            BlockPos owner=cell.add(x,1,z);
            BlockState state=world.getBlockState(owner);
            if (state.getBlock() instanceof CopingBlock && state.get(CopingBlock.SURFACE)==CopingBlock.Surface.FLAT_HALF)
                neighbourHit=candidate(world,start,end,cell,owner,state,neighbourHit);
        }
        if (!(support.getBlock() instanceof SlopeBlock || support.getBlock() instanceof ShallowSlopeBlock
                || support.getBlock() instanceof SlopeSteepBlock || support.getBlock() instanceof SlopeVerticalBlock
                || support.getBlock() instanceof SlopeVerticalShallowBroadBlock || support.getBlock() instanceof SlopeVerticalShallowNarrowBlock)) return neighbourHit;
        BlockHitResult best = candidate(world,start,end,cell,cell.up(),neighbourHit);
        if(support.getBlock() instanceof SlopeVerticalBlock || support.getBlock() instanceof SlopeVerticalShallowBroadBlock
                || support.getBlock() instanceof SlopeVerticalShallowNarrowBlock) {
            for(int x=-1;x<=1;x++) for(int z=-1;z<=1;z++) if(x!=0 || z!=0)
                best=candidate(world,start,end,cell,cell.up().add(x,0,z),best);
        }
        if (support.getBlock() instanceof SlopeSteepBlock) {
            for (Direction facing : Direction.Type.HORIZONTAL) for (int y=0;y<=1;y++) {
                best=candidate(world,start,end,cell,cell.up(y).offset(facing),best);
            }
        }
        return best;
    }
    private static BlockHitResult candidate(BlockView world,Vec3d start,Vec3d end,BlockPos cell,BlockPos owner,BlockHitResult best) {
        return candidate(world,start,end,cell,owner,world.getBlockState(owner),best);
    }
    private static BlockHitResult candidate(BlockView world,Vec3d start,Vec3d end,BlockPos cell,BlockPos owner,BlockState state,BlockHitResult best) {
        if (!(state.getBlock() instanceof CopingBlock)) return best;
        BlockPos source=CopingBlock.supportPos(state,owner);
        if (!source.equals(cell) && !(state.get(CopingBlock.OFFSET) && source.up().equals(cell))
                && !state.get(CopingBlock.SURFACE).aligned()) {
            if(!state.get(CopingBlock.SURFACE).flat()) return best;
        }
        var hit=state.getOutlineShape(world,owner,ShapeContext.absent()).raycast(start,end,owner);
        // Stop traversal only at a surface in this cell. A nearer wall in the
        // next cell must win even when a cap two cells away is in lookup range.
        if (hit!=null && !contains(cell,hit.getPos())) return best;
        if (hit != null && best != null && best.getBlockPos().equals(cell) && source.equals(cell)
                && state.get(CopingBlock.SURFACE) == CopingBlock.Surface.FLAT_HALF) {
            BlockState base = world.getBlockState(cell);
            if (base.getBlock() instanceof LayerMultifaceBlock) {
                // Its central editing handle reaches to the top of the cell. A real cap
                // over that layer wins over the handle, but never over a nearer solid face.
                BlockHitResult physical = base.getCollisionShape(world, cell).raycast(start, end, cell);
                if (physical == null || hit.getPos().squaredDistanceTo(start) < physical.getPos().squaredDistanceTo(start))
                    return hit;
            }
        }
        if (hit!=null && (best==null || hit.getPos().squaredDistanceTo(start)<best.getPos().squaredDistanceTo(start))) return hit;
        return best;
    }
    private static boolean contains(BlockPos cell,Vec3d point) {
        double epsilon=.0000001;
        return point.x>=cell.getX()-epsilon && point.x<=cell.getX()+1+epsilon
                && point.y>=cell.getY()-epsilon && point.y<=cell.getY()+1+epsilon
                && point.z>=cell.getZ()-epsilon && point.z<=cell.getZ()+1+epsilon;
    }
    private static boolean touchesCapSlab(Vec3d start,Vec3d end,BlockPos cell,double baseY) {
        double entry=0,exit=1;
        for(int axis=0;axis<3;axis++) {
            double a=axis==0 ? start.x : axis==1 ? start.y : start.z;
            double d=(axis==0 ? end.x : axis==1 ? end.y : end.z)-a;
            double low=axis==0 ? cell.getX() : axis==1 ? cell.getY() : cell.getZ();
            if(Math.abs(d)<.0000001) { if(a<low || a>low+1) return false; continue; }
            double first=(low-a)/d,last=(low+1-a)/d;
            entry=Math.max(entry,Math.min(first,last)); exit=Math.min(exit,Math.max(first,last));
        }
        if(entry>exit) return false;
        double y1=start.y+(end.y-start.y)*entry,y2=start.y+(end.y-start.y)*exit;
        return Math.min(y1,y2)<=cell.getY()+baseY+CopingDesign.maxThickness()+.00001
                && Math.max(y1,y2)>=cell.getY()+baseY-.00001;
    }
}
