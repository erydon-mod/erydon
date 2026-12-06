package com.oliver.erydon.block;

import com.oliver.erydon.state.ClusterManualLockState;
import com.oliver.erydon.util.ClusterRecalcSafety;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.block.enums.DoorHinge;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvents;
import net.minecraft.state.StateManager;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.DirectionProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.ActionResult;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.StringIdentifiable;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.event.GameEvent;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Items;

import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Objects;
import java.util.Queue;
import java.util.Set;

public class WindowFrenchGeorgianBlock extends Block implements ClusterRebuildableBlock {

    public static final int FRAME_DEPTH_PIXELS = 4;
    private static final double FRAME_DEPTH = FRAME_DEPTH_PIXELS / 16.0;
    private static final String MANUAL_LOCK_SCOPE = ClusterManualLockState.WINDOW_FRENCH_GEORGIAN_SCOPE;

    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty OPEN = Properties.OPEN;
    public static final EnumProperty<DoorHinge> HINGE = Properties.DOOR_HINGE;
    public static final EnumProperty<Piece> PIECE = EnumProperty.of("piece", Piece.class);
    public static final BooleanProperty SILL = BooleanProperty.of("sill");
    public static final EnumProperty<SillSide> SILL_SIDE = EnumProperty.of("sill_side", SillSide.class);
    public static final EnumProperty<WindowArchBlock.Glass> GLASS = WindowArchBlock.GLASS;
    public static final EnumProperty<Corner> CORNER = EnumProperty.of("corner", Corner.class);

    public enum SillSide implements StringIdentifiable {
        OUTWARD("outward"), INWARD("inward"), NONE("none");
        private final String name;
        SillSide(String name) { this.name = name; }
        @Override public String asString() { return name; }
    }

    // Prevent re-entrant cluster sync loops when we update many blocks at once.
    private static final ThreadLocal<Boolean> SYNCING = ThreadLocal.withInitial(() -> false);

    private static boolean beginSync() {
        if (Boolean.TRUE.equals(SYNCING.get())) return false;
        SYNCING.set(true);
        return true;
    }

    private static void endSync(boolean started) {
        if (started) SYNCING.set(false);
    }

    private static boolean isSyncing() {
        return Boolean.TRUE.equals(SYNCING.get());
    }


    



    private enum ShapeKey {
        CLOSED_FRAME,

        OPEN_LOWER_SINGLE_LH,
        OPEN_LOWER_SINGLE_RH,

        OPEN_UPPER_SINGLE_LH,
        OPEN_UPPER_SINGLE_RH,

        OPEN_LOWER_MULTI_LH,
        OPEN_LOWER_MULTI_RH,

        OPEN_UPPER_MULTI_LH,
        OPEN_UPPER_MULTI_MID,
        OPEN_UPPER_MULTI_RH,

        SILL,
        MOVING_RAIL_LH,
        MOVING_RAIL_RH,
        CLOSED_BOTTOM_RAIL,
        CORNER_POST,
        CORNER_FANLIGHT
    }

    private static final EnumMap<ShapeKey, VoxelShape[]> SHAPES = new EnumMap<>(ShapeKey.class);
    private static final VoxelShape[] OPEN_CORNER_SHAPES = new VoxelShape[32];
    // Material-independent, immutable shapes are populated once as vanilla initializes states.
    private static final VoxelShape[] SASH_BOTTOM_SHAPES = new VoxelShape[128];
    private static final VoxelShape[] CLOSED_BOTTOM_SHAPES = new VoxelShape[96];

    static {
        register(ShapeKey.CLOSED_FRAME, VoxelShapes.cuboid(0, 0, 0, 1, 1, FRAME_DEPTH));

        register(ShapeKey.OPEN_LOWER_SINGLE_LH, makeOpenLowerSingleLhShape());
        register(ShapeKey.OPEN_LOWER_SINGLE_RH, makeOpenLowerSingleRhShape());

        register(ShapeKey.OPEN_UPPER_SINGLE_LH, makeOpenUpperSingleLhShape());
        register(ShapeKey.OPEN_UPPER_SINGLE_RH, makeOpenUpperSingleRhShape());

        register(ShapeKey.OPEN_LOWER_MULTI_LH, makeOpenLowerMultiLhShape());
        register(ShapeKey.OPEN_LOWER_MULTI_RH, makeOpenLowerMultiRhShape());

        register(ShapeKey.OPEN_UPPER_MULTI_LH, makeOpenUpperMultiLhShape());
        register(ShapeKey.OPEN_UPPER_MULTI_MID, makeOpenUpperMultiMidShape());
        register(ShapeKey.OPEN_UPPER_MULTI_RH, makeOpenUpperMultiRhShape());

        register(ShapeKey.SILL, VoxelShapes.cuboid(0, 0, 0, 1, 1 / 32.0, FRAME_DEPTH));
        register(ShapeKey.MOVING_RAIL_LH, VoxelShapes.cuboid(13.032 / 16, 0, 1 / 16.0, 15.968 / 16, 1.5 / 16, 15 / 16.0));
        register(ShapeKey.MOVING_RAIL_RH, VoxelShapes.cuboid(.048 / 16, 0, 1 / 16.0, 2.952 / 16, 1.5 / 16, 15 / 16.0));
        register(ShapeKey.CLOSED_BOTTOM_RAIL, VoxelShapes.cuboid(0, 0, 0, 1, 1.5 / 16, FRAME_DEPTH));
        register(ShapeKey.CORNER_POST, VoxelShapes.cuboid(0, 0, 0, FRAME_DEPTH, 1, FRAME_DEPTH));
        VoxelShape fanlight = VoxelShapes.cuboid(0, 4.846 / 16, 0, 1, 1, FRAME_DEPTH);
        register(ShapeKey.CORNER_FANLIGHT, fanlight);
        for (boolean upper : new boolean[]{false, true}) {
            for (Direction facing : Direction.Type.HORIZONTAL) {
                for (Corner corner : new Corner[]{Corner.LEFT, Corner.RIGHT}) {
                    for (boolean sill : new boolean[]{false, true}) {
                        OPEN_CORNER_SHAPES[openCornerShapeIndex(upper, facing, corner, sill)] =
                                makeOpenCornerShape(upper, facing, corner, sill);
                    }
                }
            }
        }
    }

    private static void register(ShapeKey key, VoxelShape northShape) {
        VoxelShape[] byFacing = new VoxelShape[4];
        byFacing[0] = northShape;
        byFacing[1] = rotateYClockwise(byFacing[0]);
        byFacing[2] = rotateYClockwise(byFacing[1]);
        byFacing[3] = rotateYClockwise(byFacing[2]);
        SHAPES.put(key, byFacing);
    }

    private static VoxelShape rotateYClockwise(VoxelShape shape) {
        final VoxelShape[] acc = new VoxelShape[]{ VoxelShapes.empty() };
        shape.forEachBox((minX, minY, minZ, maxX, maxY, maxZ) -> {
            // 90° clockwise around Y: (x,z) -> (1 - z, x)
            double nMinX = 1.0 - maxZ;
            double nMaxX = 1.0 - minZ;
            double nMinZ = minX;
            double nMaxZ = maxX;
            acc[0] = VoxelShapes.combine(acc[0], VoxelShapes.cuboid(nMinX, minY, nMinZ, nMaxX, maxY, nMaxZ), BooleanBiFunction.OR);
        });
        return acc[0];
    }

    private static int facingIndex(Direction facing) {
        return switch (facing) {
            case NORTH -> 0;
            case EAST -> 1;
            case SOUTH -> 2;
            case WEST -> 3;
            default -> 0;
        };
    }

    public WindowFrenchGeorgianBlock(Settings settings) {
        super(settings);
        this.setDefaultState(this.getStateManager().getDefaultState()
                .with(FACING, Direction.NORTH)
                .with(OPEN, false)
                .with(HINGE, DoorHinge.LEFT)
                .with(PIECE, Piece.LOWER_SINGLE)
                .with(SILL, false)
                .with(SILL_SIDE, SillSide.OUTWARD)
                .with(GLASS, WindowArchBlock.Glass.NORMAL)
                .with(CORNER, Corner.NONE)
        );
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPEN, HINGE, PIECE, SILL, SILL_SIDE, GLASS, CORNER);
    }

    @Override
    public boolean canReplace(BlockState state, ItemPlacementContext ctx) {
        return ctx.getStack().isOf(asItem()) && placementCorner(state, ctx) != Corner.NONE;
    }

    private static Corner placementCorner(BlockState state, ItemPlacementContext ctx) {
        if (state.get(CORNER) != Corner.NONE) return Corner.NONE;
        Corner corner = Corner.forPlacement(state.get(FACING), primaryPiece(state),
                ctx.getHorizontalPlayerFacing().getOpposite(), ctx.getSide(),
                ctx.canReplaceExisting(), ctx.shouldCancelInteraction());
        if (corner == Corner.NONE) return corner;
        // Every column now uses a single-width piece, so the actual run end
        // replaces the old wide-piece name as the corner attachment boundary.
        BlockState neighbour = ctx.getWorld().getBlockState(ctx.getBlockPos()
                .offset(corner.secondaryFacing(state.get(FACING))));
        return neighbour.isOf(state.getBlock()) && occupiesFacing(neighbour, state.get(FACING))
                ? Corner.NONE : corner;
    }

    @Override
    public BlockState getPlacementState(ItemPlacementContext ctx) {
        World world = ctx.getWorld();
        BlockPos pos = ctx.getBlockPos();
        BlockState existing = world.getBlockState(pos);
        if (existing.isOf(this)) {
            Corner corner = placementCorner(existing, ctx);
            return corner == Corner.NONE ? null : existing.with(CORNER, corner);
        }

        Direction clickedSide = ctx.getSide();
        BlockState clicked = world.getBlockState(pos.offset(clickedSide.getOpposite()));
        Direction facing = clickedSide.getAxis().isHorizontal()
                ? clickedSide : ctx.getHorizontalPlayerFacing().getOpposite();
        Direction layerFace = StackableLayer.singleVerticalFace(clicked);
        if (layerFace != null && clickedSide.getAxis() != layerFace.getAxis()
                && clicked.get(LayerVerticalBlock.LAYERS) * 2 == FRAME_DEPTH_PIXELS) {
            facing = layerFace;
        }
        boolean open = world.isReceivingRedstonePower(pos);
        DoorHinge hinge = getDoorLikeHinge(ctx, facing);
        BlockState inherit = null;
        if (clicked.isOf(this)) {
            Direction connected = facingForPlacement(clicked, clickedSide, facing);
            if (connected != null) {
                facing = connected;
                inherit = clicked;
            }
        }
        if (inherit == null) {
            for (Direction d : Direction.values()) {
                BlockState neighbour = world.getBlockState(pos.offset(d));
                if (!neighbour.isOf(this)) continue;
                Direction connected = facingForPlacement(neighbour, d.getOpposite(), facing);
                // Nearby windows must not turn a new perpendicular run back into the old plane.
                if (connected != null && connected.getAxis() == facing.getAxis()) {
                    facing = connected;
                    inherit = neighbour;
                    break;
                }
            }
        }
        if (inherit != null) {
            hinge = inherit.get(HINGE);
            open = inherit.get(OPEN);
        }
        return getDefaultState().with(FACING, facing).with(OPEN, open).with(HINGE, hinge)
                .with(SILL_SIDE, inherit == null ? SillSide.OUTWARD : inherit.get(SILL_SIDE))
                .with(GLASS, inherit == null ? WindowArchBlock.Glass.NORMAL : inherit.get(GLASS));
    }

    private static Direction facingForPlacement(BlockState neighbour, Direction offset, Direction preferred) {
        Direction primary = neighbour.get(FACING);
        Direction secondary = secondaryFacing(neighbour);
        if (offset.getAxis() == Direction.Axis.Y) {
            return secondary != null && secondary.getAxis() == preferred.getAxis() ? secondary : primary;
        }
        if (offset.getAxis() != primary.getAxis()) return primary;
        if (secondary != null && offset.getAxis() != secondary.getAxis()) return secondary;
        return null;
    }


    @Override
    public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack itemStack) {
        super.onPlaced(world, pos, state, placer, itemStack);
        if (world.isClient()) return;

        clearManualLock(world, pos);
        reflowConnectedAutoComponent(world, pos);
        if (state.get(CORNER) != Corner.NONE) {
            applyOpenToCluster(world, pos, state.get(OPEN));
            applyGlassToCluster(world, pos, state.get(GLASS));
            applySillSideToCluster(world, pos, state.get(SILL_SIDE));
        }
    }

    @Override
    public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
        super.onStateReplaced(state, world, pos, newState, moved);
        if (world.isClient()) return;

        if (!state.isOf(newState.getBlock())) {
            clearManualLock(world, pos);
            for (Direction facing : facings(state)) {
                for (BlockPos n : planeNeighbours(pos, facing)) {
                    BlockState ns = world.getBlockState(n);
                    if (ns.isOf(this) && occupiesFacing(ns, facing)) {
                        reflowConnectedAutoComponent(world, n);
                    }
                }
            }
        }
    }

    @Override
    public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        super.onBlockAdded(state, world, pos, oldState, notify);
        if (world.isClient()) return;

        // Placement is handled in onPlaced(); this hook is mainly for single-block state edits (e.g. debug stick).
        if (!oldState.isOf(this)) return;
        if (isSyncing()) return;

        boolean openChanged = state.get(OPEN) != oldState.get(OPEN);
        boolean glassChanged = state.get(GLASS) != oldState.get(GLASS);
        boolean sillSideChanged = state.get(SILL_SIDE) != oldState.get(SILL_SIDE);
        boolean cornerChanged = state.get(CORNER) != oldState.get(CORNER);
        if (!openChanged && !glassChanged && !sillSideChanged && !cornerChanged) return;

        boolean started = beginSync();
        try {
            if (openChanged) applyOpenToCluster(world, pos, state.get(OPEN));
            if (glassChanged) applyGlassToCluster(world, pos, state.get(GLASS));
            if (sillSideChanged) applySillSideToCluster(world, pos, state.get(SILL_SIDE));
            if (cornerChanged) {
                reflowConnectedAutoComponent(world, pos);
                Direction oldSecondary = secondaryFacing(oldState);
                if (oldSecondary != null && !occupiesFacing(state, oldSecondary)) {
                    for (BlockPos neighbour : planeNeighbours(pos, oldSecondary)) {
                        BlockState adjacent = world.getBlockState(neighbour);
                        if (adjacent.isOf(this) && occupiesFacing(adjacent, oldSecondary)) {
                            reflowConnectedAutoComponent(world, neighbour);
                        }
                    }
                }
            }
        } finally {
            endSync(started);
        }
    }
    @Override
    public ActionResult onUse(BlockState state, World world, BlockPos pos,
                              PlayerEntity player, Hand hand, BlockHitResult hit) {

        ItemStack held = player.getStackInHand(hand);

        if (held.isOf(Items.DEBUG_STICK)) {
            // Let vanilla handle visible property selection and cycling, without opening the window.
            return ActionResult.PASS;
        }
        // Let BlockItem handle targeting, replacement, collision, sound and item consumption.
        // In particular, a top click must offset upward before considering a corner merge.
        if ((held.getItem() instanceof BlockItem bi && bi.getBlock() == this)
                || player.isSneaking() || hit.getSide().getAxis() == Direction.Axis.Y) {
            return ActionResult.PASS;
        }

        // ---- Normal side-click open/close toggle ----
        if (world.isClient) return ActionResult.SUCCESS;

        boolean newOpen = !state.get(OPEN);
        // Refresh saved 1.5.44 single-column layouts before opening the whole run.
        // Manual pieces remain governed by their existing layout locks.
        reflowConnectedAutoComponent(world, pos);
        applyOpenToCluster(world, pos, newOpen);

        world.playSound(
                null,
                pos,
                newOpen ? SoundEvents.BLOCK_WOODEN_DOOR_OPEN : SoundEvents.BLOCK_WOODEN_DOOR_CLOSE,
                SoundCategory.BLOCKS,
                1.0f,
                1.0f
        );
        world.emitGameEvent(player, newOpen ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);

        return ActionResult.CONSUME;
    }


    @Override
    public void neighborUpdate(BlockState state, World world, BlockPos pos,
                               Block block, BlockPos fromPos, boolean notify) {
        if (world.isClient()) return;

        // Preserve player-toggled open state when unpowered; redstone only forces opening.
        if (world.isReceivingRedstonePower(pos) && !state.get(OPEN)) {
            applyOpenToCluster(world, pos, true);
        }
    }

    private void applyGlassToCluster(World world, BlockPos anchor, WindowArchBlock.Glass glass) {
        BlockState anchorState = world.getBlockState(anchor);
        if (!anchorState.isOf(this)) return;
        for (BlockPos p : collectConnectedComponent(world, anchor)) {
            BlockState state = world.getBlockState(p);
            if (state.isOf(this) && state.get(GLASS) != glass) {
                world.setBlockState(p, state.with(GLASS, glass), Block.NOTIFY_LISTENERS);
            }
        }
    }

    private void applySillSideToCluster(World world, BlockPos anchor, SillSide side) {
        if (!world.getBlockState(anchor).isOf(this)) return;
        for (BlockPos pos : collectConnectedComponent(world, anchor)) {
            BlockState state = world.getBlockState(pos);
            if (state.isOf(this) && state.get(SILL_SIDE) != side) {
                world.setBlockState(pos, state.with(SILL_SIDE, side), Block.NOTIFY_LISTENERS);
            }
        }
    }

    @Override
    public void afterBreak(World world, PlayerEntity player, BlockPos pos, BlockState state,
                           BlockEntity blockEntity, ItemStack tool) {
        super.afterBreak(world, player, pos, state, blockEntity, tool);
        if (!world.isClient && !player.getAbilities().creativeMode && state.get(CORNER) != Corner.NONE) {
            Block.dropStack(world, pos, new ItemStack(this));
        }
    }

    private void applyOpenToCluster(World world, BlockPos anchor, boolean open) {
        boolean started = beginSync();
        try {

        BlockState anchorState = world.getBlockState(anchor);
        if (!anchorState.isOf(this)) return;

        // Open/closed is cluster-level (door-like), even if some blocks are MANUAL.
        Set<BlockPos> component = collectConnectedComponent(world, anchor);

        for (BlockPos p : component) {
            BlockState s = world.getBlockState(p);
            if (!s.isOf(this)) continue;

            BlockState ns = s.with(OPEN, open);
            if (!Objects.equals(ns, s)) {
                world.setBlockState(p, ns, Block.NOTIFY_ALL);
            }
        }
    
        } finally {
            endSync(started);
        }
}

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, net.minecraft.block.ShapeContext context) {
        return getWindowShape(state);
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        VoxelShape shape = getWindowShape(state);
        // A completely empty centre sash still provides its original selection plane for closing the window.
        return shape.isEmpty() ? getCullingShape(state, world, pos) : shape;
    }

    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        VoxelShape primary = SHAPES.get(ShapeKey.CLOSED_FRAME)[facingIndex(state.get(FACING))];
        Direction secondary = secondaryFacing(state);
        return secondary == null ? primary : VoxelShapes.combine(primary,
                SHAPES.get(ShapeKey.CLOSED_FRAME)[facingIndex(secondary)], BooleanBiFunction.OR);
    }

    private VoxelShape getWindowShape(BlockState state) {
        if (state.get(SILL) && !state.get(OPEN) && state.get(SILL_SIDE) == SillSide.NONE) {
            int index = (state.get(PIECE).ordinal() * 3 + state.get(CORNER).ordinal()) * 4 + facingIndex(state.get(FACING));
            VoxelShape cached = CLOSED_BOTTOM_SHAPES[index];
            if (cached != null) return cached;
            synchronized (CLOSED_BOTTOM_SHAPES) {
                cached = CLOSED_BOTTOM_SHAPES[index];
                if (cached == null) {
                    cached = VoxelShapes.combine(windowBaseShape(state), SHAPES.get(ShapeKey.CLOSED_BOTTOM_RAIL)[facingIndex(state.get(FACING))], BooleanBiFunction.OR);
                    Direction secondary = secondaryFacing(state);
                    if (secondary != null) cached = VoxelShapes.combine(cached, SHAPES.get(ShapeKey.CLOSED_BOTTOM_RAIL)[facingIndex(secondary)], BooleanBiFunction.OR);
                    CLOSED_BOTTOM_SHAPES[index] = cached = cached.simplify();
                }
            }
            return cached;
        }
        if (!state.get(SILL) || !state.get(OPEN) || state.get(CORNER) != Corner.NONE) return windowBaseShape(state);
        int index = ((state.get(PIECE).ordinal() * 2 + state.get(HINGE).ordinal()) * 2
                + (hasSill(state) ? 1 : 0)) * 4 + facingIndex(state.get(FACING));
        VoxelShape cached = SASH_BOTTOM_SHAPES[index];
        if (cached != null) return cached;
        synchronized (SASH_BOTTOM_SHAPES) {
            cached = SASH_BOTTOM_SHAPES[index];
            if (cached == null) {
                Piece piece = primaryPiece(state);
                ShapeKey rail = switch (piece) {
                    case UPPER_SINGLE, LOWER_SINGLE -> state.get(HINGE) == DoorHinge.LEFT ? ShapeKey.MOVING_RAIL_LH : ShapeKey.MOVING_RAIL_RH;
                    case UPPER_MULTI_LH, LOWER_MULTI_LH -> ShapeKey.MOVING_RAIL_LH;
                    case UPPER_MULTI_RH, LOWER_MULTI_RH -> ShapeKey.MOVING_RAIL_RH;
                    default -> null;
                };
                VoxelShape base = windowBaseShape(state);
                cached = rail == null ? base : VoxelShapes.combine(base, SHAPES.get(rail)[facingIndex(state.get(FACING))], BooleanBiFunction.OR).simplify();
                SASH_BOTTOM_SHAPES[index] = cached;
            }
        }
        return cached;
    }

    private VoxelShape windowBaseShape(BlockState state) {
        if (state.get(OPEN) && state.get(CORNER) != Corner.NONE) {
            boolean upper = state.get(PIECE).single() == Piece.UPPER_SINGLE;
            return OPEN_CORNER_SHAPES[openCornerShapeIndex(upper, state.get(FACING), state.get(CORNER), hasSill(state))];
        }
        VoxelShape shape = getWindowFaceShape(state, state.get(FACING), primaryPiece(state),
                state.get(HINGE), hasSill(state));
        Direction secondary = secondaryFacing(state);
        if (secondary != null) {
            shape = VoxelShapes.combine(shape, getWindowFaceShape(state, secondary,
                    cornerPiece(state), state.get(HINGE), hasSill(state)),
                    BooleanBiFunction.OR);
        }
        return shape;
    }

    public static boolean hasSill(BlockState state) {
        return state.get(SILL) && state.get(SILL_SIDE) != SillSide.NONE;
    }

    private static int openCornerShapeIndex(boolean upper, Direction facing, Corner corner, boolean sill) {
        return (((upper ? 4 : 0) + facingIndex(facing)) * 2 + (corner == Corner.RIGHT ? 1 : 0)) * 2
                + (sill ? 1 : 0);
    }

    private static VoxelShape makeOpenCornerShape(boolean upper, Direction facing, Corner corner, boolean sill) {
        Direction secondary = corner.secondaryFacing(facing);
        Direction postFacing = corner == Corner.RIGHT ? facing.rotateYClockwise() : facing;
        VoxelShape shape = SHAPES.get(ShapeKey.CORNER_POST)[facingIndex(postFacing)];
        if (upper) {
            VoxelShape[] fanlights = SHAPES.get(ShapeKey.CORNER_FANLIGHT);
            shape = VoxelShapes.combine(shape, fanlights[facingIndex(facing)], BooleanBiFunction.OR);
            shape = VoxelShapes.combine(shape, fanlights[facingIndex(secondary)], BooleanBiFunction.OR);
        }
        if (sill) {
            VoxelShape[] sills = SHAPES.get(ShapeKey.SILL);
            shape = VoxelShapes.combine(shape, sills[facingIndex(facing)], BooleanBiFunction.OR);
            shape = VoxelShapes.combine(shape, sills[facingIndex(secondary)], BooleanBiFunction.OR);
        }
        return shape;
    }

    private VoxelShape getWindowFaceShape(BlockState state, Direction facing, Piece piece,
                                          DoorHinge hinge, boolean sill) {
        int idx = facingIndex(facing);

        VoxelShape base = VoxelShapes.empty();
        ShapeKey key = shapeKeyForState(state.get(OPEN), piece, hinge);

        if (key != null) {
            base = SHAPES.get(key)[idx];
        }

        if (sill) {
            // Avoid simplify-heavy unions while Minecraft rebuilds the global shape cache.
            base = VoxelShapes.combine(base, SHAPES.get(ShapeKey.SILL)[idx], BooleanBiFunction.OR);
        }

        return base;
    }

    private ShapeKey shapeKeyForState(boolean open, Piece piece, DoorHinge hinge) {

        if (!open) {
            return ShapeKey.CLOSED_FRAME;
        }

        return switch (piece) {
            case UPPER_SINGLE -> (hinge == DoorHinge.LEFT) ? ShapeKey.OPEN_UPPER_SINGLE_LH : ShapeKey.OPEN_UPPER_SINGLE_RH;
            case LOWER_SINGLE -> (hinge == DoorHinge.LEFT) ? ShapeKey.OPEN_LOWER_SINGLE_LH : ShapeKey.OPEN_LOWER_SINGLE_RH;

            case UPPER_MULTI_LH -> ShapeKey.OPEN_UPPER_MULTI_LH;
            case UPPER_MULTI_MID -> ShapeKey.OPEN_UPPER_MULTI_MID;
            case UPPER_MULTI_RH -> ShapeKey.OPEN_UPPER_MULTI_RH;

            case LOWER_MULTI_LH -> ShapeKey.OPEN_LOWER_MULTI_LH;
            case LOWER_MULTI_RH -> ShapeKey.OPEN_LOWER_MULTI_RH;

            case LOWER_MULTI_MID -> null; // opening (empty) unless SILL adds geometry
        };
    }

    private void reflowConnectedAutoComponent(World world, BlockPos seed) {
        reflowConnectedAutoComponent(world, seed, null);
    }

    private void reflowConnectedAutoComponent(World world, BlockPos seed, Set<BlockPos> component) {
        boolean started = beginSync();
        try {
            BlockState seedState = world.getBlockState(seed);
            if (!seedState.isOf(this)) return;
            reflowPlane(world, seed, seedState.get(FACING), component);
            Direction secondary = secondaryFacing(seedState);
            if (secondary != null) reflowPlane(world, seed, secondary, null);
    
        } finally {
            endSync(started);
        }
}

    private void reflowPlane(World world, BlockPos seed, Direction facing, Set<BlockPos> component) {
        if (component == null) component = collectPlaneComponent(world, seed, facing);
        if (component.isEmpty() || ClusterRecalcSafety.unsafeResult(component) != null) return;

        for (Rect column : partitionColumns(component, facing)) {
            applyColumnLayout(world, column, component);
        }
    }

    /** Independent vertical runs avoid wide fanlights and artificial tops in ragged clusters. */
    static List<Rect> partitionColumns(Set<BlockPos> component, Direction facing) {
        List<Rect> columns = new ArrayList<>();
        for (BlockPos bottom : component) {
            if (component.contains(bottom.down())) continue;
            int height = 1;
            while (component.contains(bottom.up(height))) height++;
            columns.add(new Rect(bottom, 1, height, facing));
        }
        return columns;
    }

    @Override
    public ClusterRecalcResult recalcCluster(World world, BlockPos seed) {
        BlockState seedState = world.getBlockState(seed);
        if (!seedState.isOf(this)) {
            return ClusterRecalcResult.none();
        }

        Direction facing = seedState.get(FACING);
        Direction secondary = secondaryFacing(seedState);
        if (isManualLocked(world, seed)) {
            Set<BlockPos> lockedComponent = collectPlaneComponentWithLock(world, seed, facing, true);
            if (secondary != null) {
                lockedComponent.addAll(collectPlaneComponentWithLock(world, seed, secondary, true));
            }
            if (lockedComponent.isEmpty()) {
                return ClusterRecalcResult.none();
            }
            ClusterRecalcResult unsafe = ClusterRecalcSafety.unsafeResult(lockedComponent);
            if (unsafe != null) {
                return unsafe;
            }
            return new ClusterRecalcResult(lockedComponent, false);
        }

        Set<BlockPos> component = collectPlaneComponentWithLock(world, seed, facing, false);
        if (secondary != null) {
            component.addAll(collectPlaneComponentWithLock(world, seed, secondary, false));
        }
        if (component.isEmpty()) {
            return ClusterRecalcResult.none();
        }
        ClusterRecalcResult unsafe = ClusterRecalcSafety.unsafeResult(component);
        if (unsafe != null) {
            return unsafe;
        }

        reflowConnectedAutoComponent(world, seed);
        unsafe = ClusterRecalcSafety.unsafeResult(component);
        if (unsafe != null) {
            return unsafe;
        }
        return new ClusterRecalcResult(component, true);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        Direction facing = state.get(FACING);
        Piece piece = state.get(PIECE);
        DoorHinge hinge = state.get(HINGE);
        Corner corner = state.get(CORNER);

        if (mirrorSwapsLeftRight(facing, mirror)) {
            piece = swapLeftRight(piece);
            hinge = hinge == DoorHinge.LEFT ? DoorHinge.RIGHT : DoorHinge.LEFT;
            corner = corner == Corner.LEFT ? Corner.RIGHT : corner == Corner.RIGHT ? Corner.LEFT : Corner.NONE;
        }

        return rotate(state, mirror.getRotation(facing))
                .with(PIECE, piece)
                .with(HINGE, hinge)
                .with(CORNER, corner);
    }

    private void applyColumnLayout(World world, Rect column, Set<BlockPos> component) {
        BlockState bottom = world.getBlockState(column.bottomLeft);
        for (int row = 0; row < column.height; row++) {
            BlockPos pos = column.bottomLeft.up(row);
            BlockState state = world.getBlockState(pos);
            if (!state.isOf(this) || !occupiesFacing(state, column.facing)) continue;
            BlockState next = state.with(OPEN, bottom.get(OPEN)).with(GLASS, bottom.get(GLASS));
            if (column.facing == state.get(FACING)) {
                // Height follows this column, including at a turn. The actual neighbours
                // on each row determine which opening leaves belong at the outer edges.
                boolean left = component.contains(pos.offset(column.rightDir.getOpposite()));
                boolean right = component.contains(pos.offset(column.rightDir));
                Piece piece = rowPiece(row == column.height - 1, left, right);
                next = next.with(PIECE, piece).with(SILL, row == 0).with(HINGE, bottom.get(HINGE));
            }
            if (next != state) world.setBlockState(pos, next, ClusterRecalcSafety.updateFlags(Block.NOTIFY_ALL));
        }
    }

    private static Piece rowPiece(boolean top, boolean left, boolean right) {
        if (!left && !right) return top ? Piece.UPPER_SINGLE : Piece.LOWER_SINGLE;
        if (!left) return top ? Piece.UPPER_MULTI_RH : Piece.LOWER_MULTI_RH;
        if (!right) return top ? Piece.UPPER_MULTI_LH : Piece.LOWER_MULTI_LH;
        return top ? Piece.UPPER_MULTI_MID : Piece.LOWER_MULTI_MID;
    }

    

    private Set<BlockPos> collectPlaneComponent(World world, BlockPos start, Direction facing) {
        return collectPlaneComponentWithLock(world, start, facing, false);
    }

    private Set<BlockPos> collectConnectedComponent(World world, BlockPos start) {
        Set<BlockPos> out = new HashSet<>();
        Queue<BlockPos> queue = new ArrayDeque<>();
        if (!ClusterRecalcSafety.getBlockState(world, start).isOf(this)
                || !ClusterRecalcSafety.claim(start)) return out;
        out.add(start);
        queue.add(start);
        while (!queue.isEmpty()) {
            BlockPos pos = queue.remove();
            BlockState state = ClusterRecalcSafety.getBlockState(world, pos);
            for (Direction side : Direction.values()) {
                BlockPos next = pos.offset(side);
                if (out.contains(next)) continue;
                BlockState neighbour = ClusterRecalcSafety.getBlockState(world, next);
                if (!neighbour.isOf(this)) continue;
                boolean joined = false;
                for (Direction facing : facings(state)) {
                    if ((side.getAxis() == Direction.Axis.Y || side.getAxis() != facing.getAxis())
                            && occupiesFacing(neighbour, facing)) {
                        joined = true;
                        break;
                    }
                }
                if (!joined) continue;
                if (!ClusterRecalcSafety.claim(next)) return out;
                out.add(next);
                queue.add(next);
            }
        }
        return out;
    }

    private Set<BlockPos> collectPlaneComponentWithLock(World world, BlockPos start, Direction facing, boolean locked) {
        Set<BlockPos> out = new HashSet<>();
        Queue<BlockPos> q = new ArrayDeque<>();

        BlockState startState = ClusterRecalcSafety.getBlockState(world, start);
        if (!startState.isOf(this)) return out;
        if (!occupiesFacing(startState, facing)) return out;
        if (isManualLocked(world, start) != locked) return out;

        if (!ClusterRecalcSafety.claim(start)) return out;
        out.add(start);
        q.add(start);

        while (!q.isEmpty()) {
            BlockPos p = q.remove();
            for (BlockPos n : planeNeighbours(p, facing)) {
                if (out.contains(n)) continue;

                BlockState ns = ClusterRecalcSafety.getBlockState(world, n);
                if (!ns.isOf(this)) continue;
                if (!occupiesFacing(ns, facing)) continue;
                if (isManualLocked(world, n) != locked) continue;

                if (!ClusterRecalcSafety.claim(n)) return out;
                out.add(n);
                q.add(n);
            }
        }
        return out;
    }

    private void handleManualLockChanged(World world, BlockPos pos, boolean locked) {
        if (!locked) {
            reflowConnectedAutoComponent(world, pos);
            return;
        }

        BlockState state = world.getBlockState(pos);
        for (Direction plane : facings(state)) {
            for (BlockPos neighbourPos : planeNeighbours(pos, plane)) {
                BlockState neighbourState = world.getBlockState(neighbourPos);
                if (!neighbourState.isOf(this) || !occupiesFacing(neighbourState, plane)
                        || isManualLocked(world, neighbourPos)) continue;
                reflowConnectedAutoComponent(world, neighbourPos);
            }
        }
    }

    private static boolean isManualLocked(World world, BlockPos pos) {
        return ClusterManualLockState.isLocked(world, MANUAL_LOCK_SCOPE, pos);
    }

    private static boolean toggleManualLock(World world, BlockPos pos) {
        return ClusterManualLockState.toggleLocked(world, MANUAL_LOCK_SCOPE, pos);
    }

    private static void clearManualLock(World world, BlockPos pos) {
        if (ClusterManualLockState.isPreservedForSwap(pos)) {
            return;
        }
        ClusterManualLockState.clear(world, MANUAL_LOCK_SCOPE, pos);
    }
    private static Set<BlockPos> planeNeighbours(BlockPos pos, Direction facing) {
        Direction right = facing.rotateYClockwise();
        Direction left = facing.rotateYCounterclockwise();
        return Set.of(
                pos.up(),
                pos.down(),
                pos.offset(left),
                pos.offset(right)
        );
    }

    public static Direction secondaryFacing(BlockState state) {
        return state.get(CORNER).secondaryFacing(state.get(FACING));
    }

    public static Piece cornerPiece(BlockState state) {
        return state.get(CORNER).pieceFor(state.get(PIECE), state.get(OPEN));
    }

    /** Closed tops stay one wide; open pieces retain the cluster's outer-edge placement. */
    public static Piece primaryPiece(BlockState state) {
        Piece saved = state.get(PIECE);
        return state.get(CORNER) == Corner.NONE && !state.get(OPEN) ? saved.single() : saved;
    }

    private static List<Direction> facings(BlockState state) {
        Direction secondary = secondaryFacing(state);
        return secondary == null ? List.of(state.get(FACING)) : List.of(state.get(FACING), secondary);
    }

    private static boolean occupiesFacing(BlockState state, Direction facing) {
        return state.get(FACING) == facing || secondaryFacing(state) == facing;
    }

    private static boolean mirrorSwapsLeftRight(Direction facing, BlockMirror mirror) {
        return mirror != BlockMirror.NONE;
    }

    private static Piece swapLeftRight(Piece piece) {
        return switch (piece) {
            case UPPER_MULTI_LH -> Piece.UPPER_MULTI_RH;
            case UPPER_MULTI_RH -> Piece.UPPER_MULTI_LH;
            case LOWER_MULTI_LH -> Piece.LOWER_MULTI_RH;
            case LOWER_MULTI_RH -> Piece.LOWER_MULTI_LH;
            default -> piece;
        };
    }

    static final class Rect {
        final BlockPos bottomLeft;
        final int width;
        final int height;
        final Direction facing;
        final Direction rightDir;

        Rect(BlockPos bottomLeft, int width, int height, Direction facing) {
            this.bottomLeft = bottomLeft;
            this.width = width;
            this.height = height;
            this.facing = facing;
            this.rightDir = facing.rotateYClockwise();
        }

        Iterable<BlockPos> iterate() {
            ArrayList<BlockPos> out = new ArrayList<>(width * height);
            for (int dy = 0; dy < height; dy++) {
                int y = bottomLeft.getY() + dy;
                for (int dx = 0; dx < width; dx++) {
                    out.add(bottomLeft.offset(rightDir, dx).withY(y));
                }
            }
            return out;
        }
    }

    private DoorHinge getDoorLikeHinge(ItemPlacementContext ctx, Direction facing) {
        World world = ctx.getWorld();
        BlockPos pos = ctx.getBlockPos();

        Direction left = facing.rotateYCounterclockwise();
        Direction right = facing.rotateYClockwise();

        BlockPos leftPos = pos.offset(left);
        BlockPos rightPos = pos.offset(right);

        BlockState leftState = world.getBlockState(leftPos);
        BlockState rightState = world.getBlockState(rightPos);

        BlockPos leftUp = leftPos.up();
        BlockPos rightUp = rightPos.up();

        BlockState leftUpState = world.getBlockState(leftUp);
        BlockState rightUpState = world.getBlockState(rightUp);

        int score = 0;
        if (leftState.isOpaqueFullCube(world, leftPos)) score--;
        if (leftUpState.isOpaqueFullCube(world, leftUp)) score--;
        if (rightState.isOpaqueFullCube(world, rightPos)) score++;
        if (rightUpState.isOpaqueFullCube(world, rightUp)) score++;

        boolean leftSame = leftState.isOf(this) && leftState.get(FACING) == facing;
        boolean rightSame = rightState.isOf(this) && rightState.get(FACING) == facing;

        if (leftSame && !rightSame) return DoorHinge.RIGHT;
        if (rightSame && !leftSame) return DoorHinge.LEFT;

        if (score > 0) return DoorHinge.LEFT;
        if (score < 0) return DoorHinge.RIGHT;

        Vec3d hit = ctx.getHitPos();
        double hitX = hit.x - pos.getX();
        double hitZ = hit.z - pos.getZ();

        boolean clickedLeft = switch (facing) {
            case NORTH -> hitX < 0.5;
            case SOUTH -> hitX > 0.5;
            case WEST -> hitZ > 0.5;
            case EAST -> hitZ < 0.5;
            default -> true;
        };

        return clickedLeft ? DoorHinge.LEFT : DoorHinge.RIGHT;
    }

    public enum Piece implements StringIdentifiable {
        UPPER_SINGLE("upper_single"),
        LOWER_SINGLE("lower_single"),
        UPPER_MULTI_LH("upper_multi_lh"),
        UPPER_MULTI_MID("upper_multi_mid"),
        UPPER_MULTI_RH("upper_multi_rh"),
        LOWER_MULTI_LH("lower_multi_lh"),
        LOWER_MULTI_MID("lower_multi_mid"),
        LOWER_MULTI_RH("lower_multi_rh");
        private final String id;
        Piece(String id) { this.id = id; }
        @Override public String asString() { return id; }

        public Piece single() {
            return switch (this) {
                case UPPER_SINGLE, UPPER_MULTI_LH, UPPER_MULTI_MID, UPPER_MULTI_RH -> UPPER_SINGLE;
                case LOWER_SINGLE, LOWER_MULTI_LH, LOWER_MULTI_MID, LOWER_MULTI_RH -> LOWER_SINGLE;
            };
        }
    }

    public enum Corner implements StringIdentifiable {
        NONE("none"), LEFT("left"), RIGHT("right");

        private final String id;

        Corner(String id) { this.id = id; }

        @Override public String asString() { return id; }

        public Direction secondaryFacing(Direction primary) {
            return switch (this) {
                case LEFT -> primary.rotateYCounterclockwise();
                case RIGHT -> primary.rotateYClockwise();
                case NONE -> null;
            };
        }

        public static Corner forPlacement(Direction primary, Piece piece, Direction playerFacing,
                                          Direction clickedSide, boolean directClick, boolean sneaking) {
            // Direct top/bottom clicks extend the column. Sneaking explicitly extends sideways.
            if (directClick && (clickedSide.getAxis() == Direction.Axis.Y || sneaking)) return NONE;
            Direction requested = !directClick && clickedSide.getAxis().isHorizontal()
                    ? clickedSide : playerFacing;
            if (requested.getAxis() == primary.getAxis()) return NONE;
            Corner corner = requested == primary.rotateYClockwise() ? RIGHT : LEFT;
            return corner.accepts(piece) ? corner : NONE;
        }

        public boolean accepts(Piece primaryPiece) {
            return switch (primaryPiece) {
                case UPPER_SINGLE, LOWER_SINGLE -> true;
                case UPPER_MULTI_LH, LOWER_MULTI_LH -> this == RIGHT;
                case UPPER_MULTI_RH, LOWER_MULTI_RH -> this == LEFT;
                default -> false;
            };
        }

        public Piece pieceFor(Piece primaryPiece, boolean open) {
            boolean upper = switch (primaryPiece) {
                case UPPER_SINGLE, UPPER_MULTI_LH, UPPER_MULTI_MID, UPPER_MULTI_RH -> true;
                default -> false;
            };
            Piece endPiece = this == LEFT
                    ? (upper ? Piece.UPPER_MULTI_LH : Piece.LOWER_MULTI_LH)
                    : (upper ? Piece.UPPER_MULTI_RH : Piece.LOWER_MULTI_RH);
            // Open wings hinge away from the inside corner.
            if (!open) return endPiece;
            return switch (endPiece) {
                case UPPER_MULTI_LH -> Piece.UPPER_MULTI_RH;
                case UPPER_MULTI_RH -> Piece.UPPER_MULTI_LH;
                case LOWER_MULTI_LH -> Piece.LOWER_MULTI_RH;
                case LOWER_MULTI_RH -> Piece.LOWER_MULTI_LH;
                default -> endPiece;
            };
        }
    }

    private static VoxelShape makeOpenLowerSingleLhShape() {
        VoxelShape shape = VoxelShapes.empty();
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0, 0, 0, 0.03125, 1, FRAME_DEPTH), BooleanBiFunction.OR);
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0.875, 0, 0, 0.9999999999999999, 1, 1), BooleanBiFunction.OR);
        return shape;
    }

    private static VoxelShape makeOpenLowerSingleRhShape() {
        VoxelShape shape = VoxelShapes.empty();
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0, 0, 0, 0.12499999999999989, 0.96875, 1), BooleanBiFunction.OR);
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0.96875, 0, 0, 1, 1, FRAME_DEPTH), BooleanBiFunction.OR);
        return shape;
    }

    private static VoxelShape makeOpenUpperSingleLhShape() {
        VoxelShape shape = VoxelShapes.empty();
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0.8753747009594354, 0, 0.125, 1.0003747009594353, 0.5, 1), BooleanBiFunction.OR);
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0, 0, 0, 1, 1, FRAME_DEPTH), BooleanBiFunction.OR);
        return shape;
    }

    private static VoxelShape makeOpenUpperSingleRhShape() {
        VoxelShape shape = VoxelShapes.empty();
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0, 0, 0, 1, 1, FRAME_DEPTH), BooleanBiFunction.OR);
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0.0003747009594353701, 0, 0.125, 0.12537470095943526, 0.5, 1), BooleanBiFunction.OR);
        return shape;
    }

    private static VoxelShape makeOpenLowerMultiLhShape() {
        VoxelShape shape = VoxelShapes.empty();
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0.875, 0, 0, 0.9999999999999999, 1, 1), BooleanBiFunction.OR);
        return shape;
    }

    private static VoxelShape makeOpenLowerMultiRhShape() {
        VoxelShape shape = VoxelShapes.empty();
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0, 0, 0, 0.125, 1, 1), BooleanBiFunction.OR);
        return shape;
    }

    private static VoxelShape makeOpenUpperMultiLhShape() {
        VoxelShape shape = VoxelShapes.empty();
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0, 0, 0, 1, 1, FRAME_DEPTH), BooleanBiFunction.OR);
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0.8753747009594354, 0, 0, 1.0003747009594353, 0.5, 1), BooleanBiFunction.OR);
        return shape;
    }

    private static VoxelShape makeOpenUpperMultiMidShape() {
        VoxelShape shape = VoxelShapes.empty();
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0, 0.46875, 0, 1, 1, FRAME_DEPTH), BooleanBiFunction.OR);
        return shape;
    }

    private static VoxelShape makeOpenUpperMultiRhShape() {
        VoxelShape shape = VoxelShapes.empty();
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(0, 0, 0, 1, 1, FRAME_DEPTH), BooleanBiFunction.OR);
            shape = VoxelShapes.combine(shape, VoxelShapes.cuboid(-0.0003747009594353701, 0, 0, 0.12462529904056463, 0.5, 1), BooleanBiFunction.OR);
        return shape;
    }

}
