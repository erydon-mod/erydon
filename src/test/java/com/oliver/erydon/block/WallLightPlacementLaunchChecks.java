package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MarkerEntity;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.BlockCollisionSpliterator;
import net.minecraft.world.RaycastContext;

/** Actual paid placement, saved states, collision and mixed-in rays at every eighth-depth support. */
public final class WallLightPlacementLaunchChecks {
    private WallLightPlacementLaunchChecks() { }

    public static void run() {
        WallLightBlock light = new WallLightBlock(Block.Settings.copy(Blocks.STONE).nonOpaque());
        Identifier id = new Identifier("erydon_wall_light_probe", "light_wall");
        Registry.register(Registries.BLOCK, id, light);
        BlockItem item = Registry.register(Registries.ITEM, id, new BlockItem(light, new Item.Settings()));
        Block[] layers = {new LayerVerticalBlock(Block.Settings.copy(Blocks.STONE)),
                new LayerVerticalTranslucentBlock(Block.Settings.copy(Blocks.GLASS))};
        for (int i = 0; i < layers.length; i++) Registry.register(Registries.BLOCK,
                new Identifier("erydon_wall_light_probe", "layer_" + i), layers[i]);
        light.getStateManager().getStates().forEach(BlockState::initShapeCache);
        for (Block layer : layers) layer.getStateManager().getStates().forEach(BlockState::initShapeCache);
        require(light.getStateManager().getStates().size() == 32, "Published compact wall-light state schema changed");
        MarkerEntity entity = new MarkerEntity(EntityType.MARKER, null);
        int placements = 0, rays = 0, collisions = 0;
        BlockPos supportPos = new BlockPos(15, 6, 15);
        for (Block layer : layers) for (Direction layerFacing : Direction.Type.HORIZONTAL)
            for (int count = 1; count <= 8; count++) for (Direction outward : Direction.Type.HORIZONTAL)
                for (LightBlock.Style style : LightBlock.Style.values()) for (LightBlock.Frame frame : LightBlock.Frame.values())
                    for (boolean lit : new boolean[]{false, true}) {
                        var world = CorniceAssemblyLaunchChecks.world();
                        BlockState support = layer.getDefaultState().with(LayerVerticalBlock.FACING, layerFacing)
                                .with(LayerVerticalBlock.LAYERS, count);
                        world.states.put(supportPos, support);
                        BlockPos owner = supportPos.offset(outward);
                        BlockState inherited = light.getDefaultState().with(LightBlock.FACING, outward.getOpposite())
                                .with(LightBlock.STYLE, style).with(LightBlock.FRAME, frame).with(LightBlock.LIT, lit);
                        world.states.put(owner.down(), inherited);
                        Box bounds = support.getCollisionShape(world, supportPos).getBoundingBox();
                        Vec3d local = faceCentre(bounds, outward);
                        Vec3d hitPos = Vec3d.of(supportPos).add(local.x, .625, local.z);
                        ItemStack stack = new ItemStack(item, 2);
                        var use = new ItemUsageContext(world, null, Hand.MAIN_HAND, stack,
                                new BlockHitResult(hitPos, outward, supportPos, false));
                        require(item.useOnBlock(use).isAccepted() && stack.getCount() == 1,
                                "Paid wall light failed an exposed vertical layer face: " + support + " " + outward);
                        BlockState placed = world.getBlockState(owner);
                        require(placed == inherited && world.getBlockState(supportPos) == support,
                                "Placement changed frame/style/lit/facing or overwrote its support");
                        require(world.writes.stream().allMatch(owner::equals), "Placement wrote outside the adjacent owner cell");
                        require(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), NbtHelper.fromBlockState(placed)) == placed,
                                "Layer mounting changed saved block states");
                        require(placed.exceedsCube(), "Dynamic layer mounting lost native overhang collision admission");
                        for (double transverse : new double[]{-.15, 0, .15}) {
                            Vec3d target = Vec3d.of(supportPos).add(local.x, transverse == 0 ? .625 : .875, local.z)
                                    .add(-outward.getOffsetZ() * transverse, 0, outward.getOffsetX() * transverse);
                            Vec3d start = target.add(outward.getOffsetX() * .75, 0, outward.getOffsetZ() * .75);
                            Vec3d end = target.add(-outward.getOffsetX() * .05, 0, -outward.getOffsetZ() * .05);
                            var hit = world.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.OUTLINE,
                                    RaycastContext.FluidHandling.NONE, entity));
                            require(hit.getBlockPos().equals(owner), "Actual world ray lost a translated or diagonal fixture: " + support + " " + outward);
                            rays++;
                            if (transverse != 0) {
                                Vec3d overhang = target.add(outward.getOffsetX() * .1875, 0, outward.getOffsetZ() * .1875);
                                require(collisionOwner(world, owner, overhang), "Actual collision skipped a diagonal shade overhang");
                                collisions++;
                            }
                        }
                        var physical = placed.getCollisionShape(world, owner, ShapeContext.absent());
                        var box = physical.getBoundingBoxes().get(physical.getBoundingBoxes().size() - 1);
                        Vec3d point = Vec3d.of(owner).add(box.getCenter());
                        require(collisionOwner(world, owner, point), "Actual engine collision skipped a translated fixture owner");
                        collisions++;
                        BlockState resized = support.with(LayerVerticalBlock.LAYERS, 9 - count);
                        world.states.put(supportPos, resized);
                        require(light.getStateForNeighborUpdate(placed, outward.getOpposite(), resized, world, owner, supportPos) == placed,
                                "Layer resizing dropped a valid light or rewrote its saved state");
                        require(WallLightSupport.offset(world, owner, placed) == WallLightMount.forLayer(outward.getOpposite(), layerFacing, 9 - count),
                                "Resized support left a stale fixture translation");
                        world.states.put(supportPos, Blocks.AIR.getDefaultState());
                        require(light.getStateForNeighborUpdate(placed, outward.getOpposite(), Blocks.AIR.getDefaultState(),
                                world, owner, supportPos).isAir(), "Removed layer retained a floating fixture");
                        placements++;
                    }
        System.out.println("ERYDON_WALL_LIGHT_LAYERS_OK placements=" + placements + " rays=" + rays
                + " collisions=" + collisions + " depth=1..8 types=solid+translucent savedStates=32 unchanged=true");
        WallLightShapeSafetyLaunchChecks.run(light, layers);
    }

    private static Vec3d faceCentre(Box bounds, Direction side) {
        return new Vec3d(side == Direction.WEST ? bounds.minX : side == Direction.EAST ? bounds.maxX : (bounds.minX + bounds.maxX) / 2,
                0, side == Direction.NORTH ? bounds.minZ : side == Direction.SOUTH ? bounds.maxZ : (bounds.minZ + bounds.maxZ) / 2);
    }

    private static boolean collisionOwner(CorniceAssemblyLaunchChecks.MemoryWorld world, BlockPos owner, Vec3d point) {
        Box query = new Box(point.x - .001, point.y - .001, point.z - .001,
                point.x + .001, point.y + .001, point.z + .001);
        var collision = new BlockCollisionSpliterator<BlockPos>(world, null, query, false, (pos, shape) -> pos.toImmutable());
        boolean found = false;
        while (collision.hasNext()) found |= collision.next().equals(owner);
        return found;
    }

    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }
}
