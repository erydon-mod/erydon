package com.oliver.erydon.block;

import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.EmptyBlockView;

/** Bounded owner test used by the world ray traversal for projecting column and surround parts. */
public final class ArchitecturalPartRaycast {
    private ArchitecturalPartRaycast() { }

    public static boolean mayCollideAtEdge(BlockState state) {
        if (state.getBlock() instanceof AlcoveBlock alcove) return alcove.mayProjectDiagonally();
        return state.getBlock() instanceof ArchRomanesqueBlock
                && !state.get(ArchRomanesqueBlock.ARRANGEMENT).isVoid()
                && (state.getBlock() instanceof ArchGeorgianBlock || !state.get(ArchRomanesqueBlock.ARRANGEMENT).isWide());
    }

    public static boolean mayCollideAtCorner(BlockState state) {
        if (state.getBlock() instanceof AlcoveBlock alcove) return alcove.hasGeorgianCrest(state);
        return state.getBlock().getClass() == ArchRomanesqueBlock.class
                && !state.get(ArchRomanesqueBlock.ARRANGEMENT).isVoid() && !state.get(ArchRomanesqueBlock.ARRANGEMENT).isWide();
    }

    public static boolean canReach(BlockState state, int dx, int dy, int dz) {
        if (Math.abs(dx) > 1 || Math.abs(dy) > 1 || Math.abs(dz) > 1) return false;
        VoxelShape shape;
        if (state.getBlock() instanceof AlcoveBlock alcove) {
            if (dx == 0 && dy == 0 && dz == 0) return true;
            shape = alcove.getShape(state);
        } else if (state.getBlock() instanceof ArchRomanesqueBlock) {
            if (state.get(ArchRomanesqueBlock.ARRANGEMENT).isVoid()) return false;
            if (dx == 0 && dy == 0 && dz == 0) return true;
            shape = state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN, ShapeContext.absent());
        } else if (state.getBlock() instanceof WindowGothicBlock) {
            // This is only a broad phase. The live outline resolves the bottom row.
            var side = state.get(WindowGothicBlock.SILL_SIDE);
            if (dy > 0 || side == WindowFrenchGeorgianBlock.SillSide.NONE) return false;
            if (dx == 0 && dz == 0) return true;
            if (side == WindowFrenchGeorgianBlock.SillSide.INWARD) return false;
            Direction face = state.get(WindowGothicBlock.FACING);
            Direction other = WindowGothicBlock.secondaryFacing(state);
            return dx == face.getOffsetX() && dz == face.getOffsetZ()
                    || other != null && dx == other.getOffsetX() && dz == other.getOffsetZ();
        } else if (dy > 0 || Math.abs(dx) + Math.abs(dy) + Math.abs(dz) > 1) {
            return false;
        } else if (state.getBlock() instanceof WindowArchBlock || state.getBlock() instanceof WindowFrenchGeorgianBlock) {
            boolean projecting = state.getBlock() instanceof WindowArchBlock ? WindowArchBlock.hasSill(state)
                    : state.get(WindowFrenchGeorgianBlock.OPEN);
            if (!projecting || dy != 0) return false;
            if (dx == 0 && dz == 0) return true;
            shape = state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN, ShapeContext.absent());
        } else if (state.getBlock() instanceof ColumnBlock column) {
            if (dy != 0 || !ColumnBlock.isDiagonal(state)) return false;
            if (dx == 0 && dz == 0) return true;
            shape = column.authoredShape(state);
        } else if (state.getBlock() instanceof SurroundBlock && !state.get(SurroundBlock.SECTION).isEmpty()) {
            if (dx == 0 && dy == 0 && dz == 0) return true;
            shape = state.getCollisionShape(EmptyBlockView.INSTANCE, BlockPos.ORIGIN, ShapeContext.absent());
        } else {
            return false;
        }
        if (shape.isEmpty()) return false;
        return crosses(shape, Direction.Axis.X, dx) && crosses(shape, Direction.Axis.Y, dy) && crosses(shape, Direction.Axis.Z, dz);
    }

    private static boolean crosses(VoxelShape shape, Direction.Axis axis, int offset) {
        return offset == 0 || (offset < 0 ? shape.getMin(axis) < 0 : shape.getMax(axis) > 1);
    }
}
