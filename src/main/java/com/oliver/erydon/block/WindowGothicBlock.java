package com.oliver.erydon.block;

import com.oliver.erydon.block.CasementWindowBlock.Style;
import com.oliver.erydon.block.WindowFrenchGeorgianBlock.SillSide;
import com.oliver.erydon.options.OptionPolicy;
import com.oliver.erydon.util.ClusterRecalcSafety;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.block.entity.BlockEntity;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.item.ItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.server.world.ServerWorld;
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
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;
import net.minecraft.world.event.GameEvent;

import java.util.ArrayDeque;
import java.util.HashSet;
import java.util.Set;

/** One fixed tracery head per column. Neighbours choose all pieces without saved layout states. */
public class WindowGothicBlock extends Block implements ClusterRebuildableBlock {
    public static final DirectionProperty FACING = Properties.HORIZONTAL_FACING;
    public static final EnumProperty<Join> JOIN = EnumProperty.of("join", Join.class);
    public static final BooleanProperty OPEN = Properties.OPEN;
    public static final EnumProperty<WindowArchBlock.Glass> GLASS = WindowArchBlock.GLASS;
    public static final EnumProperty<SillSide> SILL_SIDE = WindowFrenchGeorgianBlock.SILL_SIDE;

    public enum Join implements StringIdentifiable {
        HINGE_LEFT("hinge_left"), HINGE_RIGHT("hinge_right"),
        CORNER_LEFT("corner_left"), CORNER_RIGHT("corner_right");

        private final String name;
        Join(String name) { this.name = name; }
        @Override public String asString() { return name; }

        private Join mirrored() {
            return switch (this) {
                case HINGE_LEFT -> HINGE_RIGHT;
                case HINGE_RIGHT -> HINGE_LEFT;
                case CORNER_LEFT -> CORNER_RIGHT;
                case CORNER_RIGHT -> CORNER_LEFT;
            };
        }
    }

    public enum Wing { NONE, LH, RH }
    /** single distinguishes the extra opposite jamb of an isolated moving leaf. */
    public record Layout(boolean top, boolean bottom, boolean single, Wing wing, Wing topRail) {}

    // No persisted piece/sill flags and no per-position cache. The furthest read is
    // one block down and one across, inside the normal section rebuild neighbourhood.
    private static final Layout[] LAYOUTS = new Layout[24];
    private static final ThreadLocal<BlockPos.Mutable> PROBE = ThreadLocal.withInitial(BlockPos.Mutable::new);
    private static final Direction[] SIDES = Direction.values();
    private static final ThreadLocal<Boolean> SYNCING = ThreadLocal.withInitial(() -> false);

    static {
        for (int mask = 0; mask < 8; mask++) {
            boolean top = (mask & 1) != 0;
            for (Wing wing : Wing.values()) {
                LAYOUTS[mask * 3 + wing.ordinal()] = new Layout(top, (mask & 2) != 0, (mask & 4) != 0,
                        top ? Wing.NONE : wing, top ? wing : Wing.NONE);
            }
        }
    }

    public WindowGothicBlock(Settings settings) {
        super(settings);
        setDefaultState(getDefaultState().with(FACING, Direction.NORTH).with(JOIN, Join.HINGE_LEFT)
                .with(OPEN, false).with(GLASS, WindowArchBlock.Glass.NORMAL).with(SILL_SIDE, SillSide.OUTWARD));
    }

    @Override protected void appendProperties(StateManager.Builder<Block, BlockState> builder) {
        builder.add(FACING, JOIN, OPEN, GLASS, SILL_SIDE);
    }

    public static Direction secondaryFacing(BlockState state) {
        return switch (state.get(JOIN)) {
            case CORNER_LEFT -> state.get(FACING).rotateYCounterclockwise();
            case CORNER_RIGHT -> state.get(FACING).rotateYClockwise();
            default -> null;
        };
    }

    public static Direction postFacing(BlockState state) {
        return state.get(JOIN) == Join.CORNER_RIGHT ? secondaryFacing(state) : state.get(FACING);
    }

    private static boolean occupies(BlockState state, Direction face) {
        return state.get(FACING) == face || secondaryFacing(state) == face;
    }

    // Chunk meshing supplies its own snapshot. A live collision query must never
    // create a chunk or block a worker waiting for the server.
    protected static BlockState read(BlockView view, BlockPos pos) {
        if (view instanceof ServerWorld server && server.getServer() != null) {
            if (!server.getServer().isOnThread()) return Blocks.AIR.getDefaultState();
            var chunk = server.getChunkManager().getWorldChunk(pos.getX() >> 4, pos.getZ() >> 4);
            return chunk == null ? Blocks.AIR.getDefaultState() : chunk.getBlockState(pos);
        }
        return view.getBlockState(pos);
    }

    private static boolean matches(BlockState other, Block block, Direction face) {
        return other.isOf(block) && occupies(other, face);
    }

    /** A detached editor or inventory model is an isolated one-block head. */
    public static Layout layout(BlockState state, BlockView world, BlockPos pos) {
        if (world == null || pos == null) return LAYOUTS[7 * 3];
        Block block = state.getBlock();
        Direction face = state.get(FACING);
        int x = pos.getX(), y = pos.getY(), z = pos.getZ();
        BlockPos.Mutable p = PROBE.get();
        boolean top = !matches(read(world, p.set(x, y + 1, z)), block, face);
        BlockState below = read(world, p.set(x, y - 1, z));
        boolean bottom = !matches(below, block, face);
        int mask = (top ? 1 : 0) | (bottom ? 2 : 0);
        if (top && bottom) return LAYOUTS[7 * 3];
        if (!state.get(OPEN) || secondaryFacing(state) != null) return LAYOUTS[mask * 3];

        // A stepped head takes its rail from the actual moving panel below.
        // Counting neighbours at the head instead can leave a floating rail.
        BlockState panel = top ? below : state;
        int row = top ? y - 1 : y;
        Direction right = face.rotateYClockwise();
        int dx = right.getOffsetX(), dz = right.getOffsetZ();
        boolean l = matches(read(world, p.set(x - dx, row, z - dz)), block, face);
        boolean r = matches(read(world, p.set(x + dx, row, z + dz)), block, face);
        if (!l && !r) mask |= 4;
        Wing wing = Wing.NONE;
        if (panel.get(OPEN) && secondaryFacing(panel) == null && !(l && r)) {
            wing = l ? Wing.LH : r ? Wing.RH : panel.get(JOIN) == Join.HINGE_LEFT ? Wing.LH : Wing.RH;
        }
        return LAYOUTS[mask * 3 + wing.ordinal()];
    }

    @Override public BlockState rotate(BlockState state, BlockRotation rotation) {
        return state.with(FACING, rotation.rotate(state.get(FACING)));
    }

    @Override public BlockState mirror(BlockState state, BlockMirror mirror) {
        if (mirror == BlockMirror.NONE) return state;
        return rotate(state, mirror.getRotation(state.get(FACING))).with(JOIN, state.get(JOIN).mirrored());
    }

    @Override public boolean canReplace(BlockState state, ItemPlacementContext ctx) {
        return ctx.getStack().isOf(asItem()) && corner(state, ctx) != null;
    }

    private static Join corner(BlockState state, ItemPlacementContext ctx) {
        if (secondaryFacing(state) != null) return null;
        Direction side = ctx.getSide();
        boolean direct = ctx.canReplaceExisting();
        if (direct && (side.getAxis().isVertical() || ctx.shouldCancelInteraction())) return null;
        Direction requested = !direct && side.getAxis().isHorizontal()
                ? side : ctx.getHorizontalPlayerFacing().getOpposite();
        Direction face = state.get(FACING);
        if (requested.getAxis() == face.getAxis()
                || matches(read(ctx.getWorld(), ctx.getBlockPos().offset(requested)), state.getBlock(), face)) return null;
        return requested == face.rotateYClockwise() ? Join.CORNER_RIGHT : Join.CORNER_LEFT;
    }

    private static Direction connectedFace(BlockState other, Direction side, Direction preferred) {
        Direction first = other.get(FACING), second = secondaryFacing(other);
        if (side.getAxis().isVertical()) {
            return second != null && second.getAxis() == preferred.getAxis() ? second : first;
        }
        return side.getAxis() != first.getAxis() ? first : second;
    }

    @Override public BlockState getPlacementState(ItemPlacementContext ctx) {
        World world = ctx.getWorld();
        BlockPos pos = ctx.getBlockPos();
        BlockState existing = world.getBlockState(pos);
        if (existing.isOf(this)) {
            Join turn = corner(existing, ctx);
            return turn == null ? null : existing.with(JOIN, turn);
        }
        Direction side = ctx.getSide();
        Direction face = side.getAxis().isHorizontal() ? side : ctx.getHorizontalPlayerFacing().getOpposite();
        BlockState clicked = read(world, pos.offset(side.getOpposite()));
        Direction layer = StackableLayer.singleVerticalFace(clicked);
        if (layer != null && side.getAxis() != layer.getAxis() && clicked.get(LayerVerticalBlock.LAYERS) == 2) {
            face = layer;
        }

        BlockState source = clicked;
        Direction plane = clicked.isOf(this) ? connectedFace(clicked, side, face) : null;
        if (plane == null) {
            for (Direction d : SIDES) {
                BlockState other = read(world, pos.offset(d));
                if (!other.isOf(this)) continue;
                Direction candidate = connectedFace(other, d, face);
                if (candidate != null && candidate.getAxis() == face.getAxis()) {
                    source = other;
                    plane = candidate;
                    break;
                }
            }
        }
        if (plane != null) {
            Join hinge = secondaryFacing(source) == null ? source.get(JOIN) : hinge(ctx, plane);
            return source.with(FACING, plane).with(JOIN, hinge);
        }
        return getDefaultState().with(FACING, face).with(JOIN, hinge(ctx, face))
                .with(OPEN, world.isReceivingRedstonePower(pos));
    }

    private static Join hinge(ItemPlacementContext ctx, Direction facing) {
        BlockPos pos = ctx.getBlockPos();
        Direction right = facing.rotateYClockwise();
        int score = 0;
        for (int i = 0; i < 2; i++) {
            BlockPos a = pos.up(i).offset(right), b = pos.up(i).offset(right.getOpposite());
            if (read(ctx.getWorld(), a).isOpaqueFullCube(ctx.getWorld(), a)) score++;
            if (read(ctx.getWorld(), b).isOpaqueFullCube(ctx.getWorld(), b)) score--;
        }
        if (score != 0) return score > 0 ? Join.HINGE_LEFT : Join.HINGE_RIGHT;
        double x = ctx.getHitPos().x - pos.getX() - .5, z = ctx.getHitPos().z - pos.getZ() - .5;
        return x * right.getOffsetX() + z * right.getOffsetZ() < 0 ? Join.HINGE_LEFT : Join.HINGE_RIGHT;
    }

    @Override public void onPlaced(World world, BlockPos pos, BlockState state, LivingEntity placer, ItemStack stack) {
        super.onPlaced(world, pos, state, placer, stack);
        if (world.isClient()) return;
        // Extension normally inherits the only neighbour's settings. Walk the
        // component only when joining runs that actually disagree.
        for (Direction d : SIDES) {
            BlockState neighbour = read(world, pos.offset(d));
            if (joined(state, d, neighbour) && !sameSettings(state, neighbour)) {
                sync(world, pos, state);
                break;
            }
        }
    }

    @Override public void onBlockAdded(BlockState state, World world, BlockPos pos, BlockState oldState, boolean notify) {
        super.onBlockAdded(state, world, pos, oldState, notify);
        if (!world.isClient() && oldState.isOf(this) && !SYNCING.get() && !sameSettings(state, oldState)) {
            sync(world, pos, state);
        }
    }

    @Override public ActionResult onUse(BlockState state, World world, BlockPos pos,
                                         PlayerEntity player, Hand hand, BlockHitResult hit) {
        if (!OptionPolicy.primary(state, player, hand) || hit.getSide().getAxis().isVertical()) return ActionResult.PASS;
        if (world.isClient()) return ActionResult.SUCCESS;
        boolean open = !state.get(OPEN);
        if (!(player instanceof ServerPlayerEntity server)
                || !OptionPolicy.apply(server, pos, state, state.with(OPEN, open))) return ActionResult.FAIL;
        world.playSound(null, pos, open ? SoundEvents.BLOCK_WOODEN_DOOR_OPEN : SoundEvents.BLOCK_WOODEN_DOOR_CLOSE,
                SoundCategory.BLOCKS, 1, 1);
        world.emitGameEvent(player, open ? GameEvent.BLOCK_OPEN : GameEvent.BLOCK_CLOSE, pos);
        return ActionResult.CONSUME;
    }

    @Override public void neighborUpdate(BlockState state, World world, BlockPos pos,
                                          Block block, BlockPos from, boolean notify) {
        if (!world.isClient() && !state.get(OPEN) && !SYNCING.get() && world.isReceivingRedstonePower(pos)) {
            sync(world, pos, state.with(OPEN, true));
        }
    }

    @Override public void afterBreak(World world, PlayerEntity player, BlockPos pos, BlockState state,
                                      BlockEntity entity, ItemStack tool) {
        super.afterBreak(world, player, pos, state, entity, tool);
        if (!world.isClient() && !player.getAbilities().creativeMode && secondaryFacing(state) != null) {
            dropStack(world, pos, new ItemStack(this));
        }
    }

    private static boolean sameSettings(BlockState a, BlockState b) {
        return a.get(OPEN) == b.get(OPEN) && a.get(GLASS) == b.get(GLASS) && a.get(SILL_SIDE) == b.get(SILL_SIDE);
    }

    private static boolean sharesPlane(Direction plane, Direction offset, BlockState neighbour) {
        return plane != null && plane.getAxis() != offset.getAxis() && occupies(neighbour, plane);
    }

    private boolean joined(BlockState state, Direction offset, BlockState neighbour) {
        return neighbour.isOf(this) && (sharesPlane(state.get(FACING), offset, neighbour)
                || sharesPlane(secondaryFacing(state), offset, neighbour));
    }

    @Override public ClusterRecalcResult recalcCluster(World world, BlockPos seed) {
        BlockState state = ClusterRecalcSafety.getBlockState(world, seed);
        return state.isOf(this) ? sync(world, seed, state) : ClusterRecalcResult.none();
    }

    public boolean applyOptions(ServerPlayerEntity player, BlockPos pos, BlockState desired) {
        return sync(player.getServerWorld(), pos, desired, player).recalculated();
    }

    private ClusterRecalcResult sync(World world, BlockPos seed, BlockState settings) {
        return sync(world, seed, settings, null);
    }

    private ClusterRecalcResult sync(World world, BlockPos seed, BlockState settings, ServerPlayerEntity player) {
        Set<BlockPos> component = new HashSet<>();
        ArrayDeque<BlockPos> todo = new ArrayDeque<>();
        BlockPos anchor = seed.toImmutable();
        component.add(anchor);
        todo.add(anchor);
        ClusterRecalcSafety.claim(anchor);
        while (!todo.isEmpty()) {
            BlockPos pos = todo.remove();
            BlockState state = world.getBlockState(pos);
            for (Direction d : SIDES) {
                if (d.getAxis() == state.get(FACING).getAxis() && secondaryFacing(state) == null) continue;
                BlockPos next = pos.offset(d);
                if (component.contains(next)) continue;
                BlockState neighbour = ClusterRecalcSafety.isActive()
                        ? ClusterRecalcSafety.getBlockState(world, next) : read(world, next);
                if (!joined(state, d, neighbour)) continue;
                if (!ClusterRecalcSafety.claim(next)) return ClusterRecalcSafety.unsafeResult(component);
                component.add(next);
                todo.add(next);
            }
        }
        ClusterRecalcResult unsafe = ClusterRecalcSafety.unsafeResult(component);
        if (unsafe != null) return unsafe;
        if (player != null && !OptionPolicy.editable(player, component)) return ClusterRecalcResult.none();
        SYNCING.set(true);
        try {
            for (BlockPos pos : component) {
                BlockState before = world.getBlockState(pos);
                if (!before.isOf(this) || sameSettings(before, settings)) continue;
                BlockState after = before.with(OPEN, settings.get(OPEN)).with(GLASS, settings.get(GLASS))
                        .with(SILL_SIDE, settings.get(SILL_SIDE));
                world.setBlockState(pos, after, ClusterRecalcSafety.updateFlags(Block.NOTIFY_ALL));
            }
        } finally {
            SYNCING.remove();
        }
        return new ClusterRecalcResult(component, true);
    }

    // North-authored silhouettes. All shapes and rotations are shared by every
    // material, with no shape unions or allocation in movement or raycasts.
    private enum Shape {
        FRAME(box(0, 0, 0, 16, 16, 4)),
        TURN_LEFT(VoxelShapes.union(FRAME.north(), box(0, 0, 0, 4, 16, 16))),
        TURN_RIGHT(VoxelShapes.union(FRAME.north(), box(12, 0, 0, 16, 16, 16))),
        HEAD_LH(VoxelShapes.union(FRAME.north(), box(13, 0, 4, 16, 1.52, 16))),
        HEAD_RH(VoxelShapes.union(FRAME.north(), box(0, 0, 4, 3, 1.52, 16))),
        LEAF_LH(box(13, 0, 0, 16, 16, 16)),
        LEAF_RH(box(0, 0, 0, 3, 16, 16)),
        SINGLE_LH(VoxelShapes.union(LEAF_LH.north(), box(0, 0, 0, 1.5, 16, 4))),
        SINGLE_RH(VoxelShapes.union(LEAF_RH.north(), box(14.5, 0, 0, 16, 16, 4))),
        POST_LEFT(box(0, 0, 0, 4, 16, 4)),
        POST_RIGHT(box(12, 0, 0, 16, 16, 4)),
        CASEMENT_HEAD_LH(wing(0, 3, true, true)),
        CASEMENT_HEAD_RH(wing(0, 3, false, true)),
        ROMAN_HEAD_LH(wing(0, 3.75, true, true)),
        ROMAN_HEAD_RH(wing(0, 3.75, false, true)),
        ROMAN_LH(wing(0, 3.75, true, false)),
        ROMAN_RH(wing(0, 3.75, false, false)),
        FAN_HEAD_LH(wing(1.65, 2.75, true, true)),
        FAN_HEAD_RH(wing(1.65, 2.75, false, true)),
        FAN_LH(wing(1.65, 2.75, true, false)),
        FAN_RH(wing(1.65, 2.75, false, false)),
        EMPTY(VoxelShapes.empty());

        private final VoxelShape[] rotations = new VoxelShape[4];
        private final VoxelShape[] withSill = new VoxelShape[4];
        private final VoxelShape[] outward = new VoxelShape[4];
        private final VoxelShape[] inward = new VoxelShape[4];
        private final VoxelShape[][] casementSills = new VoxelShape[Style.values().length][];

        Shape(VoxelShape north) {
            rotations[0] = north;
            for (int i = 1; i < 4; i++) rotations[i] = turn(rotations[i - 1]);
        }

        static {
            for (Shape shape : values()) {
                int corner = shape.corner();
                shape.withSill[0] = VoxelShapes.union(shape.north(), sill(corner, 0, 4, 0, 1.5));
                shape.outward[0] = VoxelShapes.union(shape.withSill[0], sill(corner, -2.25, 0, -.875, .75));
                shape.inward[0] = VoxelShapes.union(shape.withSill[0], sill(corner, 4, 6.25, -.875, .75));
                for (int i = 1; i < 4; i++) {
                    shape.withSill[i] = turn(shape.withSill[i - 1]);
                    shape.outward[i] = turn(shape.outward[i - 1]);
                    shape.inward[i] = turn(shape.inward[i - 1]);
                }
            }
            cacheCasementSills(Style.MODERN, 2.27, LEAF_LH, LEAF_RH);
            cacheCasementSills(Style.ROMANESQUE, 2.40, ROMAN_LH, ROMAN_RH);
            cacheCasementSills(Style.BYZANTINE, 2.29, FAN_LH, FAN_RH);
        }

        private int corner() {
            return this == TURN_LEFT || this == POST_LEFT ? 3 : this == TURN_RIGHT || this == POST_RIGHT ? 1 : 0;
        }

        // Only these eight silhouettes can reach a casement's bottom row.
        // The projecting nose is selectable, while collision retains just the threshold.
        private static void cacheCasementSills(Style style, double reach, Shape left, Shape right) {
            for (Shape shape : new Shape[]{FRAME, TURN_LEFT, TURN_RIGHT, POST_LEFT, POST_RIGHT, EMPTY, left, right}) {
                VoxelShape[] picks = new VoxelShape[8];
                picks[0] = VoxelShapes.union(shape.withSill[0], sill(shape.corner(), -reach, 0, 0, 1.5));
                picks[4] = VoxelShapes.union(shape.withSill[0], sill(shape.corner(), 4, 4 + reach, 0, 1.5));
                for (int i = 1; i < 4; i++) {
                    picks[i] = turn(picks[i - 1]);
                    picks[4 + i] = turn(picks[3 + i]);
                }
                shape.casementSills[style.ordinal()] = picks;
            }
        }

        VoxelShape north() { return rotations[0]; }

        private static VoxelShape wing(double jamb, double depth, boolean left, boolean head) {
            double x = left ? 16 - jamb - depth : jamb;
            VoxelShape leaf = box(x, 0, 0, x + depth, head ? .85 : 16, 16 - jamb);
            if (head) return VoxelShapes.union(FRAME.north(), leaf);
            if (jamb == 0) return leaf;
            double base = left ? 16 - jamb : 0;
            return VoxelShapes.union(leaf, box(base, 0, 0, base + jamb, 16, 4));
        }

        private static VoxelShape sill(int corner, double z0, double z1, double y0, double y1) {
            VoxelShape primary = box(0, y0, z0, 16, y1, z1);
            if (corner == 0) return primary;
            VoxelShape secondary = primary;
            for (int i = 0; i < corner; i++) secondary = turn(secondary);
            return VoxelShapes.union(primary, secondary);
        }

        private static VoxelShape box(double x0, double y0, double z0, double x1, double y1, double z1) {
            return Block.createCuboidShape(x0, y0, z0, x1, y1, z1);
        }

        private static VoxelShape turn(VoxelShape shape) {
            VoxelShape[] result = {VoxelShapes.empty()};
            shape.forEachBox((x0, y0, z0, x1, y1, z1) -> result[0] = VoxelShapes.union(result[0],
                    VoxelShapes.cuboid(1 - z1, y0, x0, 1 - z0, y1, x1)));
            return result[0];
        }

        static Shape frame(BlockState state) {
            return switch (state.get(JOIN)) {
                case CORNER_LEFT -> TURN_LEFT;
                case CORNER_RIGHT -> TURN_RIGHT;
                default -> FRAME;
            };
        }

        static Shape select(BlockState state, Layout row) {
            if (!state.get(OPEN)) return frame(state);
            if (state.getBlock() instanceof CasementWindowBlock window) {
                Wing wing = row.top() ? row.topRail() : row.wing();
                if (wing != Wing.NONE) {
                    boolean left = wing == Wing.LH;
                    return switch (window.style()) {
                        case MODERN -> row.top() ? left ? CASEMENT_HEAD_LH : CASEMENT_HEAD_RH
                                : left ? LEAF_LH : LEAF_RH;
                        case ROMANESQUE -> row.top() ? left ? ROMAN_HEAD_LH : ROMAN_HEAD_RH
                                : left ? ROMAN_LH : ROMAN_RH;
                        case BYZANTINE -> row.top() ? left ? FAN_HEAD_LH : FAN_HEAD_RH
                                : left ? FAN_LH : FAN_RH;
                    };
                }
            }
            if (row.top()) return switch (row.topRail()) {
                case LH -> HEAD_LH;
                case RH -> HEAD_RH;
                case NONE -> frame(state);
            };
            return switch (state.get(JOIN)) {
                case CORNER_LEFT -> POST_LEFT;
                case CORNER_RIGHT -> POST_RIGHT;
                default -> switch (row.wing()) {
                    case LH -> row.single() ? SINGLE_LH : LEAF_LH;
                    case RH -> row.single() ? SINGLE_RH : LEAF_RH;
                    case NONE -> EMPTY;
                };
            };
        }
    }

    private static int rotation(BlockState state) {
        return (state.get(FACING).getHorizontal() + 2) & 3;
    }

    @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        if (!state.get(OPEN)) return Shape.frame(state).rotations[rotation(state)];
        Layout row = layout(state, world, pos);
        Shape shape = Shape.select(state, row);
        return (row.bottom() && state.get(SILL_SIDE) != SillSide.NONE ? shape.withSill : shape.rotations)[rotation(state)];
    }

    @Override public VoxelShape getOutlineShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
        Layout row = layout(state, world, pos);
        Shape shape = Shape.select(state, row);
        int index = rotation(state);
        if (row.bottom() && state.get(SILL_SIDE) != SillSide.NONE) {
            boolean inward = state.get(SILL_SIDE) == SillSide.INWARD;
            if (state.getBlock() instanceof CasementWindowBlock window)
                return shape.casementSills[window.style().ordinal()][index + (inward ? 4 : 0)];
            return (inward ? shape.inward : shape.outward)[index];
        }
        // Even with no glass or collision, the run can still be closed from its centre.
        return (shape == Shape.EMPTY ? Shape.FRAME : shape).rotations[index];
    }

    @Override public VoxelShape getCullingShape(BlockState state, BlockView world, BlockPos pos) {
        // Vanilla may cache culling by state alone. An open centre can be empty.
        return state.get(OPEN) ? VoxelShapes.empty() : Shape.frame(state).rotations[rotation(state)];
    }
}
