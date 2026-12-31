package com.oliver.erydon.block;

import net.minecraft.server.network.ServerPlayerEntity;
import com.oliver.erydon.options.OptionPolicy;
import com.oliver.erydon.state.ClusterManualLockState;
import com.oliver.erydon.state.AuthoredBlockSettings;
import net.minecraft.server.world.ServerWorld;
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
import java.util.EnumMap;
import java.util.HashSet;
import java.util.List;
import java.util.Queue;
import java.util.Set;

public class WindowFrenchGeorgianBlock extends Block implements ClusterRebuildableBlock {

    public static final int FRAME_DEPTH_PIXELS = 4;
    private static final double FRAME_DEPTH = FRAME_DEPTH_PIXELS / 16.0;
    private static final String MANUAL_LOCK_SCOPE = ClusterManualLockState.WINDOW_FRENCH_GEORGIAN_SCOPE;

    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final BooleanProperty OPEN = Properties.OPEN;
    public static final EnumProperty<DoorHinge> HINGE = Properties.DOOR_HINGE;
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
        CORNER_POST,
        CORNER_FANLIGHT
    }

    private static final EnumMap<ShapeKey, VoxelShape[]> SHAPES = new EnumMap<>(ShapeKey.class);
    private static final VoxelShape[] OPEN_CORNER_SHAPES = new VoxelShape[32];
    private static final VoxelShape[] SASH_SHAPES = new VoxelShape[8 * 2 * 4 * 3];
    private static final VoxelShape[] FRAMES = new VoxelShape[3 * 4];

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
        prepareShapes();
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

    // The old piece x sill combinations are shared layouts, never saved block properties.
    public record Layout(Piece piece, boolean bottom) {
        public int code() { return 1 + piece.ordinal() * 2 + (bottom ? 1 : 0); }
    }

    private static final Layout[] LAYOUTS = new Layout[16];
    private static final ThreadLocal<BlockPos.Mutable> PROBE = ThreadLocal.withInitial(BlockPos.Mutable::new);
    static {
        for (Piece piece : Piece.values()) {
            LAYOUTS[2 * piece.ordinal()] = new Layout(piece, false);
            LAYOUTS[2 * piece.ordinal() + 1] = new Layout(piece, true);
        }
    }

    public static Layout layout(Piece piece, boolean bottom) {
        return LAYOUTS[2 * piece.ordinal() + (bottom ? 1 : 0)];
    }

    public static Layout layout(BlockState state, BlockView world, BlockPos pos) {
        return resolve(state, world, pos, true);
    }

    public static Layout renderLayout(BlockState state, BlockView world, BlockPos pos) {
        // Straight closed windows always have a single-width head, regardless of the run.
        return resolve(state, world, pos, state.get(OPEN) || state.get(CORNER) != Corner.NONE);
    }

    private static Layout resolve(BlockState state, BlockView world, BlockPos pos, boolean sides) {
        if (world == null || pos == null) return layout(Piece.UPPER_SINGLE, true);
        ClusterManualLockState locks = null;
        if (world instanceof ServerWorld server) {
            if (server.getServer() != null && !server.getServer().isOnThread())
                return layout(Piece.UPPER_SINGLE, true);
            locks = ClusterManualLockState.get(server);
        }
        int manual = manualLayout(locks, world, pos);
        if (manual > 0 && manual <= LAYOUTS.length) return LAYOUTS[manual - 1];
        Block block = state.getBlock();
        Direction face = state.get(FACING);
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        var probe = PROBE.get();
        boolean top = !connected(world, probe.set(x, y + 1, z), block, face, locks, manual);
        boolean bottom = !connected(world, probe.set(x, y - 1, z), block, face, locks, manual);
        if (!sides) return layout(top ? Piece.UPPER_SINGLE : Piece.LOWER_SINGLE, bottom);
        Direction right = face.rotateYClockwise();
        int dx = right.getOffsetX(), dz = right.getOffsetZ();
        boolean left = connected(world, probe.set(x - dx, y, z - dz), block, face, locks, manual);
        boolean next = connected(world, probe.set(x + dx, y, z + dz), block, face, locks, manual);
        return layout(rowPiece(top, left, next), bottom);
    }

    private static int manualLayout(ClusterManualLockState locks, BlockView world, BlockPos pos) {
        return locks != null ? locks.georgianLayout(pos) : AuthoredBlockSettings.windowLayout(world, pos);
    }

    private static boolean connected(BlockView view, BlockPos pos, Block block, Direction face,
                                     ClusterManualLockState locks, int manual) {
        BlockState neighbour;
        if (view instanceof ServerWorld server && server.getServer() != null) {
            // Collision queries at chunk edges must never load a neighbour.
            var chunk = server.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
            if (chunk == null) return false;
            neighbour = chunk.getBlockState(pos);
        } else {
            neighbour = view.getBlockState(pos);
        }
        return neighbour.isOf(block) && occupiesFacing(neighbour, face)
                && (manualLayout(locks, view, pos) == 0) == (manual == 0);
    }

    public WindowFrenchGeorgianBlock(Settings settings) {
        super(settings.dynamicBounds());
        this.setDefaultState(this.getStateManager().getDefaultState()
                .with(FACING, Direction.NORTH)
                .with(OPEN, false)
                .with(HINGE, DoorHinge.LEFT)
                .with(SILL_SIDE, SillSide.OUTWARD)
                .with(GLASS, WindowArchBlock.Glass.NORMAL)
                .with(CORNER, Corner.NONE)
        );
    }

    @Override
    protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, OPEN, HINGE, SILL_SIDE, GLASS, CORNER);
    }

    @Override
    public boolean canReplace(BlockState state, ItemPlacementContext ctx) {
        return ctx.getStack().isOf(asItem()) && placementCorner(state, ctx) != Corner.NONE;
    }

    private static Corner placementCorner(BlockState state, ItemPlacementContext ctx) {
        if (state.get(CORNER) != Corner.NONE) return Corner.NONE;
        Corner corner = Corner.forPlacement(state.get(FACING),
                primaryPiece(state, layout(state, ctx.getWorld(), ctx.getBlockPos())),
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
        if (state.get(CORNER) != Corner.NONE) {
            syncSettings(world, pos, state.get(OPEN), state.get(GLASS), state.get(SILL_SIDE));
        } else if (differentColumnSettings(world, pos.down(), state)
                || differentColumnSettings(world, pos.up(), state)) {
            // Extending a run normally inherits its settings. Only reconciling
            // two different columns requires a walk, never a routine row change.
            recalcCluster(world, pos);
        }
    }

    private boolean differentColumnSettings(World world, BlockPos pos, BlockState state) {
        BlockState neighbour = ClusterRecalcSafety.getBlockState(world, pos);
        return neighbour.isOf(this) && occupiesFacing(neighbour, state.get(FACING))
                && (neighbour.get(OPEN) != state.get(OPEN) || neighbour.get(GLASS) != state.get(GLASS)
                || neighbour.get(HINGE) != state.get(HINGE));
    }

    @Override
    public void onStateReplaced(BlockState state, World world, BlockPos pos, BlockState newState, boolean moved) {
        super.onStateReplaced(state, world, pos, newState, moved);
        if (world.isClient()) return;

        if (!state.isOf(newState.getBlock())) clearManualLock(world, pos);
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
        if (openChanged || glassChanged || sillSideChanged) {
            syncSettings(world, pos, openChanged ? state.get(OPEN) : null,
                    glassChanged ? state.get(GLASS) : null, sillSideChanged ? state.get(SILL_SIDE) : null);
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
        if (!OptionPolicy.primary(state, player, hand) || hit.getSide().getAxis() == Direction.Axis.Y) {
            return ActionResult.PASS;
        }

        // ---- Normal side-click open/close toggle ----
        if (world.isClient) return ActionResult.SUCCESS;

        boolean newOpen = !state.get(OPEN);
        if (!(player instanceof ServerPlayerEntity server)
                || !OptionPolicy.apply(server, pos, state, state.with(OPEN, newOpen))) return ActionResult.FAIL;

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
            syncSettings(world, pos, true, null, null);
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

    /** Manual locks freeze geometry but still share the opening, glass and sill controls. */
    private void syncSettings(World world, BlockPos anchor, Boolean open, WindowArchBlock.Glass glass, SillSide side) {
        boolean started = beginSync();
        try {
            Set<BlockPos> component = collectConnectedComponent(world, anchor);
            if (ClusterRecalcSafety.unsafeResult(component) != null) return;
            for (BlockPos pos : component) {
                BlockState before = world.getBlockState(pos);
                if (!before.isOf(this)) continue;
                BlockState after = before;
                if (open != null) after = after.with(OPEN, open);
                if (glass != null) after = after.with(GLASS, glass);
                if (side != null) after = after.with(SILL_SIDE, side);
                if (before != after) world.setBlockState(pos, after,
                        open != null ? Block.NOTIFY_ALL : Block.NOTIFY_LISTENERS);
            }
        } finally {
            endSync(started);
        }
    }

    @Override
    public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, net.minecraft.block.ShapeContext context) {
        return getWindowShape(state, world, pos);
    }

    @Override
    public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        VoxelShape shape = getWindowShape(state, world, pos);
        // A completely empty centre sash still provides its original selection plane for closing the window.
        return shape.isEmpty() ? getCullingShape(state, world, pos) : shape;
    }

    @Override
    public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        return FRAMES[state.get(CORNER).ordinal() * 4 + facingIndex(state.get(FACING))];
    }

    private VoxelShape getWindowShape(BlockState state, BlockView world, BlockPos pos) {
        // The closed sill and bottom rail lie entirely inside the frame.
        if (!state.get(OPEN)) return getCullingShape(state, world, pos);
        Corner corner = state.get(CORNER);
        Layout row = resolve(state, world, pos, corner == Corner.NONE);
        Direction facing = state.get(FACING);
        boolean sill = hasSill(state, row);
        if (corner != Corner.NONE) {
            boolean upper = row.piece().single() == Piece.UPPER_SINGLE;
            return OPEN_CORNER_SHAPES[openCornerShapeIndex(upper, facing, corner, sill)];
        }
        int index = shapeIndex(row.piece(), state.get(HINGE), facing, row.bottom(), sill);
        return SASH_SHAPES[index];
    }

    private static int shapeIndex(Piece piece, DoorHinge hinge, Direction face, boolean bottom, boolean sill) {
        return ((piece.ordinal() * 2 + hinge.ordinal()) * 4 + facingIndex(face)) * 3
                + (sill ? 2 : bottom ? 1 : 0);
    }

    private static void prepareShapes() {
        for (Direction face : Direction.Type.HORIZONTAL) {
            int f = facingIndex(face);
            var frame = SHAPES.get(ShapeKey.CLOSED_FRAME)[f];
            for (Corner turn : Corner.values()) {
                Direction other = turn.secondaryFacing(face);
                FRAMES[turn.ordinal() * 4 + f] = other == null ? frame : VoxelShapes.union(frame,
                        SHAPES.get(ShapeKey.CLOSED_FRAME)[facingIndex(other)]);
            }
            for (Piece piece : Piece.values()) {
                for (DoorHinge hinge : DoorHinge.values()) {
                    ShapeKey key = shapeKeyForState(piece, hinge);
                    ShapeKey rail = switch (piece) {
                        case UPPER_SINGLE, LOWER_SINGLE -> hinge == DoorHinge.LEFT
                                ? ShapeKey.MOVING_RAIL_LH : ShapeKey.MOVING_RAIL_RH;
                        case UPPER_MULTI_LH, LOWER_MULTI_LH -> ShapeKey.MOVING_RAIL_LH;
                        case UPPER_MULTI_RH, LOWER_MULTI_RH -> ShapeKey.MOVING_RAIL_RH;
                        default -> null;
                    };
                    VoxelShape base = key == null ? VoxelShapes.empty() : SHAPES.get(key)[f];
                    int index = shapeIndex(piece, hinge, face, false, false);
                    SASH_SHAPES[index] = base;
                    SASH_SHAPES[index + 1] = rail == null ? base : VoxelShapes.union(base, SHAPES.get(rail)[f]);
                    SASH_SHAPES[index + 2] = VoxelShapes.union(SASH_SHAPES[index + 1], SHAPES.get(ShapeKey.SILL)[f]);
                }
            }
        }
    }

    public static boolean hasSill(BlockState state, Layout row) {
        return row.bottom() && state.get(SILL_SIDE) != SillSide.NONE;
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

    private static ShapeKey shapeKeyForState(Piece piece, DoorHinge hinge) {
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

    private void applyColumnSettings(World world, Set<BlockPos> component, Direction facing) {
        for (BlockPos bottomPos : component) {
            if (component.contains(bottomPos.down())) continue;
            BlockState bottom = world.getBlockState(bottomPos);
            for (BlockPos pos = bottomPos.up(); component.contains(pos); pos = pos.up()) {
                BlockState state = world.getBlockState(pos);
                BlockState next = state.with(OPEN, bottom.get(OPEN)).with(GLASS, bottom.get(GLASS));
                if (facing == state.get(FACING)) next = next.with(HINGE, bottom.get(HINGE));
                if (next != state) world.setBlockState(pos, next, ClusterRecalcSafety.updateFlags(Block.NOTIFY_ALL));
            }
        }
    }

    @Override
    public ClusterRecalcResult recalcCluster(World world, BlockPos seed) {
        BlockState seedState = world.getBlockState(seed);
        if (!seedState.isOf(this)) {
            return ClusterRecalcResult.none();
        }

        Direction facing = seedState.get(FACING);
        Direction secondary = secondaryFacing(seedState);
        boolean locked = isManualLocked(world, seed);
        Set<BlockPos> primary = collectPlaneComponentWithLock(world, seed, facing, locked);
        Set<BlockPos> other = secondary == null ? Set.of()
                : collectPlaneComponentWithLock(world, seed, secondary, locked);
        Set<BlockPos> component = primary;
        if (!other.isEmpty()) {
            component = new HashSet<>(primary);
            component.addAll(other);
        }
        if (component.isEmpty()) return ClusterRecalcResult.none();
        ClusterRecalcResult unsafe = ClusterRecalcSafety.unsafeResult(component);
        if (unsafe != null) return unsafe;
        if (!locked) {
            boolean started = beginSync();
            try {
                applyColumnSettings(world, primary, facing);
                if (secondary != null) applyColumnSettings(world, other, secondary);
            } finally {
                endSync(started);
            }
        }
        return new ClusterRecalcResult(component, !locked);
    }

    @Override
    public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override
    public BlockState mirror(BlockState state, BlockMirror mirror) {
        Direction facing = state.get(FACING);
        DoorHinge hinge = state.get(HINGE);
        Corner corner = state.get(CORNER);

        if (mirrorSwapsLeftRight(facing, mirror)) {
            hinge = hinge == DoorHinge.LEFT ? DoorHinge.RIGHT : DoorHinge.LEFT;
            corner = corner == Corner.LEFT ? Corner.RIGHT : corner == Corner.RIGHT ? Corner.LEFT : Corner.NONE;
        }

        return rotate(state, mirror.getRotation(facing))
                .with(HINGE, hinge)
                .with(CORNER, corner);
    }

    private static Piece rowPiece(boolean top, boolean left, boolean right) {
        if (!left && !right) return top ? Piece.UPPER_SINGLE : Piece.LOWER_SINGLE;
        if (!left) return top ? Piece.UPPER_MULTI_RH : Piece.LOWER_MULTI_RH;
        if (!right) return top ? Piece.UPPER_MULTI_LH : Piece.LOWER_MULTI_LH;
        return top ? Piece.UPPER_MULTI_MID : Piece.LOWER_MULTI_MID;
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

    private static boolean isManualLocked(World world, BlockPos pos) {
        return ClusterManualLockState.isLocked(world, MANUAL_LOCK_SCOPE, pos);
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

    public static Piece cornerPiece(BlockState state, Layout layout) {
        return state.get(CORNER).pieceFor(layout.piece(), state.get(OPEN));
    }

    /** Closed tops stay one wide; open pieces retain the cluster's outer-edge placement. */
    public static Piece primaryPiece(BlockState state, Layout layout) {
        Piece saved = layout.piece();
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

    public static int mirroredLayoutCode(int code) {
        Layout row = LAYOUTS[code - 1];
        return layout(swapLeftRight(row.piece()), row.bottom()).code();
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


    public boolean applyOptions(ServerPlayerEntity player, BlockPos pos, BlockState desired) {
        var world = player.getServerWorld();
        if (!OptionPolicy.editable(player, collectConnectedComponent(world, pos))) return false;
        syncSettings(world, pos, desired.get(OPEN), desired.get(GLASS), desired.get(SILL_SIDE));
        return true;
    }
}
