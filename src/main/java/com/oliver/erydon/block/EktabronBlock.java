package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.Waterloggable;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemStack;
import com.oliver.erydon.item.PickedBlockProperties;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.IntProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;
import net.minecraft.block.piston.PistonBehavior;
import com.oliver.erydon.util.ClusterRecalcSafety;

import java.util.Set;

/** One saved material block, with shared state-only shapes and no controller entity. */
public final class EktabronBlock extends Block implements ClusterRebuildableBlock, Waterloggable {
    public static final IntProperty PART = IntProperty.of("part", 0, EktabronLayout.PART_COUNT - 1);
    public static final EnumProperty<Section> SECTION = EnumProperty.of("section", Section.class);
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;
    private static final VoxelShape[][] SHAPES = shapes();

    public EktabronBlock(Settings settings) {
        super(settings.nonOpaque().pistonBehavior(PistonBehavior.BLOCK));
        setDefaultState(getStateManager().getDefaultState().with(PART, 0).with(SECTION, Section.SINGLE)
                .with(WATERLOGGED, false));
    }

    public enum Section implements StringIdentifiable {
        SINGLE("single", true, true), BOTTOM("bottom", true, false),
        MIDDLE("middle", false, false), TOP("top", false, true);
        private final String name;
        private final boolean bottom, top;
        Section(String name, boolean bottom, boolean top) { this.name = name; this.bottom = bottom; this.top = top; }
        @Override public String asString() { return name; }
        public boolean bottom() { return bottom; }
        public boolean top() { return top; }
        public static Section of(boolean below, boolean above) {
            return below ? (above ? MIDDLE : TOP) : (above ? BOTTOM : SINGLE);
        }
    }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(PART, SECTION, WATERLOGGED);
    }

    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        FluidState fluid = context.getWorld().getFluidState(context.getBlockPos());
        return getDefaultState().with(WATERLOGGED, fluid.isOf(Fluids.WATER));
    }

    @Override public FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (world.isClient || !(placer instanceof PlayerEntity player) || !player.isCreative() || state.get(PART) != 0) return;
        int diameter = PickedBlockProperties.ektabronDiameter(stack);
        if (diameter > 1 && diameter <= EktabronLayout.MAX_DIAMETER) {
            EktabronPlacement.Access access = EktabronPlacement.access(world, player);
            EktabronPlacement.planSeedDiameter(access, pos, this, diameter).apply(access);
        }
    }

    public static boolean matchesNeighbour(BlockState state, BlockState other, Direction direction) {
        if (!(state.getBlock() instanceof EktabronBlock) || !other.isOf(state.getBlock())) return false;
        EktabronLayout.Part p = EktabronLayout.part(state.get(PART)), q = EktabronLayout.part(other.get(PART));
        return p.diameter() == q.diameter() && q.x() == p.x() + direction.getOffsetX()
                && q.z() == p.z() + direction.getOffsetZ();
    }

    private BlockState settle(BlockState state, WorldAccess world, BlockPos pos) {
        if (EktabronPlacement.isApplying() || world.isClient()) return state;
        if (world instanceof World actual && (!actual.isChunkLoaded(pos.up()) || !actual.isChunkLoaded(pos.down()))) return state;
        boolean below = matchesNeighbour(state, world.getBlockState(pos.down()), Direction.DOWN);
        boolean above = matchesNeighbour(state, world.getBlockState(pos.up()), Direction.UP);
        return state.with(SECTION, Section.of(below, above));
    }

    @Override public BlockState getStateForNeighborUpdate(BlockState state, Direction direction, BlockState neighbour,
                                                          WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return direction.getAxis() == Direction.Axis.Y ? settle(state, world, pos) : state;
    }

    @Override public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        if (world.isClient || EktabronPlacement.isApplying()) return;
        refresh(world, pos);
        refresh(world, pos.up());
        refresh(world, pos.down());
    }

    @Override public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState replacement, boolean moved) {
        super.onStateReplaced(state, world, pos, replacement, moved);
        if (!replacement.isOf(this) && !world.isClient && !EktabronPlacement.isApplying()) {
            refresh(world, pos.up());
            refresh(world, pos.down());
        }
    }

    void refresh(World world, BlockPos pos) {
        if (world.isOutOfHeightLimit(pos) || !world.isChunkLoaded(pos)) return;
        BlockState current = world.getBlockState(pos);
        if (!current.isOf(this)) return;
        BlockState next = settle(current, world, pos);
        if (next != current) world.setBlockState(pos, next, Block.NOTIFY_LISTENERS);
    }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES[state.get(PART)][state.get(SECTION).ordinal()];
    }
    @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return getOutlineShape(state, world, pos, context);
    }
    @Override public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) { return VoxelShapes.empty(); }
    @Override public VoxelShape getRaycastShape(BlockState state, BlockView world, BlockPos pos) {
        return SHAPES[state.get(PART)][state.get(SECTION).ordinal()];
    }

    @Override public BlockState rotate(BlockState state, BlockRotation rotation) {
        EktabronLayout.Part p = EktabronLayout.part(state.get(PART));
        int x = p.x(), z = p.z();
        return state.with(PART, switch (rotation) {
            case NONE -> state.get(PART);
            case CLOCKWISE_90 -> EktabronLayout.partIndex(p.diameter(), -z, x);
            case CLOCKWISE_180 -> EktabronLayout.partIndex(p.diameter(), -x, -z);
            case COUNTERCLOCKWISE_90 -> EktabronLayout.partIndex(p.diameter(), z, -x);
        });
    }

    @Override public BlockState mirror(BlockState state, BlockMirror mirror) {
        EktabronLayout.Part p = EktabronLayout.part(state.get(PART));
        return state.with(PART, EktabronLayout.partIndex(p.diameter(),
                mirror == BlockMirror.FRONT_BACK ? -p.x() : p.x(),
                mirror == BlockMirror.LEFT_RIGHT ? -p.z() : p.z()));
    }

    @Override public ClusterRecalcResult recalcCluster(World world, BlockPos seed) {
        if (!world.isChunkLoaded(seed) || !world.getBlockState(seed).isOf(this)) return ClusterRecalcResult.none();
        BlockState selected = world.getBlockState(seed);
        EktabronLayout.Part part = EktabronLayout.part(selected.get(PART));
        var access = EktabronPlacement.access(world, null);
        var discovered = EktabronPlacement.members(access, seed);
        Set<BlockPos> positions = discovered.positions();
        if (discovered.status() == EktabronPlacement.Status.UNLOADED) return new ClusterRecalcResult(positions, RecalcStatus.UNLOADED_EDGE);
        var unsafe = ClusterRecalcSafety.unsafeResult(positions);
        if (unsafe != null) return unsafe;
        var plan = EktabronPlacement.planResize(access, seed, part.diameter());
        if (plan.status() == EktabronPlacement.Status.UNLOADED) return new ClusterRecalcResult(positions, RecalcStatus.UNLOADED_EDGE);
        var outcome = plan.apply(access);
        return new ClusterRecalcResult(positions, outcome.success() ? RecalcStatus.RECALCULATED : RecalcStatus.NONE);
    }

    private static VoxelShape[][] shapes() {
        VoxelShape[][] result = new VoxelShape[EktabronLayout.PART_COUNT][Section.values().length];
        for (int index = 0; index < result.length; index++) {
            EktabronLayout.Part p = EktabronLayout.part(index);
            double radius = p.diameter() / 2.0;
            for (Section section : Section.values()) {
                double bottom = section.bottom() ? .125 : 0, top = section.top() ? .875 : 1;
                VoxelShape shape = disk(p, Math.max(.01, radius - 1.0 / 16), bottom, top);
                if (section.bottom()) shape = VoxelShapes.union(shape, disk(p, radius, 0, .125));
                if (section.top()) shape = VoxelShapes.union(shape, disk(p, radius, .875, 1));
                result[index][section.ordinal()] = shape.simplify();
            }
        }
        return result;
    }

    /** At most sixteen cached strips per radial tier; individual grooves have no hitboxes. */
    private static VoxelShape disk(EktabronLayout.Part p, double radius, double minY, double maxY) {
        VoxelShape result = VoxelShapes.empty();
        for (int strip = 0; strip < 16; strip++) {
            double x0 = strip / 16.0, x1 = (strip + 1) / 16.0;
            double nearest = Math.max(0, Math.max(p.x() + x0 - .5, .5 - p.x() - x1));
            if (nearest >= radius) continue;
            double half = Math.sqrt(radius * radius - nearest * nearest);
            double z0 = Math.max(0, .5 - p.z() - half), z1 = Math.min(1, .5 - p.z() + half);
            if (z0 < z1) result = VoxelShapes.union(result, VoxelShapes.cuboid(x0, minY, z0, x1, maxY, z1));
        }
        return result;
    }
}
