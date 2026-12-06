package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.Entity;
import net.minecraft.util.hit.HitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockView;
import net.minecraft.world.RaycastContext;

import java.util.Map;

final class InteractionRayChecks {
    private InteractionRayChecks() {}

    static void run(CopingBlock coping, Entity entity) {
        var origin = BlockPos.ORIGIN;
        var solid = Blocks.STONE.getDefaultState();
        var cap = coping.getDefaultState().with(CopingBlock.SURFACE, CopingBlock.Surface.FLAT)
                .with(CopingBlock.FACING, Direction.EAST).with(CopingBlock.OFFSET, false);
        var view = CopingPlacementLaunchProbe.view(Map.of(origin.east(2), cap, origin.east(), solid));
        var hit = view.raycast(ray(new Vec3d(.5, .1, .5), new Vec3d(3, .1, .5), entity));
        require(hit.getBlockPos().equals(origin.east()), "A cap behind a stone wall stole its hit");

        var fixture = new LightPendantBlock(Block.Settings.copy(Blocks.STONE).nonOpaque());
        var rod = fixture.getDefaultState().with(LightPendantBlock.PART, LightPendantBlock.Part.ROD);
        view = CopingPlacementLaunchProbe.view(Map.of(origin, rod));
        hit = view.raycast(ray(new Vec3d(.25, 1.25, .5), new Vec3d(.625, .5, .5), entity));
        require(hit.getType() == HitResult.Type.BLOCK && hit.getSide() == Direction.WEST, "Pendant rod lost its side click");
        var lamp = rod.with(LightPendantBlock.PART, LightPendantBlock.Part.BOTTOM)
                .with(LightPendantBlock.BODY, LightPendantBlock.Body.LARGE);
        view = CopingPlacementLaunchProbe.view(Map.of(origin, lamp));
        // A west arm from the native large body has x=-9.48 and z=8.04 model pixels.
        hit = view.raycast(ray(new Vec3d(-9.48 / 16, 2, 8.04 / 16), new Vec3d(-9.48 / 16, -1, 8.04 / 16), entity));
        require(hit.getType() == HitResult.Type.BLOCK && hit.getBlockPos().equals(origin), "Pendant arm was lost in its halo cell");

        var chimney = new ChimneyBlock(Block.Settings.copy(Blocks.STONE).nonOpaque());
        var upper = chimney.getDefaultState().with(ChimneyBlock.PART, ChimneyBlock.ChimneyPart.LARGE_UPPER);
        view = CopingPlacementLaunchProbe.view(Map.of(origin, upper));
        var rim = view.raycast(ray(new Vec3d(.08, .5, .5), new Vec3d(.3, .5, .5), entity));
        require(rim.getType() == HitResult.Type.BLOCK, "Circular chimney wall missing");
        require(view.raycast(ray(new Vec3d(.5, 2, .5), new Vec3d(.5, -1, .5), entity)).getType() == HitResult.Type.MISS,
                "Chimney flue closed");
        require(upper.getCollisionShape(view, origin).isEmpty(), "Chimney lost walk-through behaviour");

        var dynamic = new Block(Block.Settings.copy(Blocks.STONE).dynamicBounds()) {
            @Override public VoxelShape getCollisionShape(BlockState state, BlockView world, BlockPos pos, ShapeContext context) {
                return world.getBlockState(pos.down()).isOf(Blocks.STONE) ? VoxelShapes.fullCube() : VoxelShapes.empty();
            }
        };
        var cover = new CoverBlock(Block.Settings.copy(Blocks.STONE)).getDefaultState().with(CoverBlock.ATTACH, Direction.DOWN);
        view = CopingPlacementLaunchProbe.view(Map.of(origin.down(), dynamic.getDefaultState(), origin.down(2), solid));
        require(CorniceAssembly.supported(view, origin, cover), "Shared cover ignored its dynamic support");
        view = CopingPlacementLaunchProbe.view(Map.of(origin.down(), dynamic.getDefaultState()));
        require(!CorniceAssembly.supported(view, origin, cover), "Shared cover accepted a missing support face");
        chunkBoundary(cover, rod, entity);
    }

    private static void chunkBoundary(BlockState cover, BlockState rod, Entity entity) {
        var world = CorniceAssemblyLaunchChecks.world();
        var edge = new BlockPos(15, 1, 15);
        var neighbour = edge.east();
        // A compatibility hook may inspect blocks, fluids and entities from inside a shape query.
        var support = new Block(Block.Settings.copy(Blocks.STONE).dynamicBounds()) {
            @Override public VoxelShape getCollisionShape(BlockState state, BlockView view, BlockPos pos, ShapeContext context) {
                require(view.getBlockEntity(neighbour) == null && view.getFluidState(neighbour).isEmpty(), "Unexpected neighbour");
                return view.getBlockState(neighbour).isOf(Blocks.STONE) ? VoxelShapes.fullCube() : VoxelShapes.empty();
            }
        };
        world.states.put(edge.down(), support.getDefaultState());
        world.states.put(neighbour, Blocks.STONE.getDefaultState());
        world.states.put(edge, rod);
        require(CorniceAssembly.supported(world, edge, cover), "Ready neighbour was hidden from a dynamic support");
        require(GeorgianWallSlopeResolver.partForSupport(world, edge.down()) == GeorgianWallSlopeResolver.Part.LOWER,
                "Georgian rail lost the loaded full-height support");
        world.unloadedChunks.add(net.minecraft.util.math.ChunkPos.toLong(neighbour));
        require(!CorniceAssembly.supported(world, edge, cover), "Shape hook read the pending chunk");
        require(GeorgianWallSlopeResolver.partForSupport(world, edge.down()) == GeorgianWallSlopeResolver.Part.NONE,
                "Georgian rail read through the pending chunk");
        var context = ray(Vec3d.ofCenter(edge).add(-.9, 0, 0), Vec3d.ofCenter(edge), entity);
        require(OverhangingPartRaycast.closest(world, context, edge, rod, null) == null, "Unavailable owner generated a hit");
        int reads = world.reads, entityReads = world.entityReads;
        try {
            java.util.concurrent.CompletableFuture.runAsync(() -> {
                require(OverhangingPartRaycast.closest(world, context, edge, rod, null) == null, "Worker picked an owner");
                require(!CorniceAssembly.supported(world, edge, cover), "Worker read a support");
            }).get(5, java.util.concurrent.TimeUnit.SECONDS);
        } catch (Exception failure) { throw new AssertionError("Shape queried or waited for a server chunk", failure); }
        require(reads == world.reads && entityReads == world.entityReads, "Worker accessed server-owned data");
        var cornice = net.minecraft.registry.Registries.BLOCK.get(new net.minecraft.util.Identifier("erydon", "glacium_cornice_modern"))
                .getDefaultState().with(CorniceBlock.SHAPE, CorniceBlock.CorniceShape.DIAGONAL_PRIMARY);
        var moulding = new BlockPos(13, 1, 13);
        world.states.put(moulding, cornice);
        int returns = 0;
        for (Direction face : Direction.Type.HORIZONTAL) {
            var mount = moulding.offset(face);
            world.unloadedChunks.clear();
            world.states.put(mount, Blocks.STONE.getDefaultState());
            var withStone = CorniceConnections.placedComponents(world, cornice, moulding);
            world.states.put(mount, support.getDefaultState());
            require(CorniceConnections.placedComponents(world, cornice, moulding).equals(withStone), "Loaded dynamic wall lost its cornice return");
            if (withStone.size() > 1) returns++;
            world.unloadedChunks.add(net.minecraft.util.math.ChunkPos.toLong(neighbour));
            require(CorniceConnections.placedComponents(world, cornice, moulding).size() == 1, "Unpublished support created a return");
            world.states.remove(mount);
        }
        require(returns > 0, "Fixture missed all cornice returns");
        System.out.println("ERYDON_INTERACTION_CHUNK_BOUNDARY_OK");
    }

    private static RaycastContext ray(Vec3d start, Vec3d end, Entity entity) {
        return new RaycastContext(start, end, RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, entity);
    }

    private static void require(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
