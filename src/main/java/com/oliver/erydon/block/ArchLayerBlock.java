package com.oliver.erydon.block;

import com.google.common.cache.Cache;
import com.google.common.cache.CacheBuilder;
import com.oliver.erydon.block.entity.ArchLayerBlockEntity;
import com.oliver.erydon.util.BlockStateTagHelper;
import com.oliver.erydon.util.ClusterRecalcSafety;
import net.fabricmc.fabric.api.rendering.data.v1.RenderAttachedBlockView;
import net.minecraft.block.Block;
import net.minecraft.block.BlockEntityProvider;
import net.minecraft.block.BlockState;
import net.minecraft.block.HorizontalFacingBlock;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.fluid.FluidState;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.state.StateManager;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashSet;

import static com.oliver.erydon.block.ArchRomanesqueBlock.ARRANGEMENT;
import static com.oliver.erydon.block.ArchRomanesqueBlock.REFLECTED;
import static com.oliver.erydon.block.ArchRomanesqueBlock.StyleSet;
import static com.oliver.erydon.block.ArchRomanesqueBlock.WATERLOGGED;
import static com.oliver.erydon.block.ArchRomanesqueBlock.WIDTH;
import static net.minecraft.state.property.Properties.LAYERS;

/** An independent wall-depth stack. Only edits reselect the crown and jambs. */
public final class ArchLayerBlock extends HorizontalFacingBlock
        implements StackableLayer, BlockEntityProvider, ClusterRebuildableBlock {
    private final ArchRomanesqueBlock source;
    private record ShapeKey(VoxelShape original, Direction front, int layers) {}
    private static final Cache<ShapeKey, VoxelShape> SHAPES = CacheBuilder.newBuilder()
            .maximumSize(1024).build();

    public ArchLayerBlock(Settings settings, ArchRomanesqueBlock source) {
        super(settings.nonOpaque().dynamicBounds());
        this.source = source;
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(LAYERS, 1)
                .with(WATERLOGGED, false).with(REFLECTED, false));
    }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, LAYERS, WATERLOGGED, REFLECTED);
    }

    @Override public BlockEntity createBlockEntity(BlockPos pos, BlockState state) {
        return new ArchLayerBlockEntity(pos, state);
    }

    @Override public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override public BlockState mirror(BlockState state, BlockMirror mirror) {
        return mirror == BlockMirror.NONE ? state : state.with(FACING, mirror.apply(state.get(FACING)))
                .cycle(REFLECTED);
    }

    private boolean sameStyle(BlockState other) {
        return other.getBlock() instanceof ArchLayerBlock layer && layer.source.getClass() == source.getClass();
    }

    @Override public boolean canReplace(BlockState state, ItemPlacementContext context) {
        return !StackableLayer.placeSeparately(context) && context.getSide() == state.get(FACING)
                && StackableLayer.canThickenClickedLayer(state, context);
    }

    @Override public BlockState getPlacementState(ItemPlacementContext context) {
        var world = context.getWorld();
        var pos = context.getBlockPos();
        var old = world.getBlockState(pos);
        if (old.isOf(this)) return canReplace(old, context) ? old.with(LAYERS, old.get(LAYERS) + 1) : null;

        Direction side = context.getSide();
        Direction front = side.getAxis().isHorizontal() ? side : context.getHorizontalPlayerFacing().getOpposite();
        var neighbour = world.getBlockState(pos.offset(side.getOpposite()));
        boolean inherit = sameStyle(neighbour) && neighbour.get(FACING).getAxis() != side.getAxis();
        Direction anchor = StackableLayer.singleVerticalFace(neighbour);
        if (inherit) front = neighbour.get(FACING);
        else if (anchor != null && anchor.getAxis() != side.getAxis()) front = anchor.getOpposite();
        var initial = getDefaultState().with(FACING, front).with(REFLECTED, inherit && neighbour.get(REFLECTED))
                .with(WATERLOGGED, world.getFluidState(pos).getFluid() == Fluids.WATER);
        return BlockStateTagHelper.applyBlockStateTag(initial, context.getStack());
    }

    @Override public FluidState getFluidState(BlockState state) {
        return state.get(WATERLOGGED) ? Fluids.WATER.getStill(false) : super.getFluidState(state);
    }

    @Override public BlockState getStateForNeighborUpdate(BlockState state, Direction side, BlockState neighbour,
                                                          WorldAccess world, BlockPos pos, BlockPos neighbourPos) {
        if (state.get(WATERLOGGED)) world.scheduleFluidTick(pos, Fluids.WATER, Fluids.WATER.getTickRate(world));
        return state;
    }

    @Override public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (!world.isClient && world.getBlockEntity(pos) instanceof ArchLayerBlockEntity entity && !entity.assigned()) {
            recalcCluster(world, pos);
        }
    }

    @Override public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState next, boolean moved) {
        super.onStateReplaced(state, world, pos, next, moved);
        if (world.isClient || next.isOf(this)) return;
        var visited = new HashSet<BlockPos>();
        for (Direction side : plane(state.get(FACING))) {
            BlockPos seed = pos.offset(side);
            if (visited.contains(seed) || !world.isChunkLoaded(seed)) continue;
            var other = world.getBlockState(seed);
            if (sameStyle(other) && other.get(FACING) == state.get(FACING)) {
                visited.addAll(recalcCluster(world, seed).positions());
            }
        }
    }

    private static Direction[] plane(Direction front) {
        return new Direction[]{Direction.UP, Direction.DOWN, front.rotateYClockwise(), front.rotateYCounterclockwise()};
    }

    @Override public ClusterRecalcResult recalcCluster(World world, BlockPos seed) {
        var start = ClusterRecalcSafety.getBlockState(world, seed);
        if (!sameStyle(start)) return ClusterRecalcResult.none();
        Direction front = start.get(FACING);
        Direction right = source.getClusterRightDirection(front);
        var directions = plane(front);
        var cells = new HashSet<BlockPos>();
        var visited = new HashSet<BlockPos>();
        var queue = new ArrayDeque<BlockPos>();
        queue.add(seed.toImmutable());
        int min = column(seed, right), max = min;
        while (!queue.isEmpty()) {
            BlockPos pos = queue.removeFirst();
            if (!visited.add(pos)) continue;
            if (!world.isChunkLoaded(pos)) return new ClusterRecalcResult(cells, RecalcStatus.UNLOADED_EDGE);
            var state = ClusterRecalcSafety.getBlockState(world, pos);
            if (!sameStyle(state) || state.get(FACING) != front) continue;
            if (!ClusterRecalcSafety.claim(pos) || cells.size() >= ClusterRecalcSafety.MAX_CLUSTER_BLOCKS) {
                return new ClusterRecalcResult(cells, RecalcStatus.TOO_LARGE);
            }
            cells.add(pos);
            min = Math.min(min, column(pos, right));
            max = Math.max(max, column(pos, right));
            for (Direction side : directions) queue.add(pos.offset(side));
        }
        var unsafe = ClusterRecalcSafety.unsafeResult(cells);
        if (unsafe != null) return unsafe;

        // Each complete six-column run has independent top and bottom bounds.
        var spans = new Bounds[(max - min) / 6 + 1];
        for (int i = 0; i < spans.length; i++) spans[i] = new Bounds();
        for (var pos : cells) spans[(column(pos, right) - min) / 6].include(pos.getY());
        for (var pos : cells) {
            if (!(world.getBlockEntity(pos) instanceof ArchLayerBlockEntity entity)) continue;
            int index = column(pos, right) - min;
            var bounds = spans[index / 6];
            int width = Math.min(6, max - min + 1 - index / 6 * 6);
            int x = index % 6;
            // Store in local coordinates so a structure mirror only needs to flip the state.
            if (world.getBlockState(pos).get(REFLECTED)) x = width - 1 - x;
            entity.setCell(new Cell(width, bounds.top - bounds.bottom + 1, x, bounds.top - pos.getY()));
        }
        return new ClusterRecalcResult(cells, true);
    }

    private static int column(BlockPos pos, Direction right) {
        return pos.getX() * right.getOffsetX() + pos.getZ() * right.getOffsetZ();
    }

    private static final class Bounds {
        int top = Integer.MIN_VALUE, bottom = Integer.MAX_VALUE;
        void include(int y) { top = Math.max(top, y); bottom = Math.min(bottom, y); }
    }

    public record Cell(int width, int height, int x, int row) {
        public static final Cell SINGLE = new Cell(1, 1, 0, 0);

        public boolean valid() {
            return width >= 1 && width <= 6 && height >= 1 && height <= ClusterRecalcSafety.MAX_CLUSTER_BLOCKS
                    && x >= 0 && x < width && row >= 0 && row < height;
        }
    }

    public BlockState sourceState(BlockState state, Cell cell) {
        boolean reflected = state.get(REFLECTED);
        int x = reflected ? cell.width - 1 - cell.x : cell.x;
        var arrangement = source.computeArrangement(cell.width, cell.height, x, cell.row, StyleSet.BASE);
        return source.getDefaultState().with(FACING, state.get(FACING)).with(WIDTH, cell.width)
                .with(ARRANGEMENT, arrangement).withIfExists(REFLECTED, reflected);
    }

    public BlockState sourceState(BlockState state, BlockView view, BlockPos pos) {
        if (!(view instanceof World) && !(view instanceof LoadedInteractionView)
                && view instanceof RenderAttachedBlockView attached) {
            if (attached.getBlockEntityRenderAttachment(pos) instanceof BlockState snapshot
                    && snapshot.isOf(source)) return snapshot;
        } else if (LoadedInteractionView.of(view).getBlockEntity(pos) instanceof ArchLayerBlockEntity entity) {
            return entity.sourceState(state);
        }
        return sourceState(state, Cell.SINGLE);
    }

    // The support lies at depth 0 for a positive front, 1 for a negative front.
    public static double depth(Direction front, int layers, double coordinate) {
        double anchor = front.getDirection() == Direction.AxisDirection.POSITIVE ? 0 : 1;
        return anchor + (coordinate - anchor) * (layers / 8.0);
    }

    static VoxelShape fit(VoxelShape original, Direction front, int layers) {
        if (original.isEmpty() || layers == 8) return original;
        var key = new ShapeKey(original, front, layers);
        var cached = SHAPES.getIfPresent(key);
        if (cached != null) return cached;
        var boxes = new ArrayList<double[]>();
        int axis = front.getAxis() == Direction.Axis.X ? 0 : 2;
        for (var box : original.getBoundingBoxes()) {
            double[] next = {box.minX, box.minY, box.minZ, box.maxX, box.maxY, box.maxZ};
            next[axis] = depth(front, layers, next[axis]);
            next[axis+3] = depth(front, layers, next[axis+3]);
            boxes.add(next);
        }
        var fitted = AlcoveVoxelShapes.fromBoxes(boxes, true);
        SHAPES.put(key, fitted);
        return fitted;
    }

    @Override public VoxelShape getCollisionShape(BlockState state, BlockView view, BlockPos pos, ShapeContext context) {
        var full = sourceState(state, view, pos);
        return fit(source.getCollisionShape(full, EmptyBlockView.INSTANCE, pos, context),
                state.get(FACING), state.get(LAYERS));
    }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView view, BlockPos pos, ShapeContext context) {
        var shape = getCollisionShape(state, view, pos, context);
        return shape.isEmpty() ? fit(VoxelShapes.fullCube(), state.get(FACING), state.get(LAYERS)) : shape;
    }

    // Light propagation must never request a block entity or a neighbouring chunk.
    @Override public VoxelShape getCullingShape(BlockState state, BlockView view, BlockPos pos) { return VoxelShapes.empty(); }
    @Override public int getOpacity(BlockState state, BlockView view, BlockPos pos) { return 0; }
    @Override public boolean isTransparent(BlockState state, BlockView view, BlockPos pos) { return true; }
}
