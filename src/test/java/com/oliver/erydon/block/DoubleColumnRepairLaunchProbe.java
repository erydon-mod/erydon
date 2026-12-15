package com.oliver.erydon.block;

import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import com.oliver.erydon.command.RecalcCommandLaunchChecks;
import com.oliver.erydon.util.ClusterRecalcSafety;
import com.oliver.erydon.util.ClusterRecalcSupport;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.command.argument.BlockStateArgument;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.event.GameEvent;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.WorldChunk;
import sun.misc.Unsafe;

import java.lang.reflect.Field;
import java.util.HashMap;
import java.util.HashSet;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.BiConsumer;
import java.util.function.Predicate;

import static com.oliver.erydon.block.DoubleCircularColumnBlock.*;

/** Runs actual block callbacks against an in-memory world; no game window or save. */
public final class DoubleColumnRepairLaunchProbe implements PreLaunchEntrypoint {
    private DoubleCircularColumnBlock block;
    private int cases;

    @Override public void onPreLaunch() {
        try {
            SharedConstants.createGameVersion();
            Bootstrap.initialize();
            block = new DoubleCircularColumnBlock(AbstractBlock.Settings.create());
            for (int height : new int[]{4, 5, 8, 128}) {
                TestWorld world = world();
                column(world, BlockPos.ORIGIN, height, true);
                require(selectionCells(world,new BlockPos(1,height-1,1)).size()==8,
                        "Selection split a newly pasted capital before repair");
                settle(world);
                assertLayout(world, height);
                require(world.states.values().stream().allMatch(state ->
                        state.get(BASE) == ColumnBlock.BaseStyle.NARROW
                        && state.get(CAPITAL) == ColumnBlock.CapitalStyle.NONE), "Repair lost selected styles");
                cases++;
            }
            for (int y : new int[]{0, 1, 2, 4, 5}) for (int x=0; x<2; x++) for (int z=0; z<2; z++) {
                TestWorld world=world(); column(world, BlockPos.ORIGIN, 6, false);
                BlockPos hit=new BlockPos(x,y,z);
                Set<BlockPos> removed=new HashSet<>(selectionCells(world,hit));
                require(removed.size()==(y==2 ? 4 : 8),"Wrong indivisible break section");
                block.onBreak(world,hit,world.getBlockState(hit),null);
                world.removeBlock(hit,false); // Vanilla removes the originally targeted cell after onBreak.
                require(world.states.size()==24-removed.size(),"Break removed another section");
                for (BlockPos cell:removed) require(world.getBlockState(cell).isAir(),"Broken section survived");
                settle(world);
                require(world.states.size()==24-removed.size(),"Repair recreated deleted blocks");
                cases++;
            }
            for (Section lower : new Section[]{Section.BASE_LOWER,Section.CAPITAL_LOWER}) {
                TestWorld world=world();
                pair(world,BlockPos.ORIGIN,lower);
                settle(world);
                require(world.states.size()==8 && world.getBlockState(BlockPos.ORIGIN).get(SECTION)==lower,
                        "Detached decorative section changed on paste");
                require(block.recalcCluster(world,BlockPos.ORIGIN).recalculated(),"Detached section cannot recalc");
                require(world.getBlockState(BlockPos.ORIGIN).get(SECTION)==lower,"Recalc changed detached section");
                cases++;
            }
            TestWorld orphan=world();
            layer(orphan,BlockPos.ORIGIN,Section.CAPITAL_UPPER);
            settle(orphan);
            require(orphan.states.values().stream().allMatch(state -> state.get(SECTION)==Section.SHAFT),
                    "An orphan half-capital was retained"); cases++;
            TestWorld partial=world(); column(partial,BlockPos.ORIGIN,5,true);
            partial.setBlockState(BlockPos.ORIGIN,Blocks.STONE.getDefaultState(),Block.NOTIFY_ALL);
            settle(partial);
            require(partial.getBlockState(BlockPos.ORIGIN).isOf(Blocks.STONE),"Repair overwrote an occupied corner");
            require(partial.getBlockState(new BlockPos(1,0,1)).get(SECTION)==Section.SHAFT,
                    "An incomplete base retained a decorative section");
            require(partial.getBlockState(BlockPos.ORIGIN.up()).get(SECTION)==Section.BASE_LOWER,
                    "A missing anchor prevented repair of the intact run above it"); cases++;
            TestWorld adjacent=world(); column(adjacent,BlockPos.ORIGIN,6,false);
            column(adjacent,new BlockPos(2,0,0),6,false);
            // An overlapping cell belongs to a different anchor and must be left alone.
            BlockState foreign=block.getDefaultState().with(X,0).with(Z,0).with(SECTION,Section.SHAFT);
            adjacent.states.put(new BlockPos(1,0,0),foreign);
            Set<BlockPos> selected=new HashSet<>(selectionCells(adjacent,BlockPos.ORIGIN));
            require(!selected.contains(new BlockPos(1,0,0)),"Selection pulled in a different anchor");
            block.recalcCluster(adjacent,BlockPos.ORIGIN);
            require(adjacent.getBlockState(new BlockPos(1,0,0))==foreign,"Recalc merged a different anchor"); cases++;
            TestWorld unloaded=world(); column(unloaded,new BlockPos(15,0,0),6,true);
            unloaded.unloadedChunkX=1;
            Map<BlockPos,BlockState> before=Map.copyOf(unloaded.states);
            require(block.recalcCluster(unloaded,new BlockPos(15,0,0)).status()==RecalcStatus.UNLOADED_EDGE,
                    "Recalc treated an unloaded edge as air");
            settle(unloaded);
            require(unloaded.states.equals(before),"Unloaded edge mutated the column"); cases++;
            var unloadedScan = scan(unloaded, new BlockPos(15, 0, 0), 6);
            require(unloadedScan.rebuiltClusters() == 0 && unloadedScan.unloadedEdgeClusters() == 1
                            && unloadedScan.touchedBlocks() == 12 && unloaded.states.equals(before),
                    "Command silently omitted or repeatedly counted the loaded part of an unloaded column"); cases++;
            TestWorld halo=world(); column(halo,new BlockPos(13,0,0),6,true);
            halo.unloadedChunkX=1;
            before=Map.copyOf(halo.states);
            require(ClusterRecalcSafety.run(halo,()->block.recalcCluster(halo,new BlockPos(13,0,0)))
                    .status()==RecalcStatus.UNLOADED_EDGE,"Admin recalc ignored its unloaded read halo");
            require(halo.states.equals(before),"Admin recalc changed blocks before halo preflight"); cases++;
            TestWorld oversized=world(); column(oversized,BlockPos.ORIGIN,129,true);
            before=Map.copyOf(oversized.states);
            require(block.recalcCluster(oversized,BlockPos.ORIGIN).status()==RecalcStatus.TOO_LARGE,
                    "Oversized recalc was not bounded");
            require(oversized.states.equals(before),"Oversized recalc partially changed the column"); cases++;
            commandScans();
            filteredCommandScans();
            commandEdits();
            transforms();
            if (Boolean.getBoolean("erydon.large_column_test.axiom"))
                cases+=DoubleColumnAxiomLaunchChecks.run(block);
            com.oliver.erydon.client.model.DoubleColumnMeshLaunchChecks.run();
            System.out.println("ERYDON_LARGE_COLUMNS_OK: "+cases+" callback/repair/recalc/transform cases");
            System.exit(0);
        } catch (Throwable failure) { failure.printStackTrace(); System.exit(1); }
    }

    /** Exercise the same dispatcher and incremental chunk scan used by /recalc. */
    private void commandScans() throws Exception {
        for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) {
            TestWorld world = world();
            column(world, BlockPos.ORIGIN, 6, true);
            Set<BlockPos> processed = new HashSet<>();
            var outcome = ClusterRecalcSupport.recalcAt(world, new BlockPos(x, 3, z), processed);
            require(outcome.rebuiltClusters() == 1 && outcome.touchedBlocks() == 24,
                    "Command dispatch omitted a large column when starting from a non-anchor cell");
            assertLayout(world, 6);
            require(ClusterRecalcSupport.recalcAt(world, BlockPos.ORIGIN, processed).seenClusters() == 0,
                    "Command counted the same large column twice");
            cases++;
        }
        BlockPos origin = new BlockPos(15, 0, 15);
        TestWorld world = world();
        column(world, origin, 6, true);
        var scan = ClusterRecalcSupport.stagedBox(world,
                new ClusterRecalcSupport.Box(15, 0, 15, 16, 5, 16));
        int ticks = 0;
        while (!scan.isComplete()) {
            require(++ticks < 100, "Queued large-column scan failed to complete");
            scan.advance(1, 1);
        }
        require(scan.totalChunks() == 4 && scan.scannedChunks() == 4,
                "Command fixture did not scan all four chunk quadrants");
        require(scan.outcome().rebuiltClusters() == 1 && scan.outcome().touchedBlocks() == 24
                        && scan.outcome().skippedClusters() == 0,
                "Queued /recalc omitted or duplicated a large column crossing chunk boundaries");
        assertLayout(world, origin, 6);
        require(world.states.values().stream().allMatch(state -> state.get(BASE) == ColumnBlock.BaseStyle.NARROW
                        && state.get(CAPITAL) == ColumnBlock.CapitalStyle.NONE),
                "Queued /recalc reset the selected large-column styles");
        cases++;
    }

    private void filteredCommandScans() throws Exception {
        TestWorld world = world();
        column(world, new BlockPos(2, 0, 0), 6, true);
        var adjacent = Map.copyOf(world.states);
        column(world, BlockPos.ORIGIN, 6, true);
        BlockState chimney = new ChimneyBlock(AbstractBlock.Settings.create()).getDefaultState()
                .with(ChimneyBlock.PART, ChimneyBlock.ChimneyPart.LARGE_UPPER);
        BlockPos chimneyPos = new BlockPos(1, 3, 2);
        world.states.put(chimneyPos, chimney);
        RecalcCommandLaunchChecks.selectColumns(world);
        assertLayout(world, 6);
        require(world.getBlockState(chimneyPos) == chimney && world.states.entrySet().containsAll(adjacent.entrySet()),
                "Command touched a different type inside the box or a separate column outside it");
        cases++;

        var oneCell = new ClusterRecalcSupport.Box(1, 3, 1, 1, 3, 1);
        var excluded = ClusterRecalcSupport.stagedBox(world, oneCell, ChimneyBlock.class::isInstance);
        excluded.advance(1, 0); // Discover candidates without consuming any.
        require(excluded.isComplete() && excluded.outcome().equals(ClusterRecalcSupport.ScanOutcome.EMPTY),
                "A chimney-only scan queued an unrelated column");
        cases++;

        var columns = ClusterRecalcSupport.stagedBox(world, oneCell, DoubleCircularColumnBlock.class::isInstance);
        columns.advance(1, 1);
        require(columns.isComplete() && columns.outcome().rebuiltClusters() == 1
                        && columns.outcome().touchedBlocks() == 24,
                "A one-cell selection failed to rebuild its entire column exactly once");
        assertLayout(world, 6);
        require(world.states.entrySet().containsAll(adjacent.entrySet()),
                "A filtered scan changed a separate column outside the selected area");
        cases++;

        var queued = ClusterRecalcSupport.stagedBox(world, oneCell, DoubleCircularColumnBlock.class::isInstance);
        queued.advance(1, 0);
        require(queued.pendingCandidates() == 1, "Expected one queued column cell");
        BlockPos seed = new BlockPos(1, 3, 1);
        world.states.put(seed, chimney); // Simulate a paste before the next tick.
        queued.advance(1, 1);
        require(queued.isComplete() && queued.outcome().equals(ClusterRecalcSupport.ScanOutcome.EMPTY)
                        && world.getBlockState(seed) == chimney,
                "A column scan recalculated a chimney that replaced the queued cell");
        cases++;
    }

    /** Commands replace individual cells; they do not call the player's whole-section onBreak. */
    private void commandEdits() throws Exception {
        for (BlockPos origin : List.of(BlockPos.ORIGIN, new BlockPos(15, 0, 15))) {
            for (int cut : new int[]{0, 1, 4, 8, 9}) for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) {
                for (boolean explicitRecalc : new boolean[]{false, true}) {
                    TestWorld world = world();
                    column(world, origin, 10, false);
                    settle(world);
                    BlockPos hole = origin.add(x, cut, z);
                    // Actual shared command writer, before the command's later neighbour notifications.
                    commandAir(world, hole);
                    if (explicitRecalc) {
                        world.scheduled.clear(); // Prove recalc works without waiting for automatic repair.
                        var scan = scan(world, origin, 10);
                        require(scan.rebuiltClusters() == 1 && scan.touchedBlocks() == 39
                                        && scan.skippedClusters() == 0,
                                "Single-cell command repair omitted or double-counted surviving pieces");
                    } else settle(world);
                    require(world.states.size() == 39 && world.getBlockState(hole).isAir(),
                            "Single-cell command repair filled the hole or removed other cells");
                    assertCutLayout(world, origin, 10, cut);
                    Map<BlockPos, BlockState> repaired = Map.copyOf(world.states);
                    var repeated = scan(world, origin, 10);
                    require(repeated.rebuiltClusters() == 1 && repeated.touchedBlocks() == 39
                                    && world.states.equals(repaired),
                            "Recalc of a damaged column was not idempotent");
                    cases++;
                }
            }
            for (boolean explicitRecalc : new boolean[]{false, true}) {
                TestWorld world = world();
                column(world, origin, 10, false);
                settle(world);
                for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++)
                    commandAir(world, origin.add(x, 4, z));
                if (explicitRecalc) {
                    world.scheduled.clear();
                    require(world.getBlockState(origin.up(3)).get(SECTION) == Section.SHAFT
                                    && world.getBlockState(origin.up(5)).get(SECTION) == Section.SHAFT,
                            "Whole-plane fixture must start with stale surviving sections");
                    var scan = scan(world, origin, 10);
                    require(scan.rebuiltClusters() == 2 && scan.touchedBlocks() == 36
                                    && scan.skippedClusters() == 0,
                            "Recalc missed a stale component after a whole-plane removal");
                } else settle(world);
                require(world.states.size() == 36, "Whole-plane command removal changed other cells");
                for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++)
                    require(world.getBlockState(origin.add(x, 4, z)).isAir(), "Repair refilled a whole-plane gap");
                assertCutLayout(world, origin, 10, 4);
                Map<BlockPos, BlockState> repaired = Map.copyOf(world.states);
                var repeated = scan(world, origin, 10);
                require(repeated.rebuiltClusters() == 2 && repeated.touchedBlocks() == 36
                                && repeated.skippedClusters() == 0 && world.states.equals(repaired),
                        "A whole-plane gap did not report the two already-settled components");
                cases++;
            }
        }
    }

    private void commandAir(TestWorld world, BlockPos pos) {
        require(new BlockStateArgument(Blocks.AIR.getDefaultState(), Set.of(), null)
                        .setBlockState(world, pos, Block.NOTIFY_LISTENERS),
                "Vanilla command writer failed to remove the selected cell");
    }

    private ClusterRecalcSupport.ScanOutcome scan(TestWorld world, BlockPos origin, int height) {
        var scan = ClusterRecalcSupport.stagedBox(world, new ClusterRecalcSupport.Box(
                origin.getX(), origin.getY(), origin.getZ(), origin.getX() + 1,
                origin.getY() + height - 1, origin.getZ() + 1));
        int ticks = 0;
        while (!scan.isComplete()) {
            require(++ticks < 100, "Damaged-column command scan did not finish");
            scan.advance(1, 1);
        }
        return scan.outcome();
    }

    private void assertCutLayout(TestWorld world, BlockPos origin, int height, int cut) {
        for (int y = 0; y < height; y++) for (int x = 0; x < 2; x++) for (int z = 0; z < 2; z++) {
            BlockState state = world.getBlockState(origin.add(x, y, z));
            if (!state.isOf(block)) continue;
            Section expected = Section.SHAFT;
            if (y != cut) {
                int first = y < cut ? 0 : cut + 1, last = y < cut ? cut - 1 : height - 1;
                if (last - first + 1 >= 4) {
                    expected = y == first ? Section.BASE_LOWER : y == first + 1 ? Section.BASE_UPPER
                            : y == last ? Section.CAPITAL_UPPER : y == last - 1 ? Section.CAPITAL_LOWER : Section.SHAFT;
                } else if (first == 0 && last >= 1 && y <= 1) {
                    expected = y == 0 ? Section.BASE_LOWER : Section.BASE_UPPER;
                } else if (last == height - 1 && first <= height - 2 && y >= height - 2) {
                    expected = y == height - 2 ? Section.CAPITAL_LOWER : Section.CAPITAL_UPPER;
                }
            }
            require(state.get(SECTION) == expected, "Command left a damaged layer or neighbouring end misclassified at "
                    + origin.add(x, y, z) + ": expected " + expected + ", got " + state.get(SECTION));
            require(state.get(BASE) == ColumnBlock.BaseStyle.NARROW && state.get(CAPITAL) == ColumnBlock.CapitalStyle.NONE,
                    "Command repair reset the selected styles");
        }
    }

    private void transforms() throws Exception {
        for (Section section:Section.values()) for (BlockRotation rotation:BlockRotation.values())
            for (BlockMirror mirror:BlockMirror.values()) {
                TestWorld world=world();
                for (int x=0;x<2;x++) for (int z=0;z<2;z++) {
                    BlockState state=block.getDefaultState().with(X,x).with(Z,z).with(SECTION,section);
                    BlockState transformed=state.rotate(rotation).mirror(mirror);
                    world.states.put(new BlockPos(transformed.get(X),0,transformed.get(Z)),transformed);
                    require(transformed.get(SECTION)==section,"Horizontal transform changed vertical section");
                    require(state.mirror(mirror).mirror(mirror)==state,"Mirror is not reversible");
                }
                for (BlockPos hit:world.states.keySet())
                    require(new HashSet<>(selectionCells(world,hit)).equals(world.states.keySet()),
                            "Transformed section membership split");
                cases++;
            }
    }

    private void assertLayout(TestWorld world,int height) {
        assertLayout(world, BlockPos.ORIGIN, height);
    }
    private void assertLayout(TestWorld world,BlockPos origin,int height) {
        for (int y=0;y<height;y++) for(int x=0;x<2;x++) for(int z=0;z<2;z++) {
            Section expected=y==0 ? Section.BASE_LOWER : y==1 ? Section.BASE_UPPER
                    : y==height-2 ? Section.CAPITAL_LOWER : y==height-1 ? Section.CAPITAL_UPPER : Section.SHAFT;
            require(world.getBlockState(origin.add(x,y,z)).get(SECTION)==expected,"Incorrect settled section");
        }
    }
    private void column(TestWorld world,BlockPos origin,int height,boolean stale) {
        for(int y=0;y<height;y++) layer(world,origin.up(y),stale ? Section.SHAFT
                : y==0 ? Section.BASE_LOWER : y==1 ? Section.BASE_UPPER
                : y==height-2 ? Section.CAPITAL_LOWER : y==height-1 ? Section.CAPITAL_UPPER : Section.SHAFT);
    }
    private void pair(TestWorld world,BlockPos origin,Section lower) {
        layer(world,origin,lower); layer(world,origin.up(),lower==Section.BASE_LOWER ? Section.BASE_UPPER : Section.CAPITAL_UPPER);
    }
    private void layer(TestWorld world,BlockPos origin,Section section) {
        for(int x=0;x<2;x++) for(int z=0;z<2;z++) world.setBlockState(origin.add(x,0,z),
                block.getDefaultState().with(X,x).with(Z,z).with(SECTION,section)
                        .with(BASE,ColumnBlock.BaseStyle.NARROW).with(CAPITAL,ColumnBlock.CapitalStyle.NONE),Block.NOTIFY_ALL);
    }
    private void settle(TestWorld world) {
        int rounds=0;
        while(!world.scheduled.isEmpty()) {
            require(++rounds<8,"Repair did not converge");
            Set<BlockPos> due=new LinkedHashSet<>(world.scheduled); world.scheduled.clear();
            for(BlockPos pos:due) {
                BlockState state=world.getBlockState(pos);
                if(state.isOf(block)) block.scheduledTick(state,world,pos,Random.create(0));
            }
        }
    }
    static TestWorld world() throws Exception {
        TestWorld world=allocate(TestWorld.class);
        world.states=new HashMap<>(); world.scheduled=new LinkedHashSet<>(); world.unloadedChunkX=Integer.MIN_VALUE;
        return world;
    }
    static <T> T allocate(Class<T> type) throws Exception {
        Field field=Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
        return type.cast(((Unsafe)field.get(null)).allocateInstance(type));
    }
    static void require(boolean condition,String message) { if(!condition) throw new AssertionError(message); }

    /** Constructor bypass is confined to the test: only overridden in-memory operations are used. */
    static final class TestWorld extends ServerWorld {
        Map<BlockPos,BlockState> states;
        Set<BlockPos> scheduled;
        int unloadedChunkX;
        private TestWorld() { super(null,null,null,null,null,null,null,false,0,List.of(),false,null); }
        @Override public BlockState getBlockState(BlockPos pos) { return states.getOrDefault(pos,Blocks.AIR.getDefaultState()); }
        @Override public int getBottomY() { return -64; }
        @Override public int getHeight() { return 512; }
        @Override public boolean isChunkLoaded(BlockPos pos) { return (pos.getX()>>4)!=unloadedChunkX; }
        @Override public Chunk getChunk(int chunkX, int chunkZ, ChunkStatus status, boolean create) {
            if (chunkX == unloadedChunkX) return null;
            try {
                TestChunk chunk = allocate(TestChunk.class);
                chunk.testWorld = this;
                chunk.chunkX = chunkX;
                chunk.chunkZ = chunkZ;
                return chunk;
            } catch (Exception exception) { throw new AssertionError(exception); }
        }
        @Override public void scheduleBlockTick(BlockPos pos,Block block,int delay) { scheduled.add(pos.toImmutable()); }
        @Override public boolean setBlockState(BlockPos pos,BlockState state,int flags) {
            BlockState old=getBlockState(pos);
            if(old==state) return false;
            if(state.isAir()) states.remove(pos); else states.put(pos.toImmutable(),state);
            old.onStateReplaced(this,pos,state,false);
            if(old.getBlock()!=state.getBlock()) state.onBlockAdded(this,pos,old,false);
            return true;
        }
        @Override public boolean removeBlock(BlockPos pos,boolean moved) { return setBlockState(pos,Blocks.AIR.getDefaultState(),Block.NOTIFY_ALL); }
        @Override public void syncWorldEvent(PlayerEntity player,int id,BlockPos pos,int data) {}
        @Override public void emitGameEvent(GameEvent event,BlockPos pos,GameEvent.Emitter emitter) {}
    }

    /** Palette enumeration fixture; production scan and block repair remain unchanged. */
    static final class TestChunk extends WorldChunk {
        TestWorld testWorld;
        int chunkX, chunkZ;
        private TestChunk() { super(null, new net.minecraft.util.math.ChunkPos(0, 0)); }
        @Override public void forEachBlockMatchingPredicate(Predicate<BlockState> predicate,
                BiConsumer<BlockPos, BlockState> action) {
            Map.copyOf(testWorld.states).forEach((pos, state) -> {
                if ((pos.getX() >> 4) == chunkX && (pos.getZ() >> 4) == chunkZ && predicate.test(state))
                    action.accept(pos, state);
            });
        }
    }
}
