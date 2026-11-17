package com.oliver.erydon.item;

import com.oliver.erydon.block.GlazingVerticalSlopeBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.util.ActionResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;

/** Extend a diagonal pane through its real end, rather than into a cardinal neighbour. */
public final class GlazingVerticalDiagonalItem extends ErydonBlockItem {
    private static final double BOUNDARY_EPSILON = 1.0e-5;
    // The stepped outline's two-sixteenth-wide end remains wholly inside this corner.
    private static final double END_WIDTH = 2.0 / 16.0 + BOUNDARY_EPSILON;

    public GlazingVerticalDiagonalItem(Block block, Settings settings) { super(block, settings); }

    public static final class Placement extends ItemPlacementContext {
        private final BlockPos target;
        private final BlockPos support;
        public final Direction facing;

        private Placement(ItemPlacementContext original, BlockPos support, BlockPos target, Direction facing) {
            super(original);
            this.support = support;
            this.target = target;
            this.facing = facing;
        }

        @Override public BlockPos getBlockPos() { return target == null ? super.getBlockPos() : target; }

        @Override public boolean canPlace() {
            BlockPos pos = getBlockPos();
            return super.canPlace() && getWorld().isInBuildLimit(pos) && getWorld().getWorldBorder().contains(pos)
                    && (getPlayer() == null || (getWorld().canPlayerModifyAt(getPlayer(), pos)
                    // canPlaceOn subtracts the side to inspect the supporting block.
                    && getPlayer().canPlaceOn(support.offset(getSide()), getSide(), getStack())));
        }
    }

    @Override public ActionResult place(ItemPlacementContext context) {
        // Vanilla checks canPlace before asking getPlacementContext, which would
        // reject a clear diagonal destination when its cardinal neighbour is full.
        return super.place(getPlacementContext(context));
    }

    @Override public ItemPlacementContext getPlacementContext(ItemPlacementContext context) {
        if (context instanceof Placement || (context.getPlayer() != null && context.getPlayer().isSneaking())) {
            return context;
        }
        BlockPos clicked = context.canReplaceExisting() ? context.getBlockPos()
                : context.getBlockPos().offset(context.getSide().getOpposite());
        BlockState source = context.getWorld().getBlockState(clicked);
        if (!(source.getBlock() instanceof GlazingVerticalSlopeBlock)) return context;

        Direction side = context.getSide(), facing = source.get(GlazingVerticalSlopeBlock.FACING);
        if (side.getAxis() == Direction.Axis.Y) {
            return new Placement(context, clicked, clicked.offset(side), facing);
        }

        Vec3d hit = context.getHitPos().subtract(Vec3d.of(clicked));
        double boundary = side.getDirection() == Direction.AxisDirection.POSITIVE ? 1 : 0;
        double normal = side.getAxis() == Direction.Axis.X ? hit.x : hit.z;
        if (Math.abs(normal - boundary) > BOUNDARY_EPSILON) return context;

        // North/South panes run NE-SW; East/West panes run NW-SE.
        boolean falling = facing.getAxis() == Direction.Axis.Z;
        int dx, dz;
        if (side.getAxis() == Direction.Axis.X) {
            dx = side.getOffsetX();
            dz = falling ? -dx : dx;
        } else {
            dz = side.getOffsetZ();
            dx = falling ? -dz : dz;
        }
        double endX = dx > 0 ? 1 : 0, endZ = dz > 0 ? 1 : 0;
        if (Math.abs(hit.x - endX) > END_WIDTH || Math.abs(hit.z - endZ) > END_WIDTH) return context;
        return new Placement(context, clicked, clicked.add(dx, 0, dz), facing);
    }
}
