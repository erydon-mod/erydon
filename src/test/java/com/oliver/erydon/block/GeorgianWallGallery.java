package com.oliver.erydon.block;

import com.oliver.erydon.util.ClusterRecalcSafety;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.event.lifecycle.v1.ServerLifecycleEvents;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.enums.StairShape;
import net.minecraft.block.enums.WallShape;
import net.minecraft.item.AutomaticItemPlacementContext;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.registry.Registries;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.BooleanProperty;
import net.minecraft.state.property.EnumProperty;
import net.minecraft.state.property.Properties;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

import static com.oliver.erydon.block.GeorgianWallSlopeResolver.*;

/** A saved gallery built using the actual registered block item, neighbour callbacks and recalc. */
public final class GeorgianWallGallery implements ModInitializer {
    private static final List<Direction> FACINGS = List.of(Direction.NORTH, Direction.EAST, Direction.SOUTH, Direction.WEST);
    private static final List<EnumProperty<WallShape>> CARDINALS = List.of(
            Properties.NORTH_WALL_SHAPE, Properties.EAST_WALL_SHAPE, Properties.SOUTH_WALL_SHAPE, Properties.WEST_WALL_SHAPE);
    private static final List<BooleanProperty> DIAGONALS = List.of(
            DiagonalWallBlock.NORTH_EAST, DiagonalWallBlock.SOUTH_EAST, DiagonalWallBlock.SOUTH_WEST, DiagonalWallBlock.NORTH_WEST);

    private final Map<String, Integer> totals = new LinkedHashMap<>();
    private final Map<String, String> examples = new LinkedHashMap<>();
    private int failures;
    private int checks;
    private int slopeRuns;
    private int cornerSupports;
    private int landings;
    private String layout;
    private String passedReport;

    @Override public void onInitialize() {
        ServerLifecycleEvents.SERVER_STARTED.register(this::build);
        ServerLifecycleEvents.SERVER_STOPPED.register(server -> {
            if (passedReport != null) {
                try {
                    GeorgianWallGalleryMetadata.prepare(Path.of("."));
                    Files.writeString(Path.of("verified.txt"), passedReport);
                } catch (java.io.IOException failure) {
                    throw new IllegalStateException("Could not prepare the verified Georgian gallery save", failure);
                }
            }
        });
    }

    private void build(MinecraftServer server) {
        try {
            ServerWorld world = server.getOverworld();
            world.setSpawnPos(new BlockPos(108, 4, 25), 0.0F);
            world.setTimeOfDay(6000);
            DiagonalWallBlock wall = (DiagonalWallBlock) block("aganite_wall_georgian");
            for (int pitch = 0; pitch < 2; pitch++) {
                for (int facing = 0; facing < 4; facing++) {
                    for (int low = 0; low < 8; low++) {
                        for (int high = 0; high < 8; high++) {
                            BlockPos base = new BlockPos(8 + 80 * facing + 10 * high, 4, 8 + 80 * pitch + 10 * low);
                            Profile profile = pitch == 0 ? Profile.SHALLOW_27 : Profile.STEEP_45;
                            layout = profile + " " + FACINGS.get(facing) + " low=" + low + " high=" + high + " at " + base;
                            slope(world, wall, base, FACINGS.get(facing), profile, low, high);
                        }
                    }
                    int row = 0;
                    for (int mask = 8; mask < 128; mask++) {
                        // A diagonal hidden behind a cardinal makes the same arm arrangement.
                        if (!GeorgianWallConnectionMatrix.distinctMask(mask)) continue;
                        Profile profile = pitch == 0 ? Profile.SHALLOW_27 : Profile.STEEP_45;
                        BlockPos base = new BlockPos(8 + 80 * facing + 10 * (row % 8), 4, 268 + 40 * pitch + 10 * (row / 8));
                        layout = profile + " " + FACINGS.get(facing) + " diagonal mask=" + mask + " at " + base;
                        slope(world, wall, base, FACINGS.get(facing), profile, mask, mask);
                        row++;
                    }
                    int index = 0;
                    for (StairShape shape : List.of(StairShape.INNER_LEFT, StairShape.INNER_RIGHT,
                            StairShape.OUTER_LEFT, StairShape.OUTER_RIGHT)) {
                        for (boolean turned : List.of(false, true)) {
                            BlockPos pos = new BlockPos(108 + 10 * index++, 6, 168 + 10 * (pitch * 4 + facing));
                            layout = "corner support pitch=" + pitch + " facing=" + FACINGS.get(facing)
                                    + " " + shape + " turned=" + turned + " at " + pos;
                            cornerSupport(world, wall, pos, FACINGS.get(facing), shape, turned, pitch == 0);
                        }
                    }
                    for (int branches = 0; branches < 16; branches++) {
                        Profile profile = pitch == 0 ? Profile.SHALLOW_27 : Profile.STEEP_45;
                        var base = new BlockPos(8 + 80 * facing + 10 * (branches % 8), 4, 368 + 20 * pitch + 10 * (branches / 8));
                        layout = profile + " " + FACINGS.get(facing) + " mid-flight branches=" + branches + " at " + base;
                        checkFlightBranches(world, wall, base, FACINGS.get(facing), profile, branches);
                    }
                    for (int outgoingPitch = 0; outgoingPitch < 2; outgoingPitch++) {
                        for (int turn = 0; turn < 4; turn++) {
                            var base = new BlockPos(12 + facing * 64 + turn * 16, 4, 440 + (pitch * 2 + outgoingPitch) * 16);
                            layout = "shared landing " + FACINGS.get(facing) + " pitches " + pitch + "/" + outgoingPitch
                                    + " turn " + turn + " at " + base;
                            sharedLanding(world, wall, base, FACINGS.get(facing), pitch == 0, outgoingPitch == 0, turn);
                        }
                    }
                }
            }
            for (int mask = 0; mask < 256; mask++) {
                BlockPos center = new BlockPos(8 + 5 * (mask % 16), 4, 168 + 5 * (mask / 16));
                layout = "flat mask=" + mask + " at " + center;
                flat(world, wall, center, mask);
            }
            for (Direction facing : FACINGS) {
                layout = "flat pier spacing " + facing;
                flatPierSpacing(world, wall, new BlockPos(16 + 24 * FACINGS.indexOf(facing), 10, 1380), facing);
                layout = "Gothic wall, all spacing settings " + facing;
                var gothic = (DiagonalWallBlock) block("glacium_aged_wall_gothic");
                BlockPos gothicStart = new BlockPos(16 + 24 * FACINGS.indexOf(facing), 10, 1520);
                flatPierSpacing(world, gothic, gothicStart, facing);
                for (int index = 0; index < 9; ++index) {
                    BlockPos position = gothicStart.offset(facing, index);
                    var section = GothicWallLayout.resolve(world, world.getBlockState(position), position);
                    check(section.pier() == (index % 4 == 0), "wrong Gothic pier at " + position);
                    check(section.arms().size() == (index == 0 || index == 8 ? 1 : 2), "lost Gothic rail at " + position);
                    check(section.shape().getMax(Direction.Axis.Y) == (section.pier() ? 1.849 : 1.0),
                            "Gothic selection does not cover its finial or rail at " + position);
                }
                layout = "pier spacing from a flat corner " + facing;
                flatCornerPierSpacing(world, wall, new BlockPos(16 + 24 * FACINGS.indexOf(facing), 10, 1408), facing);
                layout = "pier spacing between two flat corners " + facing;
                betweenCornerPiers(world, (DiagonalWallBlock) block("glacium_aged_wall_georgian"),
                        new BlockPos(24 + 32 * FACINGS.indexOf(facing), 10, 1480), facing);
            }
            layout = "Georgian and Gothic wall boundaries";
            int styleBoundaries = GeorgianWallStyleChecks.verify(world, wall,
                    (DiagonalWallBlock) block("aganite_wall_gothic"), this::check);
            layout = "masonry and neighbouring blocks";
            int obstructionLayouts = GeorgianWallObstructionChecks.verify(world, wall, this::check);
            layout = "level two-by-one diagonals";
            int obliqueLayouts = GeorgianWallObliqueChecks.verify(world, wall,
                    (DiagonalWallBlock) block("aganite_ashlar_wall_georgian"), this::check);
            layout = "flights sharing one wall";
            int directJunctions = GeorgianWallFlightJunctionChecks.verify(world, wall, this::check);
            layout = "solid smooth slopes and mixed stair flights";
            int smoothSlopes = GeorgianWallSmoothSlopeChecks.verify(world, wall, this::check);
            layout = "framed glazing slopes";
            int glazedSlopes = GeorgianWallGlazingChecks.verify(world, wall, this::check);
            layout = "piers where a flight meets a level run";
            int pierLayouts = GeorgianWallSlopePierChecks.verify(world, wall, this::check);
            server.saveAll(false, true, true);
            int connectionPairs = 0;
            try {
                connectionPairs = GeorgianWallConnectionMatrix.verify(wall);
                int traceryPairs = GeorgianWallConnectionMatrix.verify((DiagonalWallBlock) block("aganite_ashlar_wall_gothic"));
                check(traceryPairs == connectionPairs, "Gothic landing matrix differs from Georgian");
                System.out.println("ERYDON_GOTHIC_WALL_OK landingPairs=" + traceryPairs);
            } catch (AssertionError error) {
                layout = "all lower/upper landing combinations";
                check(false, error.toString());
            }
            var summary = new StringBuilder().append(slopeRuns).append(" slope runs, ").append(cornerSupports)
                    .append(" corner supports, ").append(landings).append(" shared landings, 256 flat neighbourhoods, ")
                    .append(obliqueLayouts).append(" two-by-one diagonals, ").append(obstructionLayouts)
                    .append(" obstruction layouts, ").append(styleBoundaries).append(" mixed-style layouts, ")
                    .append(directJunctions)
                    .append(" direct flight junction layouts, ").append(smoothSlopes).append(" solid smooth-slope layouts, ")
                    .append(glazedSlopes).append(" framed glazing layouts, ").append(pierLayouts)
                    .append(" slope-joint pier layouts, ").append(checks).append(" checks, ")
                    .append(failures).append(" failures\n")
                    .append(connectionPairs).append(" paired landing layouts passed in the resolver matrix\n");
            totals.forEach((problem, count) -> summary.append(count).append(" × ").append(examples.get(problem)).append('\n'));
            String report = summary.toString();
            Files.writeString(Path.of("gallery-report.txt"), report);
            Files.writeString(Path.of("gallery-key.txt"), """
                    Overworld, creative mode. The low wall is at Y=4. The gallery spawn overlooks the east-facing shallow left turn.
                    Example: /tp @s 108 8 25 for the shallow turn, or /tp @s 108 10 105 for the 45-degree turn.
                    All coordinates below locate the bottom of each flight. Facing F = 0 north, 1 east, 2 south, 3 west.
                    Pitch P = 0 shallow (27 degrees), 1 steep (45 degrees).

                    Straight, L, T and cross landings: X=8+80*F+10*highMask, Z=8+80*P+10*lowMask.
                    Each mask adds 1 for straight out, 2 for left, 4 for right, looking uphill. Mask 0 is an open end.
                    Flat neighbourhoods: X=8+5*(mask modulo 16), Z=168+5*floor(mask/16). Mask bits run N, NE, E, SE, S, SW, W, NW.
                    Diagonal junctions: each facing/pitch group starts at X=8+80*F, Z=268+40*P.
                    Successive examples are 10 blocks apart, eight per row. Low and high ends mirror the same layout.
                    Corner stair supports: X=108+10*index, Z=168+10*(4*P+F), Y=6. Index pairs 0/1, 2/3, 4/5 and 6/7 show
                    inner-left, inner-right, outer-left and outer-right, with the flight on either supported edge.
                    Mid-flight branches: X=8+80*F+10*(mask modulo 8), Z=368+20*P+10*floor(mask/8).
                    Add 1/2 for left/right at section 1 and 4/8 for left/right at section 2.
                    Shared landings: X=12+64*F+16*turn, Z=440+16*(2*incomingPitch+outgoingPitch).
                    Turn 0/1 is left/right, 2/3 is a left/right U-turn.
                    Masonry at both ends and mid-flight: X=8+64*F+12*index, Z=528+20*P; indices 0-3 show
                    straight, left, both sides and diagonal landings. Flat masonry walls and terminals: Z=580.
                    Direct flight junctions: 32 per row, starting at X=8, Y=9, Z=628, spaced 10 blocks apart.
                    Two steep flights rising north and east, flat arm west: /tp @s 274 12 733 -141 25
                    Mixed-grade corner with three flights and a west landing: /tp @s 264 12 773 -141 25
                    Vanilla stair corners serving two flights start at X=8, Y=9, Z=840, spaced 12 blocks apart.
                    Genuine diagonal landing beside two flights: Z=872, Y=9.
                    Smooth stone flights: X=12+12*(mask-1), Y=8, Z=916+12*(F+4*P), where P=0 is shallow and P=1 is 45 degrees.
                    Mask 1..7 selects which of the three stair sections use smooth ramps; 7 is all smooth.
                    East-facing solid shallow and 45-degree flights: /tp @s 86 11 932 or /tp @s 86 13 980.
                    Smooth corner supports: X=120..270, Y=8, Z=916..952. Framed glazing flights begin at X=8, Y=12, Z=1100.
                    Shared smooth 27/45-degree landing with level branches: /tp @s 124 13 1022 146 28.
                    Glazing with equivalent stair controls nine blocks overhead: /tp @s 8 16 1106 180 20.
                    Slope/level pier settings: Z=1210 onwards. The first rows show stairs, slabs, solid and glazed ramps.
                    Nine-block level walls with three piers: X=16, 40, 64, 88; Y=10, Z=1380.
                    Level corners with seven-block arms and spindle tips: X=16, 40, 64, 88; Y=10, Z=1408.
                    Two-by-one diagonals with an Ashlar centre: X=16 to 128 in steps of 16, Y=10, near Z=1440.
                    Four evenly spaced piers between turns: X=24, 56, 88, 120; Y=10, Z=1480.
                    Independent Georgian and Gothic runs: X=32, 96, 160, 224; Y=10, Z=1584 or 1648.
                    """);
            if (failures == 0) passedReport = report;
            System.out.println(report);
        } catch (Throwable failure) {
            System.err.println("Georgian gallery interrupted at " + layout);
            failure.printStackTrace();
        } finally {
            server.stop(false);
        }
    }

    private void slope(ServerWorld world, DiagonalWallBlock wall, BlockPos base, Direction uphill,
                       Profile pitch, int lowMask, int highMask) {
        slopeRuns++;
        boolean shallow = pitch == Profile.SHALLOW_27;
        // Alternate the two published ways of making a shallow incline across the gallery.
        boolean useSlabs = ((lowMask + highMask) & 1) == 0;
        Map<BlockPos, BlockState> supports = new LinkedHashMap<>();
        BlockPos[] run = flight(supports, base, uphill, shallow, useSlabs);
        addBranches(supports, run[0], uphill, true, lowMask);
        addBranches(supports, run[3], uphill, false, highMask);
        placeLayout(world, wall, supports, (highMask & 1) != 0);
        verifyRun(world, run, uphill, pitch, lowMask, highMask);
        for (BlockPos flat : supports.keySet()) {
            if (!List.of(run).contains(flat)) {
                check(!mode(world, flat).isSlope(), "landing wall tilts at " + flat);
            }
        }
        if (lowMask == 2 && highMask == 2) {
            checkSavedStateRepair(world, wall, run, supports, uphill, pitch, lowMask, highMask);
        }
    }

    static BlockPos[] flight(Map<BlockPos, BlockState> supports, BlockPos base, Direction uphill,
                             boolean shallow, boolean useSlabs) {
        BlockPos[] run = new BlockPos[4];
        for (int i = 0; i < run.length; i++) {
            run[i] = base.offset(uphill, i).up(shallow ? (i + 1) / 2 : i);
            BlockState support;
            if (i == 0) {
                support = Blocks.SMOOTH_STONE.getDefaultState();
            } else if (!shallow) {
                support = Blocks.STONE_STAIRS.getDefaultState().with(Properties.HORIZONTAL_FACING, uphill);
            } else if (useSlabs) {
                support = (i % 2 == 0 ? Blocks.SMOOTH_STONE : Blocks.SMOOTH_STONE_SLAB).getDefaultState();
            } else {
                support = block(i % 2 == 0 ? "aganite_stairs_shallow_top" : "aganite_stairs_shallow_bottom")
                        .getDefaultState().with(Properties.HORIZONTAL_FACING, uphill);
            }
            supports.put(run[i], support);
        }
        return run;
    }

    static void placeLayout(ServerWorld world, DiagonalWallBlock wall,
                            Map<BlockPos, BlockState> supports, boolean reverse) {
        // On reruns clear the previous gallery pieces before invoking normal item placement.
        for (BlockPos pos : supports.keySet()) world.removeBlock(pos, false);
        supports.forEach((pos, support) -> world.setBlockState(pos.down(), support, Block.NOTIFY_ALL));
        var placements = new ArrayList<>(supports.keySet());
        if (reverse) Collections.reverse(placements);
        for (BlockPos pos : placements) place(world, wall, pos);
    }

    private void flatPierSpacing(ServerWorld world, DiagonalWallBlock wall, BlockPos start, Direction facing) {
        int length = 9;
        Map<BlockPos, BlockState> supports = new LinkedHashMap<>();
        for (int index = 0; index < length; index++) {
            supports.put(start.offset(facing, index), Blocks.SMOOTH_STONE.getDefaultState());
        }
        placeLayout(world, wall, supports, true);
        for (int index = 0; index < length; index++) {
            // Simulate a saved straight run without a fixed starting pier.
            BlockState saved = wall.getDefaultState()
                    .with(cardinal(facing), index + 1 < length ? WallShape.LOW : WallShape.NONE)
                    .with(cardinal(facing.getOpposite()), index > 0 ? WallShape.LOW : WallShape.NONE);
            world.setBlockState(start.offset(facing, index), saved, Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        }
        for (BlockPos seed : List.of(start, start.offset(facing, length - 1))) {
            GeorgianWallObstructionChecks.recalc(world, wall, seed, supports.keySet(), this::check);
            for (int index = 0; index < length; index++) {
                BlockState state = world.getBlockState(start.offset(facing, index));
                check(DiagonalWallBlock.isPierSection(state) == (index % 4 == 0),
                        "nine-block run should have piers on sections 1, 5 and 9, checking section " + (index + 1));
            }
        }
        // A burst of scheduled ticks visits this run once. A later edit in
        // the same tick must still be able to repair a missing centre pier.
        check(DiagonalWallBlock.rebuildScheduledRun(world, start), "first scheduled rebuild skipped at " + start);
        for (int i = 1; i < length; i++) {
            check(!DiagonalWallBlock.rebuildScheduledRun(world, start.offset(facing, i)),
                    "duplicate scheduled rebuild at " + start.offset(facing, i));
        }
        BlockPos centre = start.offset(facing, 4);
        BlockState pier = world.getBlockState(centre);
        world.setBlockState(centre, pier.with(cardinal(facing), WallShape.LOW)
                        .with(cardinal(facing.getOpposite()), WallShape.LOW),
                Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        check(DiagonalWallBlock.rebuildScheduledRun(world, start.offset(facing, 8))
                        && world.getBlockState(centre) == pier,
                "same-tick edit did not restore the centre pier at " + centre);
        GeorgianWallObstructionChecks.recalc(world, wall, start, supports.keySet(), this::check);
        check(DiagonalWallBlock.rebuildScheduledRun(world, centre), "explicit recalc did not invalidate the run");

        // Moving a pier one block can clear its new marker if the old one is
        // removed afterwards. Check the first click result, before any ticks.
        GeorgianWallPierSpacing spacing = GeorgianWallPierSpacing.EVERY_4;
        do {
            GeorgianWallSlopePierChecks.click(world, wall, start, this::check);
            spacing = spacing.next();
            int interval = spacing.interval();
            for (int i = 0; i < length; i++) {
                BlockPos pos = start.offset(facing, i);
                int fromLowEnd = facing.getDirection() == Direction.AxisDirection.POSITIVE ? i : length - 1 - i;
                boolean expected = interval > 0 && fromLowEnd % interval == 0;
                check(DiagonalWallBlock.isPierSection(world.getBlockState(pos)) == expected,
                        "wrong pier immediately after switching to " + spacing + " at " + pos);
            }
        } while (spacing != GeorgianWallPierSpacing.EVERY_4);
    }

    private void flatCornerPierSpacing(ServerWorld world, DiagonalWallBlock wall, BlockPos joint, Direction facing) {
        int armLength = 7;
        BlockPos tip = joint.offset(facing, armLength);
        BlockState support = Blocks.SMOOTH_STONE.getDefaultState();
        Map<BlockPos, BlockState> supports = new LinkedHashMap<>();
        for (int distance = armLength; distance >= 0; distance--) {
            supports.put(joint.offset(facing, distance), support);
        }
        supports.put(joint.offset(facing.rotateYClockwise()), support);
        // Place the free tip first to exercise the originally isolated block gaining a neighbour.
        placeLayout(world, wall, supports, false);
        GeorgianWallObstructionChecks.loadNeighbours(world, supports.keySet());
        wall.scheduledTick(world.getBlockState(tip), world, tip, world.getRandom());
        verifyFlatCornerPiers(world, joint, facing, armLength);

        // An existing wall may carry the old marker at its free tip or where it grew in both directions.
        BlockState savedTip = world.getBlockState(tip).with(Properties.UP, true)
                .with(cardinal(facing.getOpposite()), WallShape.TALL);
        BlockPos middle = joint.offset(facing, 2);
        BlockState savedMiddle = world.getBlockState(middle).with(Properties.UP, true)
                .with(cardinal(facing.getOpposite()), WallShape.TALL);
        world.setBlockState(tip, savedTip, Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        world.setBlockState(middle, savedMiddle, Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        GeorgianWallObstructionChecks.recalc(world, wall, joint, supports.keySet(), this::check);
        verifyFlatCornerPiers(world, joint, facing, armLength);
        check(world.getBlockState(tip).get(Properties.UP), "free tip should retain its spindle at " + tip);
        check(!world.getBlockState(middle).get(Properties.UP), "old pier should become a through section at " + middle);
    }

    private void betweenCornerPiers(ServerWorld world, DiagonalWallBlock wall, BlockPos start, Direction facing) {
        int span = 12;
        BlockPos end = start.offset(facing, span);
        Direction side = facing.rotateYCounterclockwise();
        BlockState support = block("glacium_aged_block").getDefaultState();
        Map<BlockPos, BlockState> supports = new LinkedHashMap<>();
        for (int i = 0; i <= span; i++) supports.put(start.offset(facing, i), support);
        for (int i = 1; i <= 3; i++) {
            supports.put(start.offset(side, i), support);
            supports.put(end.offset(side, i), support);
        }
        placeLayout(world, wall, supports, false);
        GeorgianWallObstructionChecks.loadNeighbours(world, supports.keySet());
        wall.scheduledTick(world.getBlockState(start), world, start, world.getRandom());
        verifyFlatCornerPiers(world, start, facing, span);

        // Restore the old five-pier layout, then repair it from the opposite corner.
        for (int i = 1; i < span; i++) {
            BlockPos pos = start.offset(facing, i);
            WallShape shape = i % 4 == 2 ? WallShape.TALL : WallShape.LOW;
            BlockState saved = world.getBlockState(pos).with(cardinal(facing), shape)
                    .with(cardinal(facing.getOpposite()), shape).with(Properties.UP, false);
            world.setBlockState(pos, saved, Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        }
        GeorgianWallObstructionChecks.recalc(world, wall, end, supports.keySet(), this::check);
        verifyFlatCornerPiers(world, start, facing, span);
    }

    private void verifyFlatCornerPiers(ServerWorld world, BlockPos joint, Direction facing, int armLength) {
        for (int distance = 0; distance <= armLength; distance++) {
            BlockPos pos = joint.offset(facing, distance);
            boolean expectedPier = distance % 4 == 0;
            check(DiagonalWallBlock.isPierSection(world.getBlockState(pos)) == expectedPier,
                    "joint-anchored run expected pier=" + expectedPier + " at " + pos + " distance=" + distance);
        }
    }

    private void checkSavedStateRepair(ServerWorld world, DiagonalWallBlock wall, BlockPos[] run,
                                       Map<BlockPos, BlockState> supports, Direction uphill, Profile pitch,
                                       int lowMask, int highMask) {
        // Mixed materials are a normal published build: keep the neighbouring block identity through repair.
        BlockPos corner = run[3].offset(uphill.rotateYCounterclockwise());
        DiagonalWallBlock accent = (DiagonalWallBlock) block("aterzon_herringbone_bronze_wall_georgian");
        world.removeBlock(corner, false);
        place(world, accent, corner);
        // All neighbours and the command read halo are available, including at chunk boundaries.
        for (BlockPos pos : supports.keySet()) {
            for (int dx : new int[]{-2, 2}) for (int dz : new int[]{-2, 2}) {
                world.getChunk((pos.getX() + dx) >> 4, (pos.getZ() + dz) >> 4);
            }
        }
        // Simulate stale published states without notifying neighbours, as on deserialization.
        // Force obsolete diagonals on both decks, drop the correct side, retain a real saved fluid.
        for (BlockPos pos : run) {
            BlockState stale = world.getBlockState(pos).with(Properties.WATERLOGGED, true);
            for (BooleanProperty diagonal : DIAGONALS) stale = stale.with(diagonal, true);
            for (EnumProperty<WallShape> cardinal : CARDINALS) stale = stale.with(cardinal, WallShape.NONE);
            stale = stale.with(cardinal(uphill.rotateYClockwise()), WallShape.TALL);
            world.setBlockState(pos, stale, Block.FORCE_STATE | Block.NOTIFY_LISTENERS);
        }
        var repair = ClusterRecalcSafety.run(world, () -> wall.recalcCluster(world, run[0]));
        check(repair.recalculated() && repair.positions().containsAll(supports.keySet()),
                "single recalc missed members: " + repair);
        check(world.getBlockState(corner).isOf(accent), "recalc replaced the mixed-material landing wall");
        verifyRun(world, run, uphill, pitch, lowMask, highMask);
        for (BlockPos pos : run) {
            check(world.getBlockState(pos).get(Properties.WATERLOGGED), "recalc lost water at " + pos);
        }
        world.removeBlock(corner, false);
        check(world.getBlockState(run[3]).get(cardinal(uphill.rotateYCounterclockwise())) == WallShape.NONE,
                "removed landing arm remains connected");
        place(world, accent, corner);
        verifyRun(world, run, uphill, pitch, lowMask, highMask);
        // Preserve a dry, inspectable gallery after exercising the waterlogged save state.
        for (BlockPos pos : run) {
            world.setBlockState(pos, world.getBlockState(pos).with(Properties.WATERLOGGED, false),
                    Block.NOTIFY_LISTENERS | Block.FORCE_STATE);
        }
    }

    private void checkFlightBranches(ServerWorld world, DiagonalWallBlock wall, BlockPos base, Direction uphill,
                                     Profile pitch, int branches) {
        slopeRuns++;
        Map<BlockPos, BlockState> supports = new LinkedHashMap<>();
        BlockPos[] run = flight(supports, base, uphill, pitch == Profile.SHALLOW_27, (branches & 1) == 0);
        for (int i = 0; i < 4; i++) {
            Direction side = i % 2 == 0 ? uphill.rotateYCounterclockwise() : uphill.rotateYClockwise();
            if ((branches & (1 << i)) != 0) {
                supports.put(run[1 + i / 2].offset(side), Blocks.SMOOTH_STONE.getDefaultState());
            }
        }
        placeLayout(world, wall, supports, (branches & 1) != 0);
        verifyRun(world, run, uphill, pitch, 0, 0);
        for (int i = 0; i < 4; i++) {
            BlockPos junction = run[1 + i / 2];
            Direction side = i % 2 == 0 ? uphill.rotateYCounterclockwise() : uphill.rotateYClockwise();
            boolean present = (branches & (1 << i)) != 0;
            check((world.getBlockState(junction).get(cardinal(side)) != WallShape.NONE) == present,
                    "incorrect mid-flight branch at " + junction + " toward " + side);
            if (present) check(!mode(world, junction.offset(side)).isSlope(), "mid-flight level arm tilts");
        }
    }

    private void sharedLanding(ServerWorld world, DiagonalWallBlock wall, BlockPos base, Direction uphill,
                               boolean shallowIn, boolean shallowOut, int turn) {
        landings++;
        Direction side = (turn & 1) == 0 ? uphill.rotateYCounterclockwise() : uphill.rotateYClockwise();
        Direction outgoing = turn < 2 ? side : uphill.getOpposite();
        Map<BlockPos, BlockState> supports = new LinkedHashMap<>();
        BlockPos[] arrival = flight(supports, base, uphill, shallowIn, true);
        List<BlockPos> deck = new ArrayList<>();
        BlockPos corner = arrival[3].offset(uphill);
        deck.add(corner);
        if (turn >= 2) {
            deck.add(corner.offset(side));
            corner = corner.offset(side, 2);
            deck.add(corner);
        }
        for (BlockPos landing : deck) supports.put(landing, Blocks.SMOOTH_STONE.getDefaultState());
        BlockPos[] departure = flight(supports, corner.offset(outgoing), outgoing, shallowOut, false);
        placeLayout(world, wall, supports, (turn & 1) != 0);
        verifyRun(world, arrival, uphill, shallowIn ? Profile.SHALLOW_27 : Profile.STEEP_45, 0, 1);
        verifyRun(world, departure, outgoing, shallowOut ? Profile.SHALLOW_27 : Profile.STEEP_45, 1, 0);
        for (BlockPos landing : deck) check(!mode(world, landing).isSlope(), "flat landing tilts at " + landing);
    }

    static void addBranches(Map<BlockPos, BlockState> supports, BlockPos origin, Direction uphill,
                            boolean low, int mask) {
        List<Direction> arms = List.of(low ? uphill.getOpposite() : uphill, uphill.rotateYCounterclockwise(),
                uphill.rotateYClockwise());
        for (int bit = 0; bit < arms.size(); bit++) {
            if ((mask & (1 << bit)) != 0) supports.put(origin.offset(arms.get(bit)), Blocks.SMOOTH_STONE.getDefaultState());
        }
        for (int i = 0; i < 4; i++) {
            if ((mask & (8 << i)) != 0) {
                Direction axial = i == 0 || i == 3 ? arms.get(0) : arms.get(0).getOpposite();
                Direction lateral = arms.get(i < 2 ? 1 : 2);
                supports.put(origin.offset(axial).offset(lateral), Blocks.SMOOTH_STONE.getDefaultState());
            }
        }
    }

    private void verifyRun(ServerWorld world, BlockPos[] run, Direction uphill, Profile profile, int low, int high) {
        for (int i = 0; i < run.length; i++) {
            Part part = profile == Profile.SHALLOW_27 && (i & 1) == 1 ? Part.UPPER : Part.LOWER;
            Variant variant = Variant.REGULAR;
            if (i == 0) variant = Variant.ONRAMP;
            if (i == 3 && (profile == Profile.SHALLOW_27 || high != 0)) variant = Variant.OFFRAMP;
            Mode expected = new Mode(part, uphill, profile, variant);
            Mode actual = mode(world, run[i]);
            check(actual.equals(expected), "section " + i + " expected " + expected + " got " + actual);
        }
        for (int end : new int[]{0, 3}) {
            int mask = end == 0 ? low : high;
            for (int bit = 0; bit < 3; bit++) {
                Direction direction = switch (bit) {
                    case 0 -> end == 0 ? uphill.getOpposite() : uphill;
                    case 1 -> uphill.rotateYCounterclockwise();
                    default -> uphill.rotateYClockwise();
                };
                boolean present = (mask & (1 << bit)) != 0;
                boolean connects = world.getBlockState(run[end]).get(cardinal(direction)) != WallShape.NONE;
                check(connects == present, "unexpected " + direction + " arm at section " + end);
                if (present) {
                    BlockState neighbour = world.getBlockState(run[end].offset(direction));
                    check(neighbour.get(cardinal(direction.getOpposite())) != WallShape.NONE,
                            "missing return arm from " + direction + " at section " + end);
                }
            }
            BlockState state = world.getBlockState(run[end]);
            Direction outward = end == 0 ? uphill.getOpposite() : uphill;
            for (int i = 0; i < 4; i++) {
                Direction axial = i == 0 || i == 3 ? outward : outward.getOpposite();
                Direction lateral = i < 2 ? uphill.rotateYCounterclockwise() : uphill.rotateYClockwise();
                Direction first = axial.rotateYClockwise() == lateral ? axial : lateral;
                BlockPos neighbour = run[end].offset(axial).offset(lateral);
                boolean rail = world.getBlockState(neighbour).getBlock() instanceof DiagonalWallBlock;
                boolean clear = !(world.getBlockState(run[end].offset(axial)).getBlock() instanceof DiagonalWallBlock)
                        && !(world.getBlockState(run[end].offset(lateral)).getBlock() instanceof DiagonalWallBlock);
                check(state.get(DIAGONALS.get(FACINGS.indexOf(first))) == (rail && clear),
                        "incorrect " + axial + "/" + lateral + " diagonal at section " + end);
            }
        }
    }

    private void cornerSupport(ServerWorld world, DiagonalWallBlock wall, BlockPos pos, Direction facing,
                               StairShape shape, boolean turned, boolean shallow) {
        cornerSupports++;
        boolean inner = shape == StairShape.INNER_LEFT || shape == StairShape.INNER_RIGHT;
        Direction turn = shape == StairShape.INNER_LEFT || shape == StairShape.OUTER_LEFT
                ? facing.rotateYCounterclockwise() : facing.rotateYClockwise();
        Direction uphill = turned ? turn : facing;
        Direction shapeSide = inner ? facing.getOpposite() : facing;
        // The perpendicular stair which forms the corner and the inclined wall must occupy distinct cells.
        boolean ascending = shapeSide == uphill.getOpposite();
        BlockPos step = pos.offset(ascending ? uphill : uphill.getOpposite()).up(ascending ? 1 : -1);
        BlockPos support = pos.down();
        BlockPos shaper = support.offset(shapeSide);
        world.removeBlock(pos, false);
        world.removeBlock(step, false);
        world.removeBlock(shaper, false);
        Block target = shallow ? block(ascending ? "aganite_stairs_shallow_top" : "aganite_stairs_shallow_bottom")
                : Blocks.STONE_STAIRS;
        Block other = shallow ? block(ascending ? "aganite_stairs_shallow_bottom" : "aganite_stairs_shallow_top")
                : Blocks.STONE_STAIRS;
        world.setBlockState(step.down(), other.getDefaultState().with(Properties.HORIZONTAL_FACING, uphill), Block.NOTIFY_ALL);
        world.setBlockState(support, target.getDefaultState().with(Properties.HORIZONTAL_FACING, facing), Block.NOTIFY_ALL);
        world.setBlockState(shaper, target.getDefaultState().with(Properties.HORIZONTAL_FACING, turn), Block.NOTIFY_ALL);
        place(world, wall, pos);
        check(world.getBlockState(support).get(Properties.STAIR_SHAPE) == shape, "stair did not form " + shape);
        check(!mode(world, pos).isSlope(), "lone corner falsely tilted");
        place(world, wall, step);
        Mode mode = mode(world, pos);
        check(mode.profile() == (shallow ? Profile.SHALLOW_27 : Profile.STEEP_45) && mode.uphill() == uphill,
                "graded wall on " + shape + " chose " + mode);
    }

    private void flat(ServerWorld world, DiagonalWallBlock wall, BlockPos center, int mask) {
        List<BlockPos> ring = new ArrayList<>(8);
        for (int i = 0; i < 4; i++) {
            Direction direction = FACINGS.get(i);
            ring.add(center.offset(direction));
            ring.add(center.offset(direction).offset(direction.rotateYClockwise()));
        }
        world.removeBlock(center, false);
        for (BlockPos pos : ring) world.removeBlock(pos, false);
        for (int i = 0; i < ring.size(); i++) if ((mask & (1 << i)) != 0) place(world, wall, ring.get(i));
        place(world, wall, center);
        BlockState state = world.getBlockState(center);
        check(!mode(world, center).isSlope(), "flat wall interpreted as an incline");
        for (int i = 0; i < 4; i++) {
            int bit = 2 * i;
            boolean side = (mask & (1 << bit)) != 0;
            boolean nextSide = (mask & (1 << ((bit + 2) % 8))) != 0;
            boolean diagonal = (mask & (1 << (bit + 1))) != 0;
            check((state.get(CARDINALS.get(i)) != WallShape.NONE) == side, "incorrect cardinal " + FACINGS.get(i));
            check(state.get(DIAGONALS.get(i)) == (diagonal && !side && !nextSide), "incorrect diagonal " + i);
        }
    }

    private static Mode mode(ServerWorld world, BlockPos pos) {
        return GeorgianWallSlopeResolver.resolve(world, world.getBlockState(pos), pos);
    }

    static EnumProperty<WallShape> cardinal(Direction direction) {
        return CARDINALS.get(FACINGS.indexOf(direction));
    }

    static BooleanProperty diagonal(Direction direction) {
        return DIAGONALS.get(FACINGS.indexOf(direction));
    }

    private static Block block(String path) {
        return Registries.BLOCK.getOrEmpty(new Identifier("erydon", path)).orElseThrow();
    }

    static void place(ServerWorld world, DiagonalWallBlock wall, BlockPos pos) {
        var stack = new ItemStack(wall);
        var context = new AutomaticItemPlacementContext(world, pos, Direction.NORTH, stack, Direction.UP);
        if (!((BlockItem) stack.getItem()).place(context).isAccepted() || !world.getBlockState(pos).isOf(wall)) {
            throw new AssertionError("Failed to place Georgian wall item at " + pos);
        }
    }

    private void check(boolean pass, String message) {
        checks++;
        if (!pass) {
            failures++;
            String problem = message.split(" at | expected |: | chose | toward ", 2)[0];
            totals.merge(problem, 1, Integer::sum);
            examples.putIfAbsent(problem, layout + ": " + message);
        }
    }
}
