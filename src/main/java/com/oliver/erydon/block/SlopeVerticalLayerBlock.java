package com.oliver.erydon.block;

import com.oliver.erydon.util.BlockStateTagHelper;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.fluid.Fluid;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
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
import net.minecraft.world.WorldAccess;
import org.jetbrains.annotations.Nullable;

/** Two complementary vertical slope wedges, independently stacked from the bottom of one cell. */
public final class SlopeVerticalLayerBlock extends Block implements StackableLayer {
    private static final int MAX_LAYERS = 8;
    public static final EnumProperty<Diagonal> DIAGONAL = EnumProperty.of("diagonal", Diagonal.class);
    public static final IntProperty FIRST_LAYERS = IntProperty.of("first_layers", 0, MAX_LAYERS);
    public static final IntProperty SECOND_LAYERS = IntProperty.of("second_layers", 0, MAX_LAYERS);
    public static final BooleanProperty WATERLOGGED = Properties.WATERLOGGED;

    private static final double EPSILON = 1.0e-6;
    private static final double WEDGE_STEP = 1.0 / 16.0;
    private static final VoxelShape[][][] SHAPES = makeShapes();

    public SlopeVerticalLayerBlock(Settings settings) {
        super(settings);
        setDefaultState(getStateManager().getDefaultState().with(DIAGONAL, Diagonal.NORTH_SOUTH)
                .with(FIRST_LAYERS, 1).with(SECOND_LAYERS, 0).with(WATERLOGGED, false));
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(DIAGONAL, FIRST_LAYERS, SECOND_LAYERS, WATERLOGGED);
    }

    public static int layersAt(BlockState state, Direction corner) {
        Diagonal diagonal = state.get(DIAGONAL);
        if (corner == diagonal.first) return state.get(FIRST_LAYERS);
        if (corner == diagonal.second()) return state.get(SECOND_LAYERS);
        return 0;
    }

    @Override
    public boolean canReplace(BlockState state, ItemPlacementContext context) {
        return placementHalf(state, context) != null;
    }

    @Override
    public @Nullable BlockState getPlacementState(ItemPlacementContext context) {
        BlockPos pos = context.getBlockPos();
        BlockState existing = context.getWorld().getBlockState(pos);
        if (existing.isOf(this)) {
            IntProperty half = placementHalf(existing, context);
            return half == null ? null : dryIfFull(existing.with(half, existing.get(half) + 1));
        }

        Direction corner = SlopeVerticalBlock.placementCorner(context);
        Diagonal diagonal = Diagonal.forCorner(corner);
        BlockState initial = heights(getDefaultState(), diagonal, corner, 1, 0)
                .with(WATERLOGGED, context.getWorld().getFluidState(pos).getFluid() == Fluids.WATER);
        BlockState copied = BlockStateTagHelper.applyBlockStateTag(initial, context.getStack());
        return copied.get(FIRST_LAYERS) == 0 && copied.get(SECOND_LAYERS) == 0 ? initial : dryIfFull(copied);
    }

    private @Nullable IntProperty placementHalf(BlockState state, ItemPlacementContext context) {
        if (!context.getStack().isOf(asItem()) || isFull(state)) return null;

        var hit = context.getHitPos();
        BlockPos pos = context.getBlockPos();
        double x = hit.x - pos.getX(), y = hit.y - pos.getY(), z = hit.z - pos.getZ();
        Diagonal diagonal = state.get(DIAGONAL);
        double plane = diagonal.distanceFromSplit(x, z);
        IntProperty half = plane <= 0 ? FIRST_LAYERS : SECOND_LAYERS;
        Direction face = context.getSide();

        if (context.canReplaceExisting() && face.getAxis().isHorizontal()) {
            double coordinate = face.getAxis() == Direction.Axis.X ? x : z;
            boolean onStep = coordinate > EPSILON && coordinate < 1 - EPSILON
                    && Math.abs(plane) <= WEDGE_STEP + EPSILON;
            if (onStep) {
                // The inward wall of the taller stack points at the lower half.
                boolean towardsFirst = diagonal.distanceFromSplit(x + face.getOffsetX(), z + face.getOffsetZ()) < plane;
                IntProperty lower = towardsFirst ? FIRST_LAYERS : SECOND_LAYERS;
                if (state.get(lower) < state.get(opposite(lower)) && y > height(state, lower) + EPSILON) half = lower;
            } else if (context.getPlayer() == null || !context.getPlayer().isSneaking()) {
                return null;
            }
        } else if (context.canReplaceExisting() && face == Direction.UP && Math.abs(plane) <= WEDGE_STEP + EPSILON) {
            // The conservative vanilla collision steps overlap the exact diagonal by one pixel.
            IntProperty other = opposite(half);
            if (state.get(other) > 0 && Math.abs(y - height(state, other)) <= EPSILON
                    && Math.abs(y - height(state, half)) > EPSILON) half = other;
        }
        return state.get(half) < MAX_LAYERS ? half : null;
    }

    private static IntProperty opposite(IntProperty half) {
        return half == FIRST_LAYERS ? SECOND_LAYERS : FIRST_LAYERS;
    }

    private static double height(BlockState state, IntProperty half) {
        return state.get(half) / (double) MAX_LAYERS;
    }

    private static boolean isFull(BlockState state) {
        return state.get(FIRST_LAYERS) == MAX_LAYERS && state.get(SECOND_LAYERS) == MAX_LAYERS;
    }

    private static BlockState dryIfFull(BlockState state) {
        return isFull(state) ? state.with(WATERLOGGED, false) : state;
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return SHAPES[state.get(DIAGONAL).ordinal()][state.get(FIRST_LAYERS)][state.get(SECOND_LAYERS)];
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return getOutlineShape(state, world, pos, context);
    }

    @Override
    public boolean hasSidedTransparency(BlockState state) {
        return !isFull(state);
    }

    @Override
    public int getOpacity(BlockState state, BlockView world, BlockPos pos) {
        // The slope's non-opaque settings are required for partial shapes. The completed stone cube blocks light.
        return isFull(state) ? world.getMaxLightLevel() : super.getOpacity(state, world, pos);
    }

    @Override
    public boolean isTransparent(BlockState state, BlockView world, BlockPos pos) {
        return !isFull(state) && super.isTransparent(state, world, pos);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return transform(state, rotation.rotate(state.get(DIAGONAL).first));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        Direction first = state.get(DIAGONAL).first;
        Direction mirrored = switch (mirror) {
            case NONE -> first;
            case LEFT_RIGHT -> first == Direction.NORTH ? Direction.WEST : Direction.SOUTH;
            case FRONT_BACK -> first == Direction.NORTH ? Direction.EAST : Direction.NORTH;
        };
        return transform(state, mirrored);
    }

    private static BlockState transform(BlockState state, Direction first) {
        return heights(state, Diagonal.forCorner(first), first, state.get(FIRST_LAYERS), state.get(SECOND_LAYERS));
    }

    private static BlockState heights(BlockState state, Diagonal diagonal, Direction corner, int selected, int opposite) {
        boolean first = corner == diagonal.first;
        return state.with(DIAGONAL, diagonal).with(FIRST_LAYERS, first ? selected : opposite)
                .with(SECOND_LAYERS, first ? opposite : selected);
    }

    @Override
    public FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) && !isFull(state) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override
    public boolean canFillWithFluid(BlockView world, BlockPos pos, BlockState state, Fluid fluid) {
        return !isFull(state) && StackableLayer.super.canFillWithFluid(world, pos, state, fluid);
    }

    @Override
    public boolean tryFillWithFluid(WorldAccess world, BlockPos pos, BlockState state, FluidState fluid) {
        return !isFull(state) && StackableLayer.super.tryFillWithFluid(world, pos, state, fluid);
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction direction, BlockState neighborState,
                                                WorldAccess world, BlockPos pos, BlockPos neighborPos) {
        if (!getFluidState(state).isEmpty()) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return super.getStateForNeighborUpdate(state, direction, neighborState, world, pos, neighborPos);
    }

    private static VoxelShape[][][] makeShapes() {
        VoxelShape[] slabs = new VoxelShape[MAX_LAYERS + 1];
        VoxelShape[][] wedges = new VoxelShape[MAX_LAYERS + 1][];
        slabs[0] = VoxelShapes.empty();
        for (int count = 1; count <= MAX_LAYERS; count++) {
            slabs[count] = count == MAX_LAYERS ? VoxelShapes.fullCube() : createCuboidShape(0, 0, 0, 16, 2 * count, 16);
            wedges[count] = SlopeVerticalBlock.wedgesAtHeight(2 * count);
        }
        VoxelShape[][][] shapes = new VoxelShape[Diagonal.values().length][MAX_LAYERS + 1][MAX_LAYERS + 1];
        for (Diagonal diagonal : Diagonal.values()) {
            for (int a = 0; a <= MAX_LAYERS; a++) for (int b = 0; b <= MAX_LAYERS; b++) {
                int shorter = Math.min(a, b), taller = Math.max(a, b);
                Direction corner = a > b ? diagonal.first : diagonal.second();
                shapes[diagonal.ordinal()][a][b] = a == b ? slabs[a]
                        : VoxelShapes.union(slabs[shorter], wedges[taller][corner.getHorizontal()]);
            }
        }
        return shapes;
    }

    public enum Diagonal implements StringIdentifiable {
        NORTH_SOUTH("north_south", Direction.NORTH),
        EAST_WEST("east_west", Direction.EAST);

        private final String id;
        private final Direction first;

        Diagonal(String id, Direction first) {
            this.id = id;
            this.first = first;
        }

        public Direction first() { return first; }
        public Direction second() { return first.getOpposite(); }

        static Diagonal forCorner(Direction corner) {
            return corner.getAxis() == Direction.Axis.Z ? NORTH_SOUTH : EAST_WEST;
        }

        double distanceFromSplit(double x, double z) {
            return this == NORTH_SOUTH ? x + z - 1 : z - x;
        }

        @Override
        public String asString() { return id; }
    }
}
