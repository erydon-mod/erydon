package com.oliver.erydon.block;

import com.oliver.erydon.client.model.GeorgianWindowRenderingLaunchChecks;
import com.oliver.erydon.state.ClusterManualLockState;
import com.oliver.erydon.state.AuthoredBlockSettings;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.DoorHinge;
import net.minecraft.item.AutomaticItemPlacementContext;
import net.minecraft.item.ItemStack;
import net.minecraft.item.Items;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Property;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Identifier;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.PersistentStateManager;

import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.Set;

import static com.oliver.erydon.block.WindowFrenchGeorgianBlock.*;

/** Real persisted states, placement reflow and collision without a game window or save. */
public final class WindowFrenchGeorgianLaunchProbe implements PreLaunchEntrypoint {
    @Override public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            run();
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace();
            System.exit(1);
        }
    }

    public static void run() throws Exception {
        var block = Registry.register(Registries.BLOCK, new Identifier("erydon", "aganite_window_french_georgian"),
                new WindowFrenchGeorgianBlock(AbstractBlock.Settings.create().nonOpaque().dynamicBounds()));
        int legacyStates = states(block);
        GeorgianWindowMigrationChecks.run();
        int layouts = layouts(block);
        cornerAttachment(block);
        layerAlignment(block);
        WindowDebugControlsLaunchChecks.run(block);
        sillInheritance(block);
        WindowNoSillLaunchChecks.run();
        GeorgianWindowRenderingLaunchChecks.run(block);
        WindowGothicLaunchChecks.run();
        CasementWindowLaunchChecks.run();
        System.out.println("ERYDON_GEORGIAN_WINDOWS_OK states=" + block.getStateManager().getStates().size()
                + " oldStates=" + legacyStates + " layouts=" + layouts
                + " independentKeys=preserved closedStraightCollision=single openClusterCentres=clear cornerOpenings=clear clusterSync=preserved cornerAttachment=runEnds sillSide=legacyDefault+clusterSync+placementInheritance+none");
    }

    private static void layerAlignment(WindowFrenchGeorgianBlock block) throws Exception {
        BlockState vertical = new LayerVerticalBlock(AbstractBlock.Settings.copy(Blocks.STONE)).getDefaultState();
        BlockState translucent = new LayerVerticalTranslucentBlock(AbstractBlock.Settings.copy(Blocks.GLASS)).getDefaultState();
        BlockState multiface = new LayerMultifaceBlock(AbstractBlock.Settings.copy(Blocks.STONE)).getDefaultState();
        BlockPos support = new BlockPos(15, 64, 15);
        int placements = 0;
        for (Direction facing : Direction.Type.HORIZONTAL) {
            var face = switch (facing) {
                case NORTH -> LayerMultifaceBlock.NORTH;
                case SOUTH -> LayerMultifaceBlock.SOUTH;
                case EAST -> LayerMultifaceBlock.EAST;
                default -> LayerMultifaceBlock.WEST;
            };
            BlockState[] layers = {
                    vertical.with(LayerVerticalBlock.FACING, facing),
                    translucent.with(LayerVerticalBlock.FACING, facing),
                    multiface.with(face, true)
            };
            for (BlockState base : layers) for (Direction side : Direction.values()) {
                if (side.getAxis() == facing.getAxis()) continue;
                TestWorld world = world();
                BlockState layer = base.with(LayerVerticalBlock.LAYERS, 2);
                world.states.put(support, layer);
                BlockPos owner = support.offset(side);
                var context = new AutomaticItemPlacementContext(world, owner, side.getOpposite(),
                        new ItemStack(Items.STONE), side);
                BlockState placed = block.getPlacementState(context);
                require(placed != null && placed.get(FACING) == facing, "Window did not inherit its 2/8 layer plane");
                var layerShape = layer.getCollisionShape(world, support);
                same(layerShape, collision(block, placed), "Closed window and 2/8 layer collision planes differ");
                same(layerShape, block.getCullingShape(placed, world, owner), "Culling plane extends past the adjoining layer");
                if (side.getAxis().isHorizontal()) {
                    world.states.put(support, base.with(LayerVerticalBlock.LAYERS, 3));
                    require(block.getPlacementState(context).get(FACING) == side,
                            "A different layer thickness changed ordinary face placement");
                }
                placements++;
            }
        }
        System.out.println("ERYDON_GEORGIAN_WINDOW_LAYER_ALIGNMENT_OK placements=" + placements + " depth=2/8 facings=4");
    }

    private static void cornerAttachment(WindowFrenchGeorgianBlock block) throws Exception {
        for (Direction facing : Direction.Type.HORIZONTAL) {
            TestWorld world = world();
            Direction right = facing.rotateYClockwise();
            for (Piece legacy : Piece.values()) {
                BlockState state = loadLegacy(block.getDefaultState().with(FACING, facing), legacy, true);
                for (int x = -1; x <= 1; x++) world.states.put(BlockPos.ORIGIN.offset(right, x), state);
                for (Corner corner : new Corner[]{Corner.LEFT, Corner.RIGHT}) {
                    Direction secondary = corner.secondaryFacing(facing);
                    var middle = new AutomaticItemPlacementContext(world, BlockPos.ORIGIN,
                            secondary.getOpposite(), new ItemStack(Items.STONE), secondary);
                    require(block.getPlacementState(middle) == null, "A one-wide column permitted an interior T junction");
                    BlockPos end = BlockPos.ORIGIN.offset(secondary);
                    var exterior = new AutomaticItemPlacementContext(world, end,
                            secondary.getOpposite(), new ItemStack(Items.STONE), secondary);
                    BlockState placed = block.getPlacementState(exterior);
                    require(placed != null && placed.get(CORNER) == corner, "A real run end rejected a corner attachment");
                }
            }
        }
    }

    private static int states(WindowFrenchGeorgianBlock block) throws Exception {
        require(Piece.values().length == 8, "Published piece schema changed");
        require(SillSide.values().length == 3 && block.getDefaultState().get(SILL_SIDE) == SillSide.OUTWARD,
                "The new sill side must default to the published outward appearance");
        require(block.getStateManager().getStates().size() == 432, "Row geometry should not multiply persisted states");
        TestWorld world = world();
        BlockPos pos = new BlockPos(15, 64, 15);
        int checked = 0;
        for (BlockState state : block.getStateManager().getStates()) {
            require(layout(state, null, null).equals(layout(Piece.UPPER_SINGLE, true)), "Wrong detached window layout");
            for (Piece piece : Piece.values()) for (boolean bottom : new boolean[]{false, true}) {
                BlockState loaded = loadLegacy(state, piece, bottom);
                var saved = NbtHelper.fromBlockState(loaded);
                var properties = saved.getCompound("Properties");
                require(properties.getKeys().equals(Set.of("facing", "open", "hinge", "glass", "corner", "sill_side")),
                        "Unexpected compact window keys");
                require(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), saved) == state,
                        "A compact window lost independent values on reload");
                checkShapes(block, world, pos, loaded, piece, bottom);
                checked++;
            }
        }
        require(checked == 6912, "Legacy state combinations missing");
        return checked;
    }

    private static BlockState loadLegacy(BlockState state, Piece piece, boolean bottom) {
        // Spell out the historic palette entry independently of the current state manager.
        NbtCompound saved = new NbtCompound();
        saved.putString("Name", "erydon:aganite_window_french_georgian");
        NbtCompound properties = new NbtCompound();
        saved.put("Properties", properties);
        properties.putString("piece", piece.name().toLowerCase(Locale.ROOT));
        properties.putString("sill", Boolean.toString(bottom));
        properties.putString("facing", state.get(FACING).name().toLowerCase(Locale.ROOT));
        properties.putString("open", Boolean.toString(state.get(OPEN)));
        properties.putString("hinge", state.get(HINGE).name().toLowerCase(Locale.ROOT));
        properties.putString("glass", state.get(GLASS).name().toLowerCase(Locale.ROOT));
        properties.putString("corner", state.get(CORNER).name().toLowerCase(Locale.ROOT));
        properties.putString("sill_side", state.get(SILL_SIDE).name().toLowerCase(Locale.ROOT));
        BlockState loaded = NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), saved);
        require(loaded == state, "An old window lost independent values");
        if (state.get(SILL_SIDE) == SillSide.OUTWARD) {
            properties.remove("sill_side");
            require(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), saved) == state,
                    "A published state without sill_side no longer loads as outward");
        }
        return loaded;
    }

    private static Layout resolved(TestWorld world, BlockPos pos) {
        return layout(world.getBlockState(pos), world, pos);
    }

    private static void arrange(TestWorld world, BlockPos pos, BlockState state, Piece piece, boolean bottom) {
        world.states.clear();
        world.states.put(pos, state);
        BlockState neighbour = state.with(CORNER, Corner.NONE);
        if (!bottom) world.states.put(pos.down(), neighbour);
        if (piece.single() == Piece.LOWER_SINGLE) world.states.put(pos.up(), neighbour);
        Direction right = state.get(FACING).rotateYClockwise();
        if (piece == Piece.UPPER_MULTI_LH || piece == Piece.LOWER_MULTI_LH
                || piece == Piece.UPPER_MULTI_MID || piece == Piece.LOWER_MULTI_MID)
            world.states.put(pos.offset(right.getOpposite()), neighbour);
        if (piece == Piece.UPPER_MULTI_RH || piece == Piece.LOWER_MULTI_RH
                || piece == Piece.UPPER_MULTI_MID || piece == Piece.LOWER_MULTI_MID)
            world.states.put(pos.offset(right), neighbour);
    }

    private static VoxelShape collision(TestWorld world, BlockPos pos) {
        return world.getBlockState(pos).getCollisionShape(world, pos);
    }

    private static void checkShapes(WindowFrenchGeorgianBlock block, TestWorld world, BlockPos pos,
                                    BlockState state, Piece piece, boolean bottom) {
        arrange(world, pos, state, piece, bottom);
        Layout actual = resolved(world, pos);
        require(actual.equals(layout(piece, bottom)), "Real neighbours did not produce the expected window layout");
        Piece expected = state.get(CORNER) == Corner.NONE && !state.get(OPEN)
                ? piece.single() : piece;
        require(primaryPiece(state, actual) == expected, "Wrong effective primary piece");
        require(renderLayout(state, world, pos).equals(layout(expected, bottom)), "Wrong visible row");
        if (secondaryFacing(state) != null)
            require(cornerPiece(state, actual) == state.get(CORNER).pieceFor(piece, state.get(OPEN)),
                    "Wrong effective corner piece");
        require(hasSill(state, actual) == expectedSillVisible(state, bottom), "Sill visibility ignored the saved none/row controls");
        VoxelShape shape = collision(world, pos);
        VoxelShape selection = state.getOutlineShape(world, pos);
        if (shape.isEmpty()) require(!selection.isEmpty(), "Empty French sash lost its closing target");
        else same(selection, shape, "French sash targeting missed its open leaves, rails or sill");
        require(state.getRaycastShape(world, pos).isEmpty(),
                "French sash added a redundant ray-face override");
        arrange(world, pos, state.with(SILL_SIDE, SillSide.OUTWARD), piece, false);
        VoxelShape frameOnly = collision(world, pos);
        arrange(world, pos, state, piece, bottom);
        VoxelShape expectedShape = frameOnly;
        if (expectedSillVisible(state, bottom)) {
            expectedShape = VoxelShapes.combine(expectedShape, expectedSill(state.get(FACING)), BooleanBiFunction.OR);
            if (secondaryFacing(state) != null) expectedShape = VoxelShapes.combine(expectedShape,
                    expectedSill(secondaryFacing(state)), BooleanBiFunction.OR);
        }
        expectedShape = VoxelShapes.combine(expectedShape, expectedRail(state, piece, bottom), BooleanBiFunction.OR);
        same(expectedShape, shape, "Changing sill side changed collision outside the sill/rail or lost a corner arm");
        if (bottom && !state.get(OPEN) && state.get(SILL_SIDE) == SillSide.NONE) {
            require(contains(shape, rotate(.5, 1 / 16.0, 1 / 16.0, state.get(FACING))),
                    "Closed bottom sash rail has no collision");
            require(shape == collision(world, pos), "Closed bottom collision was rebuilt per query");
        }
        if (bottom && state.get(OPEN) && state.get(CORNER) == Corner.NONE) {
            VoxelShape sash = expectedRail(state, piece, bottom);
            if (!sash.isEmpty()) {
                boolean left = piece == Piece.LOWER_SINGLE || piece == Piece.UPPER_SINGLE
                        ? state.get(HINGE) == DoorHinge.LEFT
                        : piece == Piece.LOWER_MULTI_LH || piece == Piece.UPPER_MULTI_LH;
                require(contains(shape, rotate((left ? 13.1 : 2.9) / 16, .5 / 16, .5, state.get(FACING))),
                        "Moving sash bottom rail has no collision at its actual opened frame");
            }
            if (state.get(SILL_SIDE) == SillSide.NONE && piece.single() == Piece.LOWER_SINGLE)
                require(!contains(shape, rotate(.5, .5 / 16, 1.5 / 16, state.get(FACING))),
                        "Invented threshold collision still crosses the open lower window");
            require(shape == collision(world, pos), "Sash bottom collision was rebuilt per query");
        }
        if (state.get(CORNER) == Corner.NONE) {
            if (!state.get(OPEN)) {
                arrange(world, pos, state, piece.single(), bottom);
                same(shape, collision(world, pos),
                        "Closed straight collision differs from the authored one-wide window");
            } else {
                // A wide cluster opens only at the ends. Its centre must be traversable,
                // even when the wholly empty centre retains a selection plane.
                Direction facing = state.get(FACING);
                if (piece == Piece.LOWER_MULTI_MID) {
                    if (!bottom) require(shape.isEmpty(), "Open lower centre retained collision");
                    else require(shape.getBoundingBoxes().stream().allMatch(box -> box.maxY <=
                                    (state.get(SILL_SIDE) == SillSide.NONE ? .062501 : .031251)),
                            "Open lower centre retained collision above the sill");
                }
                if (piece == Piece.LOWER_MULTI_MID || piece == Piece.UPPER_MULTI_MID) {
                    require(!contains(shape, rotate(.0625, .125, .75, facing))
                                    && !contains(shape, rotate(.9375, .125, .75, facing)),
                            "An open centre retained a side wing's collision");
                } else if (piece == Piece.LOWER_MULTI_LH || piece == Piece.LOWER_MULTI_RH) {
                    double wingX = piece == Piece.LOWER_MULTI_LH ? .9375 : .0625;
                    require(contains(shape, rotate(wingX, .5, .75, facing)), "An open outer wing lost collision");
                }
            }
        } else if (!state.get(OPEN)) {
            BlockState straight = state.with(CORNER, Corner.NONE);
            arrange(world, pos, straight, piece.single(), bottom);
            VoxelShape first = collision(world, pos);
            arrange(world, pos, straight.with(FACING, secondaryFacing(state)), piece.single(), bottom);
            VoxelShape second = collision(world, pos);
            VoxelShape cornerExpected = VoxelShapes.combine(first, second, BooleanBiFunction.OR);
            same(shape, cornerExpected, "Closed corner collision differs from its two one-wide panels");
        } else {
            require(shape == collision(world, pos), "Open corner collision was rebuilt per query");
            Direction facing = state.get(FACING);
            // Probe above the sill and below the fixed fanlight, away from either end jamb.
            double[] front = rotate(.5, .125, .0625, facing);
            double[] side = rotate(state.get(CORNER) == Corner.LEFT ? .0625 : .9375, .125, .5, facing);
            require(!contains(shape, front) && !contains(shape, side), "An invisible hinged leaf blocks a corner opening");
            double[] post = rotate(state.get(CORNER) == Corner.LEFT ? .125 : .875, .5, .125, facing);
            require(contains(shape, post), "Fixed corner mullion has no collision");
            if (piece.single() == Piece.UPPER_SINGLE) {
                require(contains(shape, rotate(.5, .9, .0625, facing)), "Fixed upper fanlight lost collision");
                for (Direction arm : new Direction[]{facing, secondaryFacing(state)}) {
                    for (double x : new double[]{.05, .95}) {
                        double[] point = rotate(x, .2, .0625, arm);
                        boolean insidePost = Math.abs(point[0] - post[0]) < .125
                                && Math.abs(point[2] - post[2]) < .125;
                        require(contains(shape, point) == insidePost, "Open corner retained an invisible outer jamb");
                    }
                }
            }
        }
        arrange(world, pos, state, piece, bottom);
        Map<BlockPos, BlockState> original = Map.copyOf(world.states);
        Direction right = state.get(FACING).rotateYClockwise();
        boolean hadLeft = original.containsKey(pos.offset(right.getOpposite()));
        boolean hadRight = original.containsKey(pos.offset(right));
        for (BlockMirror mirror : BlockMirror.values()) {
            BlockState mirrored = block.mirror(state, mirror);
            require(block.mirror(mirrored, mirror) == state, "Mirroring is not reversible");
            require(mirrored.get(FACING) == mirror.apply(state.get(FACING)), "Wrong mirrored facing");
            require(mirrored.get(SILL_SIDE) == state.get(SILL_SIDE), "Mirroring changed inward/outward sill selection");
            world.states.clear();
            world.states.put(pos, mirrored);
            for (Direction direction : Direction.values()) {
                BlockState neighbour = original.get(pos.offset(direction));
                if (neighbour != null) world.states.put(pos.offset(mirror.apply(direction)), block.mirror(neighbour, mirror));
            }
            Piece expectedMirror = mirror == BlockMirror.NONE ? piece
                    : rowPiece(piece.single() == Piece.UPPER_SINGLE, hadRight, hadLeft);
            require(resolved(world, pos).equals(layout(expectedMirror, bottom)), "Wrong mirrored window layout");
        }
        for (BlockRotation rotation : BlockRotation.values()) {
            require(block.rotate(state, rotation) == state.with(FACING, rotation.rotate(state.get(FACING))),
                    "Rotation changed an independent window setting");
        }
    }

    private static int layouts(WindowFrenchGeorgianBlock block) throws Exception {
        int checked = 0;
        for (Direction facing : Direction.Type.HORIZONTAL) {
            for (int[] heights : new int[][]{{1}, {3}, {3, 3}, {3, 3, 3}, {3, 3, 3, 3, 3}, {2, 4, 3, 4, 2}}) {
                TestWorld world = world();
                Direction right = facing.rotateYClockwise();
                BlockPos anchor = new BlockPos(0, 64, 0);
                for (int column = 0; column < heights.length; column++) for (int y = 0; y < heights[column]; y++) {
                    BlockPos pos = anchor.offset(right, column).up(y);
                    // Start from 1.5.44-style independent SINGLE columns, including a
                    // previously open save. The end pieces must follow the current neighbours.
                    Piece piece = y == heights[column] - 1 ? Piece.UPPER_SINGLE : Piece.LOWER_SINGLE;
                    BlockState state = block.getDefaultState().with(FACING, facing).with(OPEN, true)
                            .with(HINGE, column % 2 == 0 ? DoorHinge.LEFT : DoorHinge.RIGHT)
                            .with(SILL_SIDE, column % 2 == 0 ? SillSide.INWARD : SillSide.OUTWARD);
                    world.states.put(pos, loadLegacy(state, piece, y == 0));
                }
                Set<BlockPos> positions = Set.copyOf(world.states.keySet());
                assertAutoColumns(world, positions, facing);
                require(block.recalcCluster(world, anchor).recalculated(), "Straight cluster did not recalculate");
                require(world.states.keySet().equals(positions), "Layout created/deleted a block");
                assertAutoColumns(world, positions, facing);
                for (int column = 0; column < heights.length; column++) for (int y = 0; y < heights[column]; y++) {
                    BlockState actual = world.getBlockState(anchor.offset(right, column).up(y));
                    require(actual.get(HINGE) == (column % 2 == 0 ? DoorHinge.LEFT : DoorHinge.RIGHT),
                            "Adjacent columns lost their hinges");
                    require(actual.get(SILL_SIDE) == (column % 2 == 0 ? SillSide.INWARD : SillSide.OUTWARD),
                            "Column reflow reset the selected sill side");
                }
                sync(block, world, anchor);
                checked++;
            }
            for (Corner corner : new Corner[]{Corner.LEFT, Corner.RIGHT}) {
                TestWorld world = world();
                BlockPos owner = new BlockPos(0, 64, 0);
                Direction run = corner == Corner.LEFT ? facing.rotateYClockwise() : facing.rotateYCounterclockwise();
                Direction secondary = corner.secondaryFacing(facing);
                for (int x = 0; x < 3; x++) for (int y = 0; y < 3; y++) {
                    world.states.put(owner.offset(run, x).up(y), block.getDefaultState().with(FACING, facing)
                            .with(CORNER, x == 0 ? corner : Corner.NONE));
                    if (x > 0) world.states.put(owner.offset(facing.getOpposite(), x).up(y),
                            block.getDefaultState().with(FACING, secondary));
                }
                Set<BlockPos> positions = Set.copyOf(world.states.keySet());
                require(block.recalcCluster(world, owner).recalculated(), "Corner cluster did not recalculate");
                require(world.states.keySet().equals(positions), "Corner reflow created/deleted a block");
                for (int y = 0; y < 3; y++) {
                    Piece expected = corner == Corner.LEFT
                            ? (y == 2 ? Piece.UPPER_MULTI_RH : Piece.LOWER_MULTI_RH)
                            : (y == 2 ? Piece.UPPER_MULTI_LH : Piece.LOWER_MULTI_LH);
                    require(resolved(world, owner.up(y)).equals(layout(expected, y == 0)), "Closed corner lost its existing end piece");
                    for (Direction plane : new Direction[]{facing, secondary}) {
                        Direction extension = plane == facing ? run : facing.getOpposite();
                        Piece middle = y == 2 ? Piece.UPPER_MULTI_MID : Piece.LOWER_MULTI_MID;
                        require(resolved(world, owner.offset(extension).up(y)).equals(layout(middle, y == 0)),
                                "A corner arm retained an interior opening wing");
                        BlockPos end = owner.offset(extension, 2).up(y);
                        Piece endPiece = rowPiece(y == 2, positions.contains(end.offset(plane.rotateYCounterclockwise())),
                                positions.contains(end.offset(plane.rotateYClockwise())));
                        require(resolved(world, end).equals(layout(endPiece, y == 0)), "A corner arm lost its outer opening wing");
                    }
                }
                sync(block, world, owner);
                checked++;

                // The corner is taller than its short primary arm. The uppermost corner
                // is a single on that row, while the two below it are connected ends.
                for (int x = 1; x < 3; x++) world.states.remove(owner.offset(run, x).up(2));
                require(block.recalcCluster(world, owner).recalculated(), "Stepped corner did not recalculate");
                for (int y = 0; y < 3; y++) {
                    Layout actual = resolved(world, owner.up(y));
                    Piece expected = y == 2 ? Piece.UPPER_SINGLE
                            : corner == Corner.LEFT ? Piece.LOWER_MULTI_RH : Piece.LOWER_MULTI_LH;
                    require(actual.equals(layout(expected, y == 0)),
                            "Stepped corner acquired an extra top or sill at " + owner.up(y) + ": " + actual);
                }
                checked++;
            }
            // Vertical holes form independent true-height columns; adjacency is row-local.
            Set<BlockPos> localHoles = Set.of(new BlockPos(0, 0, 0), new BlockPos(0, 1, 0), new BlockPos(0, 3, 0),
                    new BlockPos(1, 1, 0), new BlockPos(1, 2, 0), new BlockPos(1, 3, 0));
            TestWorld gapped = world();
            Direction right = facing.rotateYClockwise();
            for (BlockPos local : localHoles) {
                BlockPos pos = new BlockPos(0, 64, 0).offset(right, local.getX()).up(local.getY());
                gapped.states.put(pos, loadLegacy(block.getDefaultState().with(FACING, facing), Piece.LOWER_MULTI_MID, false));
            }
            Set<BlockPos> holes = Set.copyOf(gapped.states.keySet());
            Set<BlockPos> covered = new HashSet<>();
            int runs = 0;
            for (BlockPos bottom : holes) {
                if (!resolved(gapped, bottom).bottom()) continue;
                runs++;
                for (BlockPos row = bottom; ; row = row.up()) {
                    require(holes.contains(row) && covered.add(row), "Columns overlap or bridge a vertical gap");
                    if (resolved(gapped, row).piece().single() == Piece.UPPER_SINGLE) break;
                }
            }
            require(runs == 3, "Vertical gap was bridged or adjacent columns merged");
            require(covered.equals(holes), "Column partition lost or invented blocks");
            BlockPos anchor = new BlockPos(0, 64, 0);
            require(block.recalcCluster(gapped, anchor).recalculated(), "Gapped component did not recalculate");
            assertAutoColumns(gapped, holes, facing);
            sync(block, gapped, anchor);
            checked++;

            TestWorld locked = world();
            for (int x = 0; x < 3; x++) for (int y = 0; y < 3; y++) {
                locked.states.put(anchor.offset(right, x).up(y), block.getDefaultState().with(FACING, facing));
            }
            BlockPos manual = anchor.offset(right).up();
            Layout frozen = resolved(locked, manual);
            require(frozen.equals(layout(Piece.LOWER_MULTI_MID, false)), "Wrong initial manual window");
            String scope = ClusterManualLockState.WINDOW_FRENCH_GEORGIAN_SCOPE;
            ClusterManualLockState.setLocked(locked, scope, manual, true);
            BlockState original = locked.getBlockState(manual);
            require(block.recalcCluster(locked, manual).status() == ClusterRebuildableBlock.RecalcStatus.MANUAL_LOCKED,
                    "A manual seed did not report its lock");
            var recalculated = block.recalcCluster(locked, manual.down());
            require(recalculated.recalculated() && !recalculated.positions().contains(manual),
                    "Auto component crossed a manual border");
            require(locked.getBlockState(manual) == original, "Reflow overwrote a manual state");
            Set<BlockPos> automatic = new HashSet<>(locked.states.keySet());
            automatic.remove(manual);
            assertAutoColumns(locked, automatic, facing);
            sync(block, locked, anchor);
            for (Direction side : new Direction[]{right, right.getOpposite(), Direction.UP, Direction.DOWN})
                locked.states.remove(manual.offset(side));
            require(resolved(locked, manual).equals(frozen), "Removing neighbours changed a locked sash");
            locked.states.put(manual, original.with(OPEN, true));
            require(collision(locked, manual).isEmpty(), "Locked open centre gained a leaf or sill");
            require(!locked.getBlockState(manual).getOutlineShape(locked, manual).isEmpty(),
                    "Locked open centre lost its selection target");
            var copied = AuthoredBlockSettings.capture(locked, manual, locked.getBlockState(manual));
            require(copied != null && copied.getByte("layout") == frozen.code(), "Copy lost locked pane");
            int packed = AuthoredBlockSettings.packed(locked, manual);
            require(AuthoredBlockSettings.windowLayout(packed) == frozen.code(), "Client lock payload changed layout");
            ClusterManualLockState.setLocked(locked, scope, manual, false);
            require(AuthoredBlockSettings.packed(locked, manual) == 0, "Unlocked window retained a client override");
            var paste = manual.up(8);
            locked.states.put(paste, original);
            AuthoredBlockSettings.apply(locked, paste, original, copied);
            require(resolved(locked, paste) == frozen, "Pasting orphaned locked panel changed its geometry");
            require(resolved(locked, manual).equals(layout(Piece.UPPER_SINGLE, true)) && !collision(locked, manual).isEmpty(),
                    "Unlocking did not restore the current neighbours");
            checked++;
        }
        return checked;
    }

    private static void assertAutoColumns(TestWorld world, Set<BlockPos> component, Direction facing) {
        Direction right = facing.rotateYClockwise();
        for (BlockPos pos : component) {
            Layout actual = resolved(world, pos);
            boolean top = !component.contains(pos.up());
            Piece expected = rowPiece(top, component.contains(pos.offset(right.getOpposite())), component.contains(pos.offset(right)));
            require(actual.piece() == expected, "Wrong row edge/top at " + pos + ": " + actual + " expected " + expected);
            require(actual.bottom() == !component.contains(pos.down()), "Column sill is not at its own bottom");
        }
    }

    private static Piece rowPiece(boolean upper, boolean left, boolean right) {
        if (!left && !right) return upper ? Piece.UPPER_SINGLE : Piece.LOWER_SINGLE;
        if (!left) return upper ? Piece.UPPER_MULTI_RH : Piece.LOWER_MULTI_RH;
        if (!right) return upper ? Piece.UPPER_MULTI_LH : Piece.LOWER_MULTI_LH;
        return upper ? Piece.UPPER_MULTI_MID : Piece.LOWER_MULTI_MID;
    }

    private static <T extends Comparable<T>> void edit(WindowFrenchGeorgianBlock block, TestWorld world,
                                                       BlockPos anchor, Property<T> property, T value) {
        BlockState before = world.getBlockState(anchor);
        BlockState after = before.with(property, value);
        if (before == after) before = before.cycle(property);
        world.states.put(anchor, after);
        block.onBlockAdded(after, world, anchor, before, false);
        require(world.states.values().stream().allMatch(state -> state.get(property).equals(value)),
                "A " + property.getName() + " edit did not synchronize the full cluster");
    }

    private static void sync(WindowFrenchGeorgianBlock block, TestWorld world, BlockPos anchor) {
        Map<BlockPos, BlockState> original = Map.copyOf(world.states);
        Map<BlockPos, Layout> rows = new HashMap<>();
        for (BlockPos pos : original.keySet()) rows.put(pos, resolved(world, pos));
        for (SillSide side : SillSide.values()) {
            edit(block, world, anchor, SILL_SIDE, side);
            require(block.recalcCluster(world, anchor).recalculated(), "Sill-side reflow failed");
            require(world.states.values().stream().allMatch(state -> state.get(SILL_SIDE) == side),
                    "Cluster reflow reset the selected sill side");
            for (WindowArchBlock.Glass finish : WindowArchBlock.Glass.values()) {
                edit(block, world, anchor, GLASS, finish);
                for (boolean value : new boolean[]{true, false}) {
                    edit(block, world, anchor, OPEN, value);
                    for (var entry : original.entrySet()) {
                        BlockState expected = entry.getValue().with(SILL_SIDE, side).with(OPEN, value).with(GLASS, finish);
                        BlockPos pos = entry.getKey();
                        require(expected == world.getBlockState(pos) && rows.get(pos).equals(resolved(world, pos)),
                                "Sill/open/glazing synchronization changed the fanlight, sill, hinge or end placement");
                    }
                }
            }
        }
    }

    private static void sillInheritance(WindowFrenchGeorgianBlock block) throws Exception {
        BlockPos anchor = new BlockPos(0, 64, 0);
        for (Direction facing : Direction.Type.HORIZONTAL) for (SillSide side : SillSide.values()) {
            for (Corner corner : Corner.values()) {
                TestWorld world = world();
                BlockState source = block.getDefaultState().with(FACING, facing).with(CORNER, corner)
                        .with(SILL_SIDE, side).with(GLASS, WindowArchBlock.Glass.TWO_WAY).with(OPEN, true).with(HINGE, DoorHinge.RIGHT);
                world.states.put(anchor, source);
                for (Direction extension : new Direction[]{Direction.UP, facing.rotateYClockwise()}) {
                    BlockPos target = anchor.offset(extension);
                    var context = new AutomaticItemPlacementContext(world, target, facing.getOpposite(),
                            new ItemStack(Items.STONE), extension);
                    BlockState placed = block.getPlacementState(context);
                    require(placed != null && placed.get(SILL_SIDE) == side && placed.get(GLASS) == source.get(GLASS)
                                    && placed.get(OPEN) == source.get(OPEN) && placed.get(HINGE) == source.get(HINGE),
                            "An added window did not inherit sill side, glass, opening and hinge from its connected neighbour");
                }
            }
        }
    }

    private static boolean expectedSillVisible(BlockState state, boolean bottom) {
        return bottom && state.get(SILL_SIDE) != SillSide.NONE;
    }

    private static VoxelShape expectedRail(BlockState state, Piece piece, boolean bottom) {
        if (!bottom) return VoxelShapes.empty();
        if (!state.get(OPEN)) {
            if (state.get(SILL_SIDE) != SillSide.NONE) return VoxelShapes.empty();
            VoxelShape result = closedRail(state.get(FACING));
            if (secondaryFacing(state) != null) result = VoxelShapes.combine(result, closedRail(secondaryFacing(state)), BooleanBiFunction.OR);
            return result;
        }
        if (state.get(CORNER) != Corner.NONE) return VoxelShapes.empty();
        boolean left;
        if (piece == Piece.UPPER_SINGLE || piece == Piece.LOWER_SINGLE) left = state.get(HINGE) == DoorHinge.LEFT;
        else if (piece == Piece.UPPER_MULTI_LH || piece == Piece.LOWER_MULTI_LH) left = true;
        else if (piece == Piece.UPPER_MULTI_RH || piece == Piece.LOWER_MULTI_RH) left = false;
        else return VoxelShapes.empty();
        double[] first = rotate((left ? 13.032 : .048) / 16, 0, 1 / 16.0, state.get(FACING));
        double[] second = rotate((left ? 15.968 : 2.952) / 16, 1.5 / 16.0, 15 / 16.0, state.get(FACING));
        return VoxelShapes.cuboid(Math.min(first[0], second[0]), 0, Math.min(first[2], second[2]),
                Math.max(first[0], second[0]), 1.5 / 16.0, Math.max(first[2], second[2]));
    }

    private static VoxelShape closedRail(Direction facing) {
        double[] first = rotate(0, 0, 0, facing), second = rotate(1, 1.5 / 16.0, 4 / 16.0, facing);
        return VoxelShapes.cuboid(Math.min(first[0], second[0]), 0, Math.min(first[2], second[2]),
                Math.max(first[0], second[0]), 1.5 / 16.0, Math.max(first[2], second[2]));
    }

    private static VoxelShape expectedSill(Direction facing) {
        double[] first = rotate(0, 0, 0, facing), second = rotate(1, 1 / 32.0, 4 / 16.0, facing);
        return VoxelShapes.cuboid(Math.min(first[0], second[0]), 0, Math.min(first[2], second[2]),
                Math.max(first[0], second[0]), 1 / 32.0, Math.max(first[2], second[2]));
    }

    private static VoxelShape collision(WindowFrenchGeorgianBlock block, BlockState state) {
        return block.getCollisionShape(state, null, BlockPos.ORIGIN, null);
    }
    private static boolean contains(VoxelShape shape, double[] point) {
        return shape.getBoundingBoxes().stream().anyMatch(box -> box.contains(point[0], point[1], point[2]));
    }
    private static double[] rotate(double x, double y, double z, Direction facing) {
        return switch (facing) {
            case EAST -> new double[]{1 - z, y, x};
            case SOUTH -> new double[]{1 - x, y, 1 - z};
            case WEST -> new double[]{z, y, 1 - x};
            default -> new double[]{x, y, z};
        };
    }
    private static void same(VoxelShape expected, VoxelShape actual, String message) {
        require(!VoxelShapes.matchesAnywhere(expected, actual, BooleanBiFunction.NOT_SAME), message);
    }
    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
    static TestWorld world() throws Exception {
        TestWorld world = DoubleColumnRepairLaunchProbe.allocate(TestWorld.class);
        world.states = new HashMap<>();
        world.persistentStates = new PersistentStateManager(new java.io.File("in-memory-window-state"), null);
        return world;
    }
    static final class TestWorld extends ServerWorld {
        Map<BlockPos, BlockState> states;
        PersistentStateManager persistentStates;
        private TestWorld() { super(null, null, null, null, null, null, null, false, 0, List.of(), false, null); }
        @Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos, Blocks.AIR.getDefaultState()); }
        @Override public PersistentStateManager getPersistentStateManager() { return persistentStates; }
        @Override public boolean isChunkLoaded(BlockPos pos) { return true; }
        @Override public int getBottomY() { return -64; }
        @Override public int getHeight() { return 384; }
        @Override public boolean setBlockState(BlockPos pos, BlockState state, int flags) {
            return states.put(pos.toImmutable(), state) != state;
        }
    }
}
