package com.oliver.erydon.block;

import com.oliver.erydon.state.ClusterManualLockState;
import com.oliver.erydon.util.ClusterRecalcSafety;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.WallBlock;
import net.minecraft.block.enums.WallShape;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.text.Text;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.random.Random;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.WorldAccess;

import java.lang.ref.WeakReference;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class DiagonalWallBlock extends WallBlock implements ClusterRebuildableBlock {
    public static final BooleanProperty NORTH_EAST = BooleanProperty.of("north_east");
    public static final BooleanProperty SOUTH_EAST = BooleanProperty.of("south_east");
    public static final BooleanProperty SOUTH_WEST = BooleanProperty.of("south_west");
    public static final BooleanProperty NORTH_WEST = BooleanProperty.of("north_west");

    // Keep the original persisted key so existing test worlds retain their selected spacing.
    private static final String PIER_SPACING_SCOPE =
            ClusterManualLockState.GEORGIAN_WALL_SCOPE + "_corner_spacing";
    private static final VoxelShape PIER_SHAPE =
            Block.createCuboidShape(2.13133D, 0.0D, 2.13133D, 13.86867D, 16.0D, 13.86867D);
    private static final VoxelShape NORTH_PIER_STUB_SHAPE =
            Block.createCuboidShape(4.75D, 0.0D, 0.0D, 11.25D, 16.0D, 4.2D);
    private static final VoxelShape EAST_PIER_STUB_SHAPE =
            Block.createCuboidShape(11.8D, 0.0D, 4.75D, 16.0D, 16.0D, 11.25D);
    private static final VoxelShape SOUTH_PIER_STUB_SHAPE =
            Block.createCuboidShape(4.75D, 0.0D, 11.8D, 11.25D, 16.0D, 16.0D);
    private static final VoxelShape WEST_PIER_STUB_SHAPE =
            Block.createCuboidShape(0.0D, 0.0D, 4.75D, 4.2D, 16.0D, 11.25D);
    private static final VoxelShape POST_SHAPE = Block.createCuboidShape(4.0D, 0.0D, 4.0D, 12.0D, 16.0D, 12.0D);
    private static final VoxelShape NORTH_LOW_SHAPE = Block.createCuboidShape(5.0D, 0.0D, 0.0D, 11.0D, 14.0D, 8.0D);
    private static final VoxelShape EAST_LOW_SHAPE = Block.createCuboidShape(8.0D, 0.0D, 5.0D, 16.0D, 14.0D, 11.0D);
    private static final VoxelShape SOUTH_LOW_SHAPE = Block.createCuboidShape(5.0D, 0.0D, 8.0D, 11.0D, 14.0D, 16.0D);
    private static final VoxelShape WEST_LOW_SHAPE = Block.createCuboidShape(0.0D, 0.0D, 5.0D, 8.0D, 14.0D, 11.0D);
    private static final VoxelShape NORTH_EAST_SHAPE = createNorthEastShape(14.0D);
    private static final VoxelShape SOUTH_EAST_SHAPE = createSouthEastShape(14.0D);
    private static final VoxelShape SOUTH_WEST_SHAPE = createSouthWestShape(14.0D);
    private static final VoxelShape NORTH_WEST_SHAPE = createNorthWestShape(14.0D);
    private static final VoxelShape[] SHAPE_CACHE = new VoxelShape[2 * 3 * 3 * 3 * 3 * 2 * 2 * 2 * 2];

    // A placement queues ticks at several positions on the same run. Remember
    // only the last successful component on this server thread (at most 512
    // positions) and discard it on any intervening block edit.
    private record ScheduledRun(WeakReference<ServerWorld> world, int tick,
                                GeorgianWallPierSpacing spacing, Set<BlockPos> positions) {}
    private static final ThreadLocal<ScheduledRun> LAST_RUN = new ThreadLocal<>();

    public DiagonalWallBlock(Settings settings) {
        // Incline geometry is derived from the live stair/slab support, so the
        // vanilla per-state shape cache must not replace it with a flat shape.
        super(settings.dynamicBounds());
        setDefaultState(getDefaultState()
                .with(NORTH_EAST, false)
                .with(SOUTH_EAST, false)
                .with(SOUTH_WEST, false)
                .with(NORTH_WEST, false));
    }

    // Editor transforms are state-only: never resolve neighbours or rebuild shapes here.
    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        BlockState rotated = super.rotate(state, rotation);
        return switch (rotation) {
            case NONE -> rotated;
            case CLOCKWISE_90 -> rotated
                    .with(NORTH_EAST, state.get(NORTH_WEST))
                    .with(SOUTH_EAST, state.get(NORTH_EAST))
                    .with(SOUTH_WEST, state.get(SOUTH_EAST))
                    .with(NORTH_WEST, state.get(SOUTH_WEST));
            case CLOCKWISE_180 -> rotated
                    .with(NORTH_EAST, state.get(SOUTH_WEST))
                    .with(SOUTH_EAST, state.get(NORTH_WEST))
                    .with(SOUTH_WEST, state.get(NORTH_EAST))
                    .with(NORTH_WEST, state.get(SOUTH_EAST));
            case COUNTERCLOCKWISE_90 -> rotated
                    .with(NORTH_EAST, state.get(SOUTH_EAST))
                    .with(SOUTH_EAST, state.get(SOUTH_WEST))
                    .with(SOUTH_WEST, state.get(NORTH_WEST))
                    .with(NORTH_WEST, state.get(NORTH_EAST));
        };
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        BlockState mirrored = super.mirror(state, mirror);
        return switch (mirror) {
            case NONE -> mirrored;
            case LEFT_RIGHT -> mirrored
                    .with(NORTH_EAST, state.get(SOUTH_EAST))
                    .with(SOUTH_EAST, state.get(NORTH_EAST))
                    .with(SOUTH_WEST, state.get(NORTH_WEST))
                    .with(NORTH_WEST, state.get(SOUTH_WEST));
            case FRONT_BACK -> mirrored
                    .with(NORTH_EAST, state.get(NORTH_WEST))
                    .with(SOUTH_EAST, state.get(SOUTH_WEST))
                    .with(SOUTH_WEST, state.get(SOUTH_EAST))
                    .with(NORTH_WEST, state.get(NORTH_EAST));
        };
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext context) {
        BlockState state = super.getPlacementState(context);
        if (state == null) {
            return null;
        }
        GeorgianWallPierSpacing spacing = inheritedPierSpacing(context.getWorld(), context.getBlockPos());
        return withDiagonalProperties(state, context.getWorld(), context.getBlockPos(), spacing);
    }

    @Override
    public BlockState getStateForNeighborUpdate(BlockState state, Direction direction, BlockState neighborState,
                                                WorldAccess world, BlockPos pos, BlockPos neighborPos) {
        boolean preserveStartingPier = (isStartingPierMarker(state) || isIsolatedPierSection(state))
                && !isSlopeRunSection(world, pos, state);
        BlockState updated = super.getStateForNeighborUpdate(state, direction, neighborState, world, pos, neighborPos);
        if (world instanceof ServerWorld serverWorld && !ClusterRecalcSafety.isActive()) {
            serverWorld.scheduleBlockTick(pos, this, 1);
        }
        return withDiagonalProperties(updated, world, pos, pierSpacing(world, pos), preserveStartingPier);
    }

    @Override
    public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        super.onBlockAdded(state, world, pos, oldState, notify);
        if (!oldState.isOf(this)) {
            refreshSlopeNeighbours(world, pos);
        }
        if (world.isClient || oldState.isOf(this)) {
            return;
        }
        setPierSpacing(world, pos, inheritedPierSpacing(world, pos));
        updateDiagonalNeighbors(world, pos);
        scheduleWallRebuild(world, pos);
        scheduleNearbyWallRebuilds(world, pos, false);
    }

    @Override
    public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
        super.onStateReplaced(state, world, pos, newState, moved);
        if (!state.isOf(newState.getBlock())) {
            refreshSlopeNeighbours(world, pos);
        }
        if (!world.isClient && !state.isOf(newState.getBlock())) {
            if (!(newState.getBlock() instanceof DiagonalWallBlock)) {
                clearPierSpacing(world, pos);
            }
            updateDiagonalNeighbors(world, pos);
            scheduleNearbyWallRebuilds(world, pos, true);
        }
    }

    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos,
                              PlayerEntity player, Hand hand, BlockHitResult hit) {
        if (player.getStackInHand(hand).isOf(Items.DEBUG_STICK)) {
            return ActionResult.PASS;
        }
        if (hand != Hand.MAIN_HAND
                || player.isSneaking()
                || hit.getSide().getAxis() == Direction.Axis.Y) {
            return ActionResult.PASS;
        }
        if (world.isClient) {
            return ActionResult.SUCCESS;
        }
        if (!(world instanceof ServerWorld serverWorld)) {
            return ActionResult.PASS;
        }

        GeorgianWallPierSpacing next = pierSpacing(world, pos).next();
        LAST_RUN.remove();
        ClusterRecalcResult result = ClusterRecalcSafety.run(
                serverWorld,
                () -> rebuildComponent(world, pos, next, false)
        );
        if (result.recalculated()) {
            player.sendMessage(Text.translatable(
                    "message.erydon.georgian_wall.pier_spacing",
                    Text.translatable(next.translationKey())), true);
        } else {
            player.sendMessage(Text.translatable(
                    "message.erydon.georgian_wall.pier_spacing.failed"), true);
        }
        return ActionResult.CONSUME;
    }

    @Override
    public void scheduledTick(BlockState state, ServerWorld world, BlockPos pos, Random random) {
        rebuildScheduledRun(world, pos);
    }

    static boolean rebuildScheduledRun(ServerWorld world, BlockPos pos) {
        int tick = world.getServer().getTicks();
        GeorgianWallPierSpacing spacing = pierSpacing(world, pos);
        ScheduledRun previous = LAST_RUN.get();
        if (previous != null && previous.tick == tick && previous.world.get() == world
                && previous.spacing == spacing && previous.positions.contains(pos)) return false;
        LAST_RUN.remove();
        var result = ClusterRecalcSafety.run(world, () -> rebuildComponent(world, pos.toImmutable(), spacing, false));
        if (result.recalculated()) {
            LAST_RUN.set(new ScheduledRun(new WeakReference<>(world), tick, spacing, result.positions()));
        }
        return result.recalculated();
    }

    /** Preserve the previous occlusion used by face culling and lighting. */
    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return interactionShape(state, world, pos, true);
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return interactionShape(state, world, pos, false);
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        return interactionShape(state, world, pos, false);
    }

    @Override
    public VoxelShape getRaycastShape(BlockState state, BlockView world, BlockPos pos) {
        return interactionShape(state, world, pos, false);
    }

    @Override
    public ClusterRecalcResult recalcCluster(World world, BlockPos seed) {
        LAST_RUN.remove();
        return rebuildComponent(world, seed, pierSpacing(world, seed), true);
    }

    private static ClusterRecalcResult rebuildComponent(World world, BlockPos seed,
                                                        GeorgianWallPierSpacing spacing, boolean repairCardinals) {
        if (!(world.getBlockState(seed).getBlock() instanceof DiagonalWallBlock)) {
            return ClusterRecalcResult.none();
        }

        Set<BlockPos> component = collectConnectedComponent(world, seed);
        if (component.isEmpty()) {
            return ClusterRecalcResult.none();
        }
        ClusterRecalcResult unsafe = ClusterRecalcSafety.unsafeResult(component);
        if (unsafe != null) {
            return unsafe;
        }

        setPierSpacing(world, component, spacing);
        // Connectivity depends on the walls and supports present, not on
        // temporary pier markers. Plan all the markers before notifying the
        // world so a settled pier isn't removed and put back on every edit.
        Map<BlockPos, BlockState> planned = new HashMap<>();
        for (BlockPos pos : component) {
            BlockState state = world.getBlockState(pos);
            if (state.getBlock() instanceof DiagonalWallBlock block) {
                BlockState sides = repairCardinals ? block.rebuildCardinalSides(state, world, pos) : state;
                planned.put(pos, block.withDiagonalProperties(sides, world, pos, spacing, isStartingPierMarker(state)));
            }
        }

        Set<BlockPos> selected = planPeriodicPiers(world, planned, spacing);
        // Even listener-only writes run vanilla neighbour shape updates.
        // Remove old markers first or they can clear an adjacent new pier.
        for (BlockPos pos : component) {
            if (!selected.contains(pos)) applyWallState(world, pos, planned.get(pos));
        }
        for (BlockPos pos : selected) applyWallState(world, pos, planned.get(pos));
        return new ClusterRecalcResult(component, true);
    }

    private static void applyWallState(World world, BlockPos pos, BlockState updated) {
        BlockState state = world.getBlockState(pos);
        if (updated != null && state.isOf(updated.getBlock()) && updated != state) {
            world.setBlockState(pos, updated, ClusterRecalcSafety.updateFlags(Block.NOTIFY_ALL));
        }
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        super.appendProperties(builder);
        builder.add(NORTH_EAST, SOUTH_EAST, SOUTH_WEST, NORTH_WEST);
    }

    private BlockState withDiagonalProperties(BlockState state, WorldAccess world, BlockPos pos,
                                              GeorgianWallPierSpacing spacing) {
        return withDiagonalProperties(state, world, pos, spacing, false);
    }

    private BlockState withDiagonalProperties(BlockState state, WorldAccess world, BlockPos pos,
                                              GeorgianWallPierSpacing spacing,
                                              boolean preserveStartingPier) {
        int rails = GeorgianWallJunction.railConnections(world, pos);
        var mode = GeorgianWallSlopeResolver.resolve(world, state, pos, rails);
        boolean slope = mode.isSlope();
        int oblique = slope ? 0 : GeorgianWallOblique.placementMask(world, pos, rails);
        boolean isolated = !slope && rails == 0 && oblique == 0;
        boolean terminal = !slope && Integer.bitCount(rails) == 1 && oblique == 0;
        BlockState connected = state;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            var side = cardinalProperty(direction);
            if ((rails & GeorgianWallJunction.bit(direction)) != 0) {
                if (connected.get(side) == WallShape.NONE) connected = connected.with(side, WallShape.LOW);
            } else if (!isolated && !(terminal && (rails & GeorgianWallJunction.bit(direction.getOpposite())) != 0)) {
                connected = connected.with(side, WallShape.NONE);
            } else if (connected.get(side) == WallShape.NONE) {
                // Removing a rail can uncover a masonry termination that was
                // hidden by the former route. Reapply only that vanilla rule.
                BlockPos neighbour = pos.offset(direction);
                BlockState target = world.getBlockState(neighbour);
                if (!target.isAir()) {
                    BlockState vanilla = super.getStateForNeighborUpdate(state, direction, target, world, pos, neighbour);
                    connected = connected.with(side, normalizedShape(vanilla.get(side)));
                }
            }
        }
        for (Direction direction : Direction.Type.HORIZONTAL) {
            boolean realRail = (rails & GeorgianWallJunction.diagonalBit(direction)) != 0;
            boolean acceptsMasonry = isolated
                    || terminal && (rails & GeorgianWallJunction.diagonalBit(direction.getOpposite())) != 0;
            boolean connects = realRail || acceptsMasonry
                    && connectsDiagonal(connected, world, pos, direction, direction.rotateYClockwise());
            connected = connected.with(diagonalProperty(direction), connects);
        }
        if (oblique != 0) {
            // A pair of oblique arms shares a single post. A bend can use the
            // existing isolated-pier or tall-cardinal marker, with no new states.
            BlockState flat = normalizeCardinalShapes(connected);
            if (spacing.piersEnabled() && (rails != 0 || GeorgianWallOblique.turns(oblique))) {
                if (cardinalMask(flat) != 0) return markFirstCardinalTall(flat.with(UP, false));
                if (!hasAnyDiagonal(flat)) return flat.with(UP, false);
            }
            return flat.with(UP, true);
        }
        return withPierState(connected, world, pos, spacing, preserveStartingPier, mode, rails);
    }

    private static BooleanProperty diagonalProperty(Direction direction) {
        return switch (direction) {
            case NORTH -> NORTH_EAST;
            case EAST -> SOUTH_EAST;
            case SOUTH -> SOUTH_WEST;
            case WEST -> NORTH_WEST;
            default -> throw new IllegalArgumentException("Expected a horizontal wall side");
        };
    }

    private boolean connectsDiagonal(BlockState state, BlockView world, BlockPos pos, Direction first, Direction second) {
        if (!cardinalPriorityAllowsDiagonal(cardinalShape(state, first), cardinalShape(state, second))) {
            return false;
        }
        BlockPos diagonalPos = pos.offset(first).offset(second);
        BlockState diagonalState = world.getBlockState(diagonalPos);
        // Georgian neighbours were routed separately, including turns through
        // a landing on the level above or below.
        return !(diagonalState.getBlock() instanceof DiagonalWallBlock)
                && isFullDiagonalCorner(diagonalState, world, diagonalPos, first, second);
    }

    static boolean cardinalPriorityAllowsDiagonal(WallShape first, WallShape second) {
        return GeorgianWallConnectionPolicy.allowsDiagonal(
                first != WallShape.NONE,
                second != WallShape.NONE);
    }

    private static boolean isFullDiagonalCorner(BlockState state, BlockView world, BlockPos pos,
                                                Direction first, Direction second) {
        return state.isSideSolidFullSquare(world, pos, first.getOpposite())
                && state.isSideSolidFullSquare(world, pos, second.getOpposite());
    }

    private static WallShape cardinalShape(BlockState state, Direction direction) {
        return state.get(cardinalProperty(direction));
    }

    private static EnumProperty<WallShape> cardinalProperty(Direction direction) {
        return switch (direction) {
            case NORTH -> NORTH_SHAPE;
            case EAST -> EAST_SHAPE;
            case SOUTH -> SOUTH_SHAPE;
            case WEST -> WEST_SHAPE;
            default -> throw new IllegalArgumentException("Expected a horizontal wall side");
        };
    }

    private static void updateDiagonalNeighbors(World world, BlockPos pos) {
        int x = pos.getX();
        int y = pos.getY();
        int z = pos.getZ();
        BlockPos.Mutable neighborPos = new BlockPos.Mutable();

        neighborPos.set(x + 1, y, z - 1);
        updateDiagonalNeighbor(world, neighborPos);
        neighborPos.set(x + 1, y, z + 1);
        updateDiagonalNeighbor(world, neighborPos);
        neighborPos.set(x - 1, y, z + 1);
        updateDiagonalNeighbor(world, neighborPos);
        neighborPos.set(x - 1, y, z - 1);
        updateDiagonalNeighbor(world, neighborPos);
    }

    public static void refreshAroundChangedBlock(World world, BlockPos pos) {
        if (world.isClient) return;
        LAST_RUN.remove();
        if (!ClusterRecalcSafety.isActive()) updateDiagonalNeighbors(world, pos);
    }

    private static void updateDiagonalNeighbor(World world, BlockPos pos) {
        // This hook runs four times for every block edit, including worlds
        // without Georgian walls. Avoid even opening the spacing data there.
        BlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof DiagonalWallBlock block) {
            block.refreshWallAt(world, pos, state);
            scheduleWallRebuild(world, pos);
        }
    }

    private static boolean refreshWallAt(World world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        return state.getBlock() instanceof DiagonalWallBlock block && block.refreshWallAt(world, pos, state);
    }

    private boolean refreshWallAt(World world, BlockPos pos, BlockState state) {
        BlockState updated = withDiagonalProperties(state, world, pos, pierSpacing(world, pos), isStartingPierMarker(state));
        if (updated == state) return false;
        world.setBlockState(pos.toImmutable(), updated, ClusterRecalcSafety.updateFlags(Block.NOTIFY_ALL));
        return true;
    }

    private BlockState rebuildCardinalSides(BlockState saved, World world, BlockPos pos) {
        // Replay vanilla's connection rules for structures and old saves whose
        // side properties missed a neighbour update. Keep our pier markers and
        // the stored water state independent of vanilla's post-height choice.
        BlockState sides = saved;
        for (Direction direction : Direction.Type.HORIZONTAL) {
            BlockPos neighbourPos = pos.offset(direction);
            BlockState vanilla = super.getStateForNeighborUpdate(
                    sides, direction, world.getBlockState(neighbourPos), world, pos, neighbourPos);
            EnumProperty<WallShape> property = cardinalProperty(direction);
            boolean connected = vanilla.get(property) != WallShape.NONE;
            if (connected != (sides.get(property) != WallShape.NONE)) {
                sides = sides.with(property, connected ? WallShape.LOW : WallShape.NONE);
            }
        }
        return sides;
    }

    private static Set<BlockPos> collectConnectedComponent(BlockView world, BlockPos seed) {
        Set<BlockPos> component = new LinkedHashSet<>();
        if (!(ClusterRecalcSafety.getBlockState(world, seed).getBlock() instanceof DiagonalWallBlock)) {
            return component;
        }

        ArrayDeque<BlockPos> queue = new ArrayDeque<>();
        if (!ClusterRecalcSafety.claim(seed)) {
            return component;
        }
        component.add(seed);
        queue.add(seed);

        while (!queue.isEmpty()) {
            BlockPos pos = queue.removeFirst();
            for (BlockPos neighbor : connectedNeighbours(world, pos)) {
                if (component.contains(neighbor)
                        || !(ClusterRecalcSafety.getBlockState(world, neighbor).getBlock() instanceof DiagonalWallBlock)) {
                    continue;
                }
                if (!ClusterRecalcSafety.claim(neighbor)) {
                    return component;
                }
                component.add(neighbor);
                queue.add(neighbor);
            }
        }

        return component;
    }

    private static List<BlockPos> planarNeighbours(BlockPos pos) {
        return List.of(
                pos.north(),
                pos.east(),
                pos.south(),
                pos.west(),
                pos.north().east(),
                pos.east().south(),
                pos.south().west(),
                pos.west().north()
        );
    }

    private static Set<BlockPos> connectedNeighbours(BlockView world, BlockPos pos) {
        Set<BlockPos> neighbours = new LinkedHashSet<>(planarNeighbours(pos));
        GeorgianWallOblique.addNeighbours(world, pos, neighbours);
        GeorgianWallSlopeResolver.addVerticalNeighbours(world, pos, neighbours);
        return neighbours;
    }

    private static VoxelShape cachedShape(BlockState state) {
        int index = shapeIndex(state);
        VoxelShape shape = SHAPE_CACHE[index];
        if (shape != null) {
            return shape;
        }

        synchronized (SHAPE_CACHE) {
            shape = SHAPE_CACHE[index];
            if (shape == null) {
                shape = createShape(state);
                SHAPE_CACHE[index] = shape;
            }
            return shape;
        }
    }

    private static int shapeIndex(BlockState state) {
        int index = state.get(UP) ? 1 : 0;
        index = index * 3 + wallShapeIndex(state.get(NORTH_SHAPE));
        index = index * 3 + wallShapeIndex(state.get(EAST_SHAPE));
        index = index * 3 + wallShapeIndex(state.get(SOUTH_SHAPE));
        index = index * 3 + wallShapeIndex(state.get(WEST_SHAPE));
        index = index * 2 + (state.get(NORTH_EAST) ? 1 : 0);
        index = index * 2 + (state.get(SOUTH_EAST) ? 1 : 0);
        index = index * 2 + (state.get(SOUTH_WEST) ? 1 : 0);
        index = index * 2 + (state.get(NORTH_WEST) ? 1 : 0);
        return index;
    }

    private static int wallShapeIndex(WallShape shape) {
        return switch (shape) {
            case NONE -> 0;
            case LOW -> 1;
            case TALL -> 2;
        };
    }

    private static VoxelShape interactionShape(BlockState state, BlockView world, BlockPos pos, boolean culling) {
        GeorgianWallSlopeResolver.Mode mode = GeorgianWallSlopeResolver.resolve(world, state, pos);
        if (mode.isSlope()) {
            int arms = GeorgianWallJunction.levelArms(world, pos, state, mode);
            boolean pier = arms != 0 && GeorgianWallJunction.hasPier(state, mode);
            VoxelShape shape = GeorgianWallInteractionShapes.shapeFor(mode, arms, pier,
                    pier ? GeorgianWallPierFooting.at(world, pos, mode) : GeorgianWallPierFooting.FLAT);
            return culling ? shape : GeorgianWallFlatShapes.withObliqueLanding(shape,
                    GeorgianWallOblique.visibleMask(world, pos, state));
        }
        if (culling) return cachedShape(state);
        int cardinal = cardinalMask(state), diagonal = diagonalMask(state);
        int candidates = GeorgianWallOblique.candidates(cardinal, diagonal, state.get(UP));
        return GeorgianWallFlatShapes.get(isPierSection(state), showsPost(state), cardinal, diagonal,
                GeorgianWallOblique.mask(world, pos, candidates));
    }

    private static VoxelShape createShape(BlockState state) {
        VoxelShape shape = VoxelShapes.empty();
        boolean pierSection = isPierSection(state);
        if (pierSection) {
            shape = VoxelShapes.union(shape, PIER_SHAPE);
        }
        if (showsPost(state)) {
            shape = VoxelShapes.union(shape, POST_SHAPE);
        }
        if (pierSection) {
            shape = addPierStubs(shape, cardinalMask(state));
        } else {
            shape = addCardinal(shape, state.get(NORTH_SHAPE), NORTH_LOW_SHAPE);
            shape = addCardinal(shape, state.get(EAST_SHAPE), EAST_LOW_SHAPE);
            shape = addCardinal(shape, state.get(SOUTH_SHAPE), SOUTH_LOW_SHAPE);
            shape = addCardinal(shape, state.get(WEST_SHAPE), WEST_LOW_SHAPE);
        }
        return addDiagonal(shape, state);
    }

    static VoxelShape jointPierShape(int arms) {
        // Flat multipart components are indexed clockwise from north; junction arms start at south.
        int cardinals = ((arms & 3) << 2) | ((arms >> 2) & 3);
        return GeorgianWallFlatShapes.get(true, false, cardinals, 0);
    }

    private static VoxelShape addPierStubs(VoxelShape shape, int cardinals) {
        if ((cardinals & 1) != 0) {
            shape = VoxelShapes.union(shape, NORTH_PIER_STUB_SHAPE);
        }
        if ((cardinals & 2) != 0) {
            shape = VoxelShapes.union(shape, EAST_PIER_STUB_SHAPE);
        }
        if ((cardinals & 4) != 0) {
            shape = VoxelShapes.union(shape, SOUTH_PIER_STUB_SHAPE);
        }
        if ((cardinals & 8) != 0) {
            shape = VoxelShapes.union(shape, WEST_PIER_STUB_SHAPE);
        }
        return shape;
    }

    private static VoxelShape addCardinal(VoxelShape shape, WallShape wallShape, VoxelShape sideShape) {
        if (wallShape == WallShape.NONE) {
            return shape;
        }
        return VoxelShapes.union(shape, sideShape);
    }

    private static VoxelShape addDiagonal(VoxelShape shape, BlockState state) {
        if (state.get(NORTH_EAST)) {
            shape = VoxelShapes.union(shape, NORTH_EAST_SHAPE);
        }
        if (state.get(SOUTH_EAST)) {
            shape = VoxelShapes.union(shape, SOUTH_EAST_SHAPE);
        }
        if (state.get(SOUTH_WEST)) {
            shape = VoxelShapes.union(shape, SOUTH_WEST_SHAPE);
        }
        if (state.get(NORTH_WEST)) {
            shape = VoxelShapes.union(shape, NORTH_WEST_SHAPE);
        }
        return shape;
    }

    private static BlockState withPierState(BlockState state,
                                            BlockView world,
                                            BlockPos pos,
                                            GeorgianWallPierSpacing spacing,
                                            boolean preserveStartingPier, GeorgianWallSlopeResolver.Mode mode, int rails) {
        BlockState normalized = normalizeCardinalShapes(state);
        int cardinals = cardinalMask(normalized);
        boolean hasDiagonal = hasAnyDiagonal(normalized);
        if (mode.isSlope()) {
            boolean pier = spacing.piersEnabled() && GeorgianWallJunction.levelArms(rails, mode, true) != 0;
            return normalized.with(UP, !pier);
        }
        if (GeorgianWallSlopeResolver.isPierFreeShallowStairEndpoint(world, normalized, pos)) {
            return normalized.with(UP, true);
        }

        if (hasConnectionTurn(normalized)) {
            if (!spacing.piersEnabled()) {
                return normalized.with(UP, true);
            }
            return markFirstCardinalTall(normalized.with(UP, false));
        }
        if (spacing.piersEnabled() && cardinals != 0 && (preserveStartingPier || isStartingPierMarker(state))
                && !GeorgianWallJunction.besideSlopeJoint(world, pos, rails)) {
            return markFirstCardinalTall(normalized.with(UP, true));
        }

        if (isExactStraightWithoutDiagonals(normalized)) {
            return normalized.with(UP, false);
        }

        boolean northEast = normalized.get(NORTH_EAST);
        boolean southEast = normalized.get(SOUTH_EAST);
        boolean southWest = normalized.get(SOUTH_WEST);
        boolean northWest = normalized.get(NORTH_WEST);
        if (!hasDiagonal) {
            if (cardinals == 0) {
                return normalized.with(UP, !spacing.piersEnabled());
            }
            return normalized;
        }

        boolean straightDiagonalOnly = cardinals == 0
                && ((northEast && southWest && !southEast && !northWest)
                || (northWest && southEast && !northEast && !southWest));
        return normalized.with(UP, !straightDiagonalOnly);
    }

    private static BlockState normalizeCardinalShapes(BlockState state) {
        return state
                .with(NORTH_SHAPE, normalizedShape(state.get(NORTH_SHAPE)))
                .with(EAST_SHAPE, normalizedShape(state.get(EAST_SHAPE)))
                .with(SOUTH_SHAPE, normalizedShape(state.get(SOUTH_SHAPE)))
                .with(WEST_SHAPE, normalizedShape(state.get(WEST_SHAPE)));
    }

    private static WallShape normalizedShape(WallShape shape) {
        return shape == WallShape.NONE ? WallShape.NONE : WallShape.LOW;
    }

    private static BlockState markFirstCardinalTall(BlockState state) {
        if (state.get(NORTH_SHAPE) != WallShape.NONE) {
            return state.with(NORTH_SHAPE, WallShape.TALL);
        }
        if (state.get(EAST_SHAPE) != WallShape.NONE) {
            return state.with(EAST_SHAPE, WallShape.TALL);
        }
        if (state.get(SOUTH_SHAPE) != WallShape.NONE) {
            return state.with(SOUTH_SHAPE, WallShape.TALL);
        }
        if (state.get(WEST_SHAPE) != WallShape.NONE) {
            return state.with(WEST_SHAPE, WallShape.TALL);
        }
        return state;
    }

    private static BlockState withPeriodicPierMarker(BlockState state, boolean selected) {
        BlockState normalized = normalizeCardinalShapes(state);
        if (straightAxis(normalized) == null) {
            return normalized;
        }
        if (!selected) {
            return normalized.with(UP, Integer.bitCount(cardinalMask(normalized)) == 1);
        }
        return markConnectedCardinalsTall(normalized.with(UP, false));
    }

    private static BlockState markConnectedCardinalsTall(BlockState state) {
        BlockState marked = state;
        if (marked.get(NORTH_SHAPE) != WallShape.NONE) {
            marked = marked.with(NORTH_SHAPE, WallShape.TALL);
        }
        if (marked.get(EAST_SHAPE) != WallShape.NONE) {
            marked = marked.with(EAST_SHAPE, WallShape.TALL);
        }
        if (marked.get(SOUTH_SHAPE) != WallShape.NONE) {
            marked = marked.with(SOUTH_SHAPE, WallShape.TALL);
        }
        if (marked.get(WEST_SHAPE) != WallShape.NONE) {
            marked = marked.with(WEST_SHAPE, WallShape.TALL);
        }
        return marked;
    }

    public static boolean isPierSection(BlockState state) {
        return hasTallCardinal(state)
                || isDiagonalOnlyPierSection(state)
                || isIsolatedPierSection(state);
    }

    public static List<Direction> pierStubDirections(BlockState state) {
        if (!isPierSection(state)) {
            return List.of();
        }
        List<Direction> directions = new ArrayList<>(4);
        for (Direction direction : Direction.Type.HORIZONTAL) {
            if (cardinalShape(state, direction) != WallShape.NONE) {
                directions.add(direction);
            }
        }
        return List.copyOf(directions);
    }

    private static boolean isDiagonalOnlyPierSection(BlockState state) {
        if (state.get(UP) || cardinalMask(state) != 0) {
            return false;
        }
        boolean northEast = state.get(NORTH_EAST);
        boolean southEast = state.get(SOUTH_EAST);
        boolean southWest = state.get(SOUTH_WEST);
        boolean northWest = state.get(NORTH_WEST);
        return (northEast && southEast)
                || (southEast && southWest)
                || (southWest && northWest)
                || (northWest && northEast);
    }

    private static boolean isIsolatedPierSection(BlockState state) {
        return !state.get(UP)
                && cardinalMask(state) == 0
                && !hasAnyDiagonal(state);
    }

    private static boolean isStartingPierMarker(BlockState state) {
        return state.get(UP) && hasTallCardinal(state);
    }

    private static boolean showsPost(BlockState state) {
        return state.get(UP) && !hasTallCardinal(state);
    }

    private static boolean hasTallCardinal(BlockState state) {
        return state.get(NORTH_SHAPE) == WallShape.TALL
                || state.get(EAST_SHAPE) == WallShape.TALL
                || state.get(SOUTH_SHAPE) == WallShape.TALL
                || state.get(WEST_SHAPE) == WallShape.TALL;
    }

    private static boolean isExactStraightWithoutDiagonals(BlockState state) {
        return cardinalStraightAxis(state) != null && !hasAnyDiagonal(state);
    }

    private static Direction.Axis straightAxis(BlockState state) {
        if (!GeorgianWallConnectionPolicy.isStraightRunSection(
                cardinalMask(state), diagonalMask(state))) {
            return null;
        }
        boolean northOrSouth = state.get(NORTH_SHAPE) != WallShape.NONE
                || state.get(SOUTH_SHAPE) != WallShape.NONE;
        return northOrSouth ? Direction.Axis.Z : Direction.Axis.X;
    }

    private static Direction.Axis cardinalStraightAxis(BlockState state) {
        boolean north = state.get(NORTH_SHAPE) != WallShape.NONE;
        boolean east = state.get(EAST_SHAPE) != WallShape.NONE;
        boolean south = state.get(SOUTH_SHAPE) != WallShape.NONE;
        boolean west = state.get(WEST_SHAPE) != WallShape.NONE;
        if (north && south && !east && !west) {
            return Direction.Axis.Z;
        }
        if (east && west && !north && !south) {
            return Direction.Axis.X;
        }
        return null;
    }

    private static boolean hasAnyDiagonal(BlockState state) {
        return state.get(NORTH_EAST)
                || state.get(SOUTH_EAST)
                || state.get(SOUTH_WEST)
                || state.get(NORTH_WEST);
    }

    private static Set<BlockPos> planPeriodicPiers(World world, Map<BlockPos, BlockState> planned,
                                                   GeorgianWallPierSpacing spacing) {
        Map<BlockPos, Direction.Axis> candidates = new HashMap<>();
        Set<BlockPos> fixedPiers = new HashSet<>();
        for (var entry : planned.entrySet()) {
            BlockPos pos = entry.getKey();
            BlockState state = entry.getValue();
            Direction.Axis axis = straightAxis(state);
            if (axis == null && spacing.interval() <= 0) continue;
            var mode = GeorgianWallSlopeResolver.resolve(world, state, pos);
            if (mode.isSlope()) {
                if (GeorgianWallJunction.hasPier(state, mode)) fixedPiers.add(pos);
                continue;
            }
            if (axis == null || GeorgianWallOblique.visibleMask(world, pos, state) != 0) {
                if (isPierSection(state)) fixedPiers.add(pos);
            } else if (!GeorgianWallSlopeResolver.isPierFreeShallowStairEndpoint(world, state, pos)) {
                candidates.put(pos, axis);
            }
        }
        if (candidates.isEmpty()) return Set.of();
        Set<BlockPos> selected = spacing.interval() <= 0 ? Set.of()
                : periodicPierPositions(world, planned, spacing, candidates, fixedPiers);
        for (BlockPos pos : candidates.keySet()) {
            BlockState state = planned.get(pos);
            boolean pier = selected.contains(pos);
            if (pier && isStartingPierMarker(state)) continue;
            planned.put(pos, withPeriodicPierMarker(state, pier));
        }
        return selected;
    }

    private static Set<BlockPos> periodicPierPositions(World world, Map<BlockPos, BlockState> planned,
                                                       GeorgianWallPierSpacing spacing,
                                                       Map<BlockPos, Direction.Axis> candidates, Set<BlockPos> fixedPiers) {
        Set<BlockPos> besideFixedPier = new HashSet<>();
        for (BlockPos pier : fixedPiers) {
            besideFixedPier.addAll(connectedNeighbours(world, pier));
        }

        Set<BlockPos> selected = new HashSet<>();
        for (Map.Entry<BlockPos, Direction.Axis> entry : candidates.entrySet()) {
            BlockPos start = entry.getKey();
            Direction.Axis axis = entry.getValue();
            Direction negative = axis == Direction.Axis.X ? Direction.WEST : Direction.NORTH;
            Direction positive = negative.getOpposite();
            if (candidates.get(start.offset(negative)) == axis) {
                continue;
            }

            List<BlockPos> run = new ArrayList<>();
            BlockPos cursor = start;
            while (candidates.get(cursor) == axis) {
                run.add(cursor);
                cursor = cursor.offset(positive);
            }

            boolean beginsAtPier = fixedPiers.contains(start.offset(negative));
            boolean endsAtPier = fixedPiers.contains(cursor);
            if (endsAtPier && !beginsAtPier) {
                Collections.reverse(run);
            }
            int jointCount = (beginsAtPier ? 1 : 0) + (endsAtPier ? 1 : 0);
            boolean[] blocked = new boolean[run.size()];
            int startingPier = -1;
            for (int index = 0; index < run.size(); index++) {
                BlockPos pos = run.get(index);
                blocked[index] = besideFixedPier.contains(pos);
                if (jointCount == 0 && startingPier < 0 && isStartingPierMarker(planned.get(pos))) {
                    startingPier = index;
                }
            }
            int first = GeorgianWallConnectionPolicy.periodicPierStart(blocked, spacing.interval(), jointCount, startingPier);
            for (int index = first; index < run.size(); index += spacing.interval()) {
                if (!blocked[index]) {
                    selected.add(run.get(index));
                }
            }
        }
        return selected;
    }

    private static boolean isSlopeRunSection(BlockView world, BlockPos pos, BlockState state) {
        return state.getBlock() instanceof DiagonalWallBlock
                && (GeorgianWallSlopeResolver.resolve(world, state, pos).isSlope()
                || GeorgianWallSlopeResolver.isPierFreeShallowStairEndpoint(world, state, pos));
    }

    private static GeorgianWallPierSpacing inheritedPierSpacing(WorldAccess world, BlockPos pos) {
        int stored = ClusterManualLockState.getInt(world, PIER_SPACING_SCOPE, pos);
        if (stored != 0) {
            return GeorgianWallPierSpacing.fromStoredValue(stored);
        }
        for (BlockPos neighbor : spacingNeighbours(world, pos)) {
            if (!(world.getBlockState(neighbor).getBlock() instanceof DiagonalWallBlock)) {
                continue;
            }
            int neighborStored = ClusterManualLockState.getInt(world, PIER_SPACING_SCOPE, neighbor);
            if (neighborStored != 0) {
                return GeorgianWallPierSpacing.fromStoredValue(neighborStored);
            }
        }
        return GeorgianWallPierSpacing.EVERY_4;
    }

    private static GeorgianWallPierSpacing pierSpacing(WorldAccess world, BlockPos pos) {
        return GeorgianWallPierSpacing.fromStoredValue(
                ClusterManualLockState.getInt(world, PIER_SPACING_SCOPE, pos));
    }

    private static void setPierSpacing(World world, BlockPos pos, GeorgianWallPierSpacing spacing) {
        ClusterManualLockState.setInt(world, PIER_SPACING_SCOPE, pos, spacing.storedValue());
    }

    private static void setPierSpacing(World world, Set<BlockPos> positions,
                                       GeorgianWallPierSpacing spacing) {
        for (BlockPos pos : positions) {
            setPierSpacing(world, pos, spacing);
        }
    }

    private static void clearPierSpacing(WorldAccess world, BlockPos pos) {
        if (!ClusterManualLockState.isPreservedForSwap(pos)) {
            ClusterManualLockState.clearInt(world, PIER_SPACING_SCOPE, pos);
        }
    }

    private static void scheduleWallRebuild(World world, BlockPos pos) {
        if (ClusterRecalcSafety.isActive()) {
            return;
        }
        BlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof DiagonalWallBlock block && world instanceof ServerWorld serverWorld) {
            serverWorld.scheduleBlockTick(pos.toImmutable(), block, 1);
        }
    }

    private static List<BlockPos> spacingNeighbours(BlockView world, BlockPos pos) {
        Set<BlockPos> neighbours = new LinkedHashSet<>(planarNeighbours(pos));
        GeorgianWallOblique.addNeighbours(world, pos, neighbours);
        for (Direction direction : Direction.Type.HORIZONTAL) {
            neighbours.add(pos.offset(direction).up());
            neighbours.add(pos.offset(direction).down());
        }
        return List.copyOf(neighbours);
    }

    private static void scheduleNearbyWallRebuilds(World world, BlockPos pos, boolean removed) {
        if (world.isClient || ClusterRecalcSafety.isActive()) {
            return;
        }
        // A two-by-one neighbour is outside vanilla's notifications, including
        // after removal when the old run has already split into two components.
        for (int bits = GeorgianWallOblique.mask(world, pos); bits != 0; bits &= bits - 1) {
            BlockPos neighbour = GeorgianWallOblique.first(bits).target(pos);
            refreshWallAt(world, neighbour);
            // Placement already schedules the entire joined component.
            if (removed) scheduleWallRebuild(world, neighbour);
        }
        for (Direction direction : Direction.Type.HORIZONTAL) {
            for (int distance = 1; distance <= 2; distance++) {
                for (int yOffset = -1; yOffset <= 1; yOffset++) {
                    scheduleWallRebuild(world, pos.offset(direction, distance).add(0, yOffset, 0));
                }
            }
        }
    }

    private static void refreshSlopeNeighbours(World world, BlockPos pos) {
        for (Direction direction : Direction.Type.HORIZONTAL) {
            for (int distance = 1; distance <= 2; distance++) {
                for (int yOffset = -1; yOffset <= 1; yOffset++) {
                    BlockPos neighbourPos = pos.offset(direction, distance).add(0, yOffset, 0);
                    BlockState neighbour = world.getBlockState(neighbourPos);
                    if (neighbour.getBlock() instanceof DiagonalWallBlock) {
                        // An elevated wall is outside vanilla's planar wall updates.
                        // Its placement/removal may immediately turn a masonry
                        // attachment into a flight, even with no change at its base.
                        boolean repaired = !world.isClient && yOffset != 0 && !ClusterRecalcSafety.isActive()
                                && refreshWallAt(world, neighbourPos);
                        if (!repaired) {
                            world.updateListeners(neighbourPos, neighbour, neighbour, Block.NOTIFY_LISTENERS);
                        }
                    }
                }
            }
        }
    }

    private static boolean hasConnectionTurn(BlockState state) {
        return GeorgianWallConnectionPolicy.hasConnectionTurn(
                cardinalMask(state), diagonalMask(state));
    }

    static int cardinalMask(BlockState state) {
        int mask = 0;
        mask |= state.get(NORTH_SHAPE) != WallShape.NONE ? 1 : 0;
        mask |= state.get(EAST_SHAPE) != WallShape.NONE ? 1 << 1 : 0;
        mask |= state.get(SOUTH_SHAPE) != WallShape.NONE ? 1 << 2 : 0;
        mask |= state.get(WEST_SHAPE) != WallShape.NONE ? 1 << 3 : 0;
        return mask;
    }

    static int diagonalMask(BlockState state) {
        int mask = 0;
        mask |= state.get(NORTH_EAST) ? 1 : 0;
        mask |= state.get(SOUTH_EAST) ? 1 << 1 : 0;
        mask |= state.get(SOUTH_WEST) ? 1 << 2 : 0;
        mask |= state.get(NORTH_WEST) ? 1 << 3 : 0;
        return mask;
    }

    private static VoxelShape createNorthEastShape(double height) {
        return VoxelShapes.union(
                Block.createCuboidShape(13.0D, 0.0D, 0.0D, 16.0D, height, 3.0D),
                Block.createCuboidShape(11.0D, 0.0D, 2.0D, 15.0D, height, 5.0D),
                Block.createCuboidShape(9.0D, 0.0D, 4.0D, 13.0D, height, 7.0D),
                Block.createCuboidShape(8.0D, 0.0D, 6.0D, 11.0D, height, 8.0D));
    }

    private static VoxelShape createSouthEastShape(double height) {
        return VoxelShapes.union(
                Block.createCuboidShape(13.0D, 0.0D, 13.0D, 16.0D, height, 16.0D),
                Block.createCuboidShape(11.0D, 0.0D, 11.0D, 15.0D, height, 14.0D),
                Block.createCuboidShape(9.0D, 0.0D, 9.0D, 13.0D, height, 12.0D),
                Block.createCuboidShape(8.0D, 0.0D, 8.0D, 11.0D, height, 10.0D));
    }

    private static VoxelShape createSouthWestShape(double height) {
        return VoxelShapes.union(
                Block.createCuboidShape(0.0D, 0.0D, 13.0D, 3.0D, height, 16.0D),
                Block.createCuboidShape(1.0D, 0.0D, 11.0D, 5.0D, height, 14.0D),
                Block.createCuboidShape(3.0D, 0.0D, 9.0D, 7.0D, height, 12.0D),
                Block.createCuboidShape(5.0D, 0.0D, 8.0D, 8.0D, height, 10.0D));
    }

    private static VoxelShape createNorthWestShape(double height) {
        return VoxelShapes.union(
                Block.createCuboidShape(0.0D, 0.0D, 0.0D, 3.0D, height, 3.0D),
                Block.createCuboidShape(1.0D, 0.0D, 2.0D, 5.0D, height, 5.0D),
                Block.createCuboidShape(3.0D, 0.0D, 4.0D, 7.0D, height, 7.0D),
                Block.createCuboidShape(5.0D, 0.0D, 6.0D, 8.0D, height, 8.0D));
    }

}
