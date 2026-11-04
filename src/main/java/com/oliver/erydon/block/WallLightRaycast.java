package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockView;

/** A layer-mounted light can occupy its supporting cell and a touching lateral cell. */
public final class WallLightRaycast {
    private WallLightRaycast() { }

    public static BlockHitResult closest(BlockView world, Vec3d start, Vec3d end, BlockPos cell,
                                          BlockState cellState, BlockHitResult original) {
        if (cellState.getBlock() instanceof WallLightBlock && original != null
                && original.getBlockPos().equals(cell) && !contains(cell, original.getPos())) original = null;
        BlockHitResult best = original;
        for (int x = -1; x <= 1; x++) for (int z = -1; z <= 1; z++) {
            if (x == 0 && z == 0) continue;
            BlockPos owner = cell.add(x, 0, z);
            BlockState state = world.getBlockState(owner);
            if (!(state.getBlock() instanceof WallLightBlock)
                    || WallLightSupport.offset(world, owner, state) == WallLightMount.NONE) continue;
            var hit = state.getOutlineShape(world, owner, ShapeContext.absent()).raycast(start, end, owner);
            // Do not let a translated outline bypass an opaque DDA cell in front of it.
            if (hit != null && contains(cell, hit.getPos()) && (best == null
                    || hit.getPos().squaredDistanceTo(start) < best.getPos().squaredDistanceTo(start))) best = hit;
        }
        return best;
    }

    private static boolean contains(BlockPos cell, Vec3d point) {
        double epsilon = 1.0e-7;
        return point.x >= cell.getX() - epsilon && point.x <= cell.getX() + 1 + epsilon
                && point.y >= cell.getY() - epsilon && point.y <= cell.getY() + 1 + epsilon
                && point.z >= cell.getZ() - epsilon && point.z <= cell.getZ() + 1 + epsilon;
    }
}
