package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.world.ClientWorld;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.ChunkPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.chunk.Chunk;
import net.minecraft.world.chunk.ChunkSection;
import net.minecraft.world.chunk.ChunkStatus;
import net.minecraft.world.chunk.PalettedContainer;
import net.minecraft.world.chunk.WorldChunk;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import static com.oliver.erydon.block.DoubleColumnRepairLaunchProbe.allocate;
import static com.oliver.erydon.block.DoubleColumnRepairLaunchProbe.require;

/** Feed a support hit or an air miss from Axiom's resident-only traversal into the actual correction. */
final class AxiomBuilderRaycastLaunchChecks {
    private static final BlockPos BASE = new BlockPos(15, 16, 15);
    private static final Vec3d DOWN = new Vec3d(0, -1, 0);

    static void run(LightBlock wall, LightBlock modern, Block[] layers) {
        Fixture world;
        try { world = allocate(Fixture.class); }
        catch (Exception failure) { throw new AssertionError(failure); }
        world.chunks = new HashMap<>();
        int lights = 0, caps = 0, burners = 0;
        for (var layer : layers) for (Direction facing : Direction.Type.HORIZONTAL)
            for (int count = 1; count <= 8; count++) for (Direction out : Direction.Type.HORIZONTAL) {
                var support = WallLightPlacementLaunchChecks.singleFace(layer, facing, count);
                world.put(BASE, support);
                var owner = BASE.offset(out);
                for (var style : LightBlock.Style.values()) {
                    world.put(owner, wall.getDefaultState().with(LightBlock.FACING, out.getOpposite()).with(LightBlock.STYLE, style));
                    light(world, owner, out);
                    lights++;
                }
                for (var part : LightBlock.Part.values()) for (var bracket : LightBlock.Bracket.values()) {
                    world.put(owner, modern.getDefaultState().with(LightBlock.FACING, out.getOpposite())
                            .with(LightBlock.PART, part).with(LightBlock.BRACKET, bracket));
                    light(world, owner, out);
                    lights++;
                }
                world.put(owner, Blocks.AIR.getDefaultState());
            }
        for (var design : CopingDesign.values()) {
            var cap = new CopingBlock(Block.Settings.copy(Blocks.STONE), design);
            for (var profile : CopingBlock.Surface.values()) for (Direction facing : Direction.Type.HORIZONTAL)
                for (boolean offset : new boolean[]{false, true}) {
                    world.put(BASE, cap.getDefaultState().with(CopingBlock.SURFACE, profile)
                            .with(CopingBlock.FACING, facing).with(CopingBlock.OFFSET, offset));
                    fromAbove(world, 3);
                    caps++;
                }
            world.put(BASE, layers[2].getDefaultState().with(LayerMultifaceBlock.DOWN, true).with(LayerMultifaceBlock.LAYERS, 4));
            world.put(BASE.up(), cap.getDefaultState().with(CopingBlock.SURFACE, CopingBlock.Surface.FLAT_HALF));
            Vec3d start = Vec3d.ofCenter(BASE).add(0, 3, 0);
            var post = world.getBlockState(BASE).getOutlineShape(world, BASE).raycast(start, Vec3d.of(BASE).add(.5, 0, .5), BASE);
            require(correct(world, start, DOWN, post).getBlockPos().equals(BASE.up()), "Layer post hid half-height coping");
            world.put(BASE.up(), Blocks.AIR.getDefaultState());
        }
        var burner = new OilBurnerBlock(Block.Settings.copy(Blocks.STONE));
        for (Direction facing : Direction.Type.HORIZONTAL) for (boolean offset : new boolean[]{false, true}) {
            world.put(BASE, burner.getDefaultState().with(OilBurnerBlock.FACING, facing).with(OilBurnerBlock.OFFSET, offset));
            fromAbove(world, 100);
            fromAbove(world, 400);
            burners++;
        }
        obstruction(world, modern, layers[2]);
        System.out.println("ERYDON_AXIOM_BUILDER_RAYS_OK lights=" + lights + " coping=" + caps + " burners=" + burners);
    }

    private static void light(Fixture world, BlockPos owner, Direction out) {
        var shape = world.getBlockState(owner).getOutlineShape(world, owner);
        var point = Vec3d.of(owner).add(shape.getBoundingBoxes().get(0).getCenter());
        var direction = Vec3d.of(out.getOpposite().getVector());
        var start = point.subtract(direction.multiply(3));
        var support = world.getBlockState(BASE).getOutlineShape(world, BASE).raycast(start, point.add(direction), BASE);
        var hit = correct(world, start, direction, support);
        require(hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(owner),
                "Lost layer light " + world.getBlockState(owner) + " on " + world.getBlockState(BASE));
    }

    private static void fromAbove(Fixture world, int height) {
        var shape = world.getBlockState(BASE).getOutlineShape(world, BASE);
        var point = Vec3d.of(BASE).add(shape.getBoundingBoxes().get(0).getCenter());
        var start = point.add(0, height, 0);
        var hit = correct(world, start, DOWN, null);
        require(hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(BASE),
                "Lost offset owner " + world.getBlockState(BASE));
        var tied = new BlockHitResult(hit.getPos(), Direction.UP, BASE.west(), false);
        require(correct(world, start, DOWN, tied) == tied, "Displaced a tied Axiom hit");
    }

    private static void obstruction(Fixture world, LightBlock light, Block layer) {
        world.put(BASE, WallLightPlacementLaunchChecks.singleFace(layer, Direction.NORTH, 1));
        BlockPos owner = BASE.south();
        world.put(owner, light.getDefaultState().with(LightBlock.FACING, Direction.NORTH));
        Vec3d start = Vec3d.of(BASE).add(.5, .625, 3), end = start.add(0, 0, -4);
        var wall = world.getBlockState(BASE).getOutlineShape(world, BASE);
        var front = correct(world, start, new Vec3d(0, 0, -1), wall.raycast(start, end, BASE));
        require(front.getBlockPos().equals(owner), "Virtual editing post hid a light");
        var rear = wall.raycast(end, start, BASE);
        require(correct(world, end, new Vec3d(0, 0, 1), rear) == rear, "Picked through real layer");
        world.unavailable = true;
        require(correct(world, start, new Vec3d(0, 0, -1), null).getType() == HitResult.Type.MISS,
                "Picked across an unloaded chunk");
        world.unavailable = false;
        var obstruction = owner.south();
        world.put(obstruction, Blocks.TORCH.getDefaultState());
        var torch = world.getBlockState(obstruction).getOutlineShape(world, obstruction).raycast(start, end, obstruction);
        require(torch != null && correct(world, start, new Vec3d(0, 0, -1), torch) == torch,
                "Changed a nearer non-colliding Axiom target");
        world.put(obstruction, Blocks.STONE.getDefaultState());
        require(correct(world, start.add(0, 0, 1), new Vec3d(0, 0, -1), front).getBlockPos().equals(obstruction),
                "Accepted an out-of-cell Axiom hit through a nearer solid");
    }

    private static BlockHitResult correct(Fixture world, Vec3d start, Vec3d dir, BlockHitResult hit) {
        var marker = start.add(dir.multiply(64));
        if (hit == null) hit = BlockHitResult.createMissed(marker, Direction.UP, BlockPos.ofFloored(marker));
        return AxiomBuilderRaycast.correct(world, ShapeContext.absent(), start, dir, hit);
    }

    private static final class Fixture extends ClientWorld {
        Map<Long, FixtureChunk> chunks;
        boolean unavailable;
        private Fixture() { super(null, null, null, null, 0, 0, null, null, false, 0); }
        void put(BlockPos pos, BlockState state) {
            var chunk = chunks.computeIfAbsent(ChunkPos.toLong(pos), key -> {
                try {
                    var result = allocate(FixtureChunk.class);
                    result.sections = new ChunkSection[24];
                    Arrays.setAll(result.sections, i -> new ChunkSection(new PalettedContainer<>(Block.STATE_IDS,
                            Blocks.AIR.getDefaultState(), PalettedContainer.PaletteProvider.BLOCK_STATE), null));
                    return result;
                } catch (Exception failure) { throw new AssertionError(failure); }
            });
            chunk.getSection(getSectionIndex(pos.getY())).setBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15, state);
        }
        @Override public Chunk getChunk(int x, int z, ChunkStatus status, boolean create) {
            require(!create, "Builder ray must never load a chunk");
            return chunks.get(ChunkPos.toLong(x, z));
        }
        @Override public BlockState getBlockState(BlockPos pos) {
            var chunk = chunks.get(ChunkPos.toLong(pos));
            return chunk == null ? Blocks.AIR.getDefaultState() :
                    chunk.getSection(getSectionIndex(pos.getY())).getBlockState(pos.getX() & 15, pos.getY() & 15, pos.getZ() & 15);
        }
        @Override public boolean isChunkLoaded(BlockPos pos) { return !unavailable; }
        @Override public int getHeight() { return 384; }
        @Override public int getBottomY() { return -64; }
    }

    private static final class FixtureChunk extends WorldChunk {
        ChunkSection[] sections;
        private FixtureChunk() { super(null, new ChunkPos(0, 0)); }
        @Override public ChunkSection[] getSectionArray() { return sections; }
    }
}
