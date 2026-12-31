package com.oliver.erydon.block;

import com.oliver.erydon.block.WindowFrenchGeorgianBlock.SillSide;
import com.oliver.erydon.client.model.GothicWindowRenderingLaunchChecks;
import com.oliver.erydon.util.ClusterRecalcSafety;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.item.AutomaticItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;

import static com.oliver.erydon.block.WindowGothicBlock.*;

public final class WindowGothicLaunchChecks {
    private WindowGothicLaunchChecks() {}

    public static void run() throws Exception {
        var block = Registry.register(Registries.BLOCK, new Identifier("erydon", "gothic_window_layout_test"),
                new WindowGothicBlock(AbstractBlock.Settings.create().nonOpaque().dynamicBounds()));
        var states = block.getStateManager().getStates();
        require(states.size() == 288, "Unexpected Gothic state count");
        for (var state : states) {
            var saved = NbtHelper.fromBlockState(state);
            require(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), saved) == state,
                    "Gothic window NBT failed to round-trip");
            for (var mirror : BlockMirror.values()) {
                var reflected = block.mirror(state, mirror);
                require(block.mirror(reflected, mirror) == state, "Mirror changed the original window");
                if (secondaryFacing(state) != null) {
                    require(secondaryFacing(reflected) == mirror.apply(secondaryFacing(state)), "Wrong mirrored corner");
                }
            }
            require(block.rotate(block.rotate(state, BlockRotation.CLOCKWISE_90),
                    BlockRotation.COUNTERCLOCKWISE_90) == state, "Rotation changed window");
            require(layout(state, null, null).topRail() == Wing.NONE, "Detached window has a floating rail");
        }
        for (Direction face : Direction.Type.HORIZONTAL) {
            for (Join join : Join.values()) {
                exercise(block, block.getDefaultState().with(FACING, face).with(JOIN, join).with(OPEN, true));
            }
            placement(block, face);
        }
        cluster(block);
        GothicWindowRenderingLaunchChecks.run(block);
        System.out.println("ERYDON_GOTHIC_WINDOW_OK states=288 facings=4 joins=4 steppedRails=both cluster=turn");
    }

    private static void exercise(WindowGothicBlock block, BlockState state) throws Exception {
        var world = WindowFrenchGeorgianLaunchProbe.world();
        BlockPos p = new BlockPos(15, 64, 15);
        Direction face = state.get(FACING);
        Direction right = face.rotateYClockwise();
        boolean corner = secondaryFacing(state) != null;
        world.states.put(p, state);
        require(layout(state, world, p).top() && layout(state, world, p).bottom(), "Missing isolated head");
        require(layout(state, world, p).topRail() == Wing.NONE, "A single head has an open rail");
        world.states.put(p.down(), state);
        world.states.put(p.down(2), state);
        for (int sides = 0; sides < 4; sides++) {
            for (int sign : new int[]{-1, 1}) {
                BlockPos other = p.down().offset(right, sign);
                if ((sides & (sign == -1 ? 1 : 2)) == 0) world.states.remove(other);
                else world.states.put(other, state.with(JOIN, Join.HINGE_LEFT));
            }
            Wing wing = corner || sides == 3 ? Wing.NONE
                    : sides == 1 ? Wing.LH : sides == 2 ? Wing.RH
                    : state.get(JOIN) == Join.HINGE_LEFT ? Wing.LH : Wing.RH;
            Layout head = layout(state, world, p), leaf = layout(state, world, p.down());
            require(head.top() && !head.bottom() && head.wing() == Wing.NONE && head.topRail() == wing,
                    "Head must follow the panel directly below it");
            require(!leaf.top() && !leaf.bottom() && leaf.wing() == wing && leaf.topRail() == Wing.NONE,
                    "Unexpected moving panel");
            VoxelShape cap = block.getCollisionShape(state, world, p, ShapeContext.absent());
            VoxelShape middle = block.getCollisionShape(state, world, p.down(), ShapeContext.absent());
            require(cap == block.getCollisionShape(state, world, p, ShapeContext.absent()), "Rebuilt cap shape");
            require(contains(cap, face, 8, 4, 2), "Open head is missing its fixed plane");
            if (wing != Wing.NONE) {
                double x = wing == Wing.LH ? 14.5 : 1.5;
                require(contains(cap, face, x, 1, 12) && !contains(cap, face, x, 2, 12)
                        && contains(middle, face, x, 8, 12), "Turned leaf and top rail disagree");
            } else if (!corner) {
                require(middle.isEmpty() && !block.getOutlineShape(state, world, p.down(), ShapeContext.absent()).isEmpty(),
                        "An open centre must be passable and selectable");
                require(block.getCullingShape(state, world, p.down()).isEmpty(), "Open centre hides its neighbour");
            } else {
                require(contains(middle, face, secondaryFacing(state) == right ? 14 : 2, 8, 2)
                        && !contains(middle, face, 8, 8, 2), "Open corner must keep just its post");
            }
        }
        BlockPos foot = p.down(2);
        require(contains(block.getCollisionShape(state, world, foot, ShapeContext.absent()), face, 8, .5, 2),
                "Missing threshold");
        require(!contains(block.getCollisionShape(state.with(SILL_SIDE, SillSide.NONE), world, foot,
                ShapeContext.absent()), face, 8, .5, 2), "No-sill opening has an obstruction");
        var sill = block.getOutlineShape(state, world, foot, ShapeContext.absent());
        require(contains(sill, face, 8, .2, -1) && contains(sill, face, 8, -.85, -2.24)
                && !contains(sill, face, 8, .8, -1), "Gothic sill outline changed");
    }

    private static void placement(WindowGothicBlock block, Direction face) throws Exception {
        var world = WindowFrenchGeorgianLaunchProbe.world();
        var p = new BlockPos(15, 64, 15);
        var state = block.getDefaultState().with(FACING, face).with(JOIN, Join.HINGE_RIGHT)
                .with(GLASS, WindowArchBlock.Glass.TWO_WAY).with(OPEN, true).with(SILL_SIDE, SillSide.INWARD);
        world.states.put(p, state);
        Direction right = face.rotateYClockwise();
        for (Direction d : new Direction[]{right, Direction.UP}) {
            var ctx = new AutomaticItemPlacementContext(world, p.offset(d), face.getOpposite(), new ItemStack(Items.STONE), d);
            require(block.getPlacementState(ctx) == state, "An extension did not inherit its settings");
        }
        var corner = new AutomaticItemPlacementContext(world, p, right.getOpposite(), new ItemStack(Items.STONE), right);
        require(block.getPlacementState(corner) == state.with(JOIN, Join.CORNER_RIGHT), "Turn rejected on a free end");
        world.states.put(p.offset(right), state);
        require(block.getPlacementState(corner) == null, "Interior T junction allowed");
    }

    private static void cluster(WindowGothicBlock block) throws Exception {
        var world = WindowFrenchGeorgianLaunchProbe.world();
        var p = new BlockPos(15, 64, 15);
        var plain = block.getDefaultState();
        var turn = plain.with(JOIN, Join.CORNER_RIGHT);
        var changed = turn.with(OPEN, true).with(SILL_SIDE, SillSide.NONE).with(GLASS, WindowArchBlock.Glass.TWO_WAY);
        world.states.put(p, changed);
        world.states.put(p.west(), plain);
        world.states.put(p.south(), plain.with(FACING, Direction.EAST));
        world.states.put(p.south().up(), plain.with(FACING, Direction.EAST));
        world.states.put(p.north(), plain);
        block.onBlockAdded(changed, world, p, turn, true);
        for (var q : new BlockPos[]{p.west(), p.south(), p.south().up()}) {
            BlockState s = world.getBlockState(q);
            require(s.get(OPEN) && s.get(SILL_SIDE) == SillSide.NONE && s.get(GLASS) == WindowArchBlock.Glass.TWO_WAY,
                    "Connected control failed through corner");
        }
        require(world.getBlockState(p.north()) == plain, "Parallel window behind the turn was changed");
        world.states.put(p.west(), plain);
        var result = ClusterRecalcSafety.run(world, () -> block.recalcCluster(world, p));
        require(result.recalculated() && result.positions().size() == 4 && world.getBlockState(p.west()).get(OPEN),
                "Cluster recalc missed an arm");
    }

    static boolean contains(VoxelShape shape, Direction face, double x, double y, double z) {
        for (int i = 0; i < ((face.getHorizontal() + 2) & 3); i++) {
            double next = 16 - z;
            z = x;
            x = next;
        }
        for (var box : shape.getBoundingBoxes()) if (box.contains(x / 16, y / 16, z / 16)) return true;
        return false;
    }

    private static void require(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }
}
