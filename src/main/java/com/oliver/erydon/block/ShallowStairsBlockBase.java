package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.StairsBlock;
import net.minecraft.block.Waterloggable;
import net.minecraft.block.enums.StairShape;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.BlockView;
import net.minecraft.world.WorldAccess;

import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

public abstract class ShallowStairsBlockBase extends StairsBlock implements Waterloggable {
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;

    private static final boolean SHARED_SHAPES_ENABLED =
            Boolean.parseBoolean(System.getProperty("erydon.perf.shared_stair_shapes", "true"));
    // The per-material cache is only needed by the performance comparison mode.
    private final Map<BlockState, VoxelShape> localShapes = SHARED_SHAPES_ENABLED ? null : new ConcurrentHashMap<>();

    public ShallowStairsBlockBase(BlockState baseBlockState, Settings settings) {
        super(baseBlockState, settings);
    }

    // HALF must be inert for geometry. Subclasses override if needed.
    protected boolean isTopHalf() { return false; }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        if (SHARED_SHAPES_ENABLED) return ShallowStairShapes.get(isTopHalf(), state.get(FACING), state.get(SHAPE));
        return localShapes.computeIfAbsent(state.with(HALF, getDefaultState().get(HALF)).with(WATERLOGGED, false),
                key -> ShallowStairShapes.create(isTopHalf(), key.get(FACING), key.get(SHAPE)));
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return getOutlineShape(state, world, pos, context);
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        BlockPos pos = ctx.getBlockPos();
        BlockView world = ctx.getWorld();
        // The item fixes the height of this section, regardless of where the player clicks.
        BlockState state = getDefaultState()
                .with(FACING, ctx.getHorizontalPlayerFacing())
                .with(WATERLOGGED, world.getFluidState(pos).getFluid() == Fluids.WATER);
        return state.with(SHAPE, cornerShape(state, world, pos));
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state,
                                                Direction direction,
                                                BlockState neighborState,
                                                WorldAccess world,
                                                BlockPos pos,
                                                BlockPos neighborPos) {
        if (!direction.getAxis().isHorizontal()) {
            return super.getStateForNeighborUpdate(state, direction, neighborState, world, pos, neighborPos);
        }
        if (state.get(WATERLOGGED)) {
            world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        }
        return state.with(SHAPE, cornerShape(state, world, pos));
    }

    private StairShape cornerShape(BlockState state, BlockView world, BlockPos pos) {
        Direction facing = state.get(FACING);
        BlockState front = world.getBlockState(pos.offset(facing));
        if (isMatchingStairSection(front)) {
            Direction turn = front.get(FACING);
            if (turn.getAxis() != facing.getAxis()
                    && !continuesStraight(world, pos.offset(turn.getOpposite()), facing)) {
                return turn == facing.rotateYCounterclockwise() ? StairShape.OUTER_LEFT : StairShape.OUTER_RIGHT;
            }
        }

        BlockState back = world.getBlockState(pos.offset(facing.getOpposite()));
        if (isMatchingStairSection(back)) {
            Direction turn = back.get(FACING);
            if (turn.getAxis() != facing.getAxis() && !continuesStraight(world, pos.offset(turn), facing)) {
                return turn == facing.rotateYCounterclockwise() ? StairShape.INNER_LEFT : StairShape.INNER_RIGHT;
            }
        }
        return StairShape.STRAIGHT;
    }

    private boolean continuesStraight(BlockView world, BlockPos pos, Direction facing) {
        BlockState state = world.getBlockState(pos);
        return isMatchingStairSection(state) && state.get(FACING) == facing;
    }

    private boolean isMatchingStairSection(BlockState state) {
        // Saved HALF can disagree with the fixed shallow geometry after a builder-tool flip.
        if (state.getBlock() instanceof ShallowStairsBlockBase shallow) {
            return shallow.isTopHalf() == isTopHalf();
        }
        return StairsBlock.isStairs(state) && state.get(HALF) == getDefaultState().get(HALF);
    }

    @Override
    public FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        if (mirror == BlockMirror.NONE) return state;
        // Both horizontal reflections reverse handedness, even if the facing stays the same.
        StairShape shape = switch (state.get(SHAPE)) {
            case INNER_LEFT -> StairShape.INNER_RIGHT;
            case INNER_RIGHT -> StairShape.INNER_LEFT;
            case OUTER_LEFT -> StairShape.OUTER_RIGHT;
            case OUTER_RIGHT -> StairShape.OUTER_LEFT;
            case STRAIGHT -> StairShape.STRAIGHT;
        };
        return state.with(FACING, mirror.apply(state.get(FACING))).with(SHAPE, shape);
    }
}
