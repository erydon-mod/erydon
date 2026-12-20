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
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Box;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.BlockCollisionSpliterator;
import net.minecraft.world.BlockView;
import net.minecraft.world.EmptyBlockView;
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
                new LayerVerticalTranslucentBlock(Block.Settings.copy(Blocks.GLASS)),
                new LayerMultifaceBlock(Block.Settings.copy(Blocks.STONE))};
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
                        BlockState support = singleFace(layer, layerFacing, count);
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
                        checkTranslatedShapes(world, owner, placed, supportPos, local, outward);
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
                + " collisions=" + collisions + " depth=1..8 types=solid+translucent+multiface savedStates=32 unchanged=true");
        WallLightShapeSafetyLaunchChecks.run(light, layers);

        Identifier modernId = new Identifier("erydon_wall_light_probe", "light_modern");
        LightBlock modern = Registry.register(Registries.BLOCK, modernId,
                new LightBlock(Block.Settings.copy(Blocks.STONE).nonOpaque()));
        BlockItem modernItem = Registry.register(Registries.ITEM, modernId, new BlockItem(modern, new Item.Settings()));
        modern.getStateManager().getStates().forEach(BlockState::initShapeCache);
        require(modern.getStateManager().getStates().size() == 512, "Published Modern light state schema changed");
        checkModernPlacement(modern, modernItem, layers, entity, supportPos);
        checkModernStack(modern, modernItem, layers[0], layers[2], supportPos);
        checkIneligibleMultiface(light, modern, layers[2], supportPos);
        checkMultifacePost(light, modern, layers[2], entity, supportPos);
        WallLightShapeSafetyLaunchChecks.run(modern, layers);
        AxiomBuilderRaycastLaunchChecks.run(light, modern, layers);
    }

    private static void checkModernPlacement(LightBlock modern, BlockItem item, Block[] layers,
                                             MarkerEntity entity, BlockPos supportPos) {
        int placements = 0;
        for (Block layer : layers) for (Direction layerFacing : Direction.Type.HORIZONTAL)
            for (int count = 1; count <= 8; count++) for (Direction outward : Direction.Type.HORIZONTAL) {
                var world = CorniceAssemblyLaunchChecks.world();
                BlockState support = singleFace(layer, layerFacing, count);
                world.states.put(supportPos, support);
                BlockPos owner = supportPos.offset(outward);
                Vec3d local = faceCentre(support.getCollisionShape(world, supportPos).getBoundingBox(), outward);
                Vec3d hitPos = Vec3d.of(supportPos).add(local.x, .625, local.z);
                ItemStack stack = new ItemStack(item, 2);
                var use = new ItemUsageContext(world, null, Hand.MAIN_HAND, stack,
                        new BlockHitResult(hitPos, outward, supportPos, false));
                require(item.useOnBlock(use).isAccepted() && stack.getCount() == 1,
                        "Paid Modern light failed an exposed vertical layer face: " + support + " " + outward);
                BlockState placed = world.getBlockState(owner);
                require(placed == modern.getDefaultState().with(LightBlock.FACING, outward.getOpposite())
                                && world.getBlockState(supportPos) == support && world.writes.stream().allMatch(owner::equals),
                        "Modern placement changed its supported state or wrote outside its owner cell");
                require(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), NbtHelper.fromBlockState(placed)) == placed,
                        "Layer mounting changed saved Modern light states");
                require(placed.exceedsCube(), "Dynamic Modern mounting lost native overhang collision admission");
                checkTranslatedShapes(world, owner, placed, supportPos, local, outward);

                Vec3d start = hitPos.add(outward.getOffsetX() * .75, 0, outward.getOffsetZ() * .75);
                Vec3d end = hitPos.add(-outward.getOffsetX() * .05, 0, -outward.getOffsetZ() * .05);
                var hit = world.raycast(new RaycastContext(start, end, RaycastContext.ShapeType.OUTLINE,
                        RaycastContext.FluidHandling.NONE, entity));
                require(hit.getBlockPos().equals(owner), "Actual world ray lost a mounted Modern light: " + support + " " + outward);

                for (LightBlock.Part part : LightBlock.Part.values()) for (LightBlock.Bracket bracket : LightBlock.Bracket.values()) {
                    BlockState variant = placed.with(LightBlock.PART, part).with(LightBlock.BRACKET, bracket);
                    checkTranslatedShapes(world, owner, variant, supportPos, local, outward);
                }

                var boxes = placed.getCollisionShape(world, owner).getBoundingBoxes();
                Vec3d point = Vec3d.of(owner).add(boxes.get(boxes.size() - 1).getCenter());
                require(collisionOwner(world, owner, point), "Actual engine collision skipped the Modern fixture owner");

                BlockState resized = singleFace(layer, layerFacing, 9 - count);
                world.states.put(supportPos, resized);
                require(modern.getStateForNeighborUpdate(placed, outward.getOpposite(), resized, world, owner, supportPos) == placed,
                        "Layer resizing dropped a valid Modern light or rewrote its saved state");
                Vec3d resizedFace = faceCentre(resized.getCollisionShape(world, supportPos).getBoundingBox(), outward);
                checkTranslatedShapes(world, owner, placed, supportPos, resizedFace, outward);
                world.states.put(supportPos, Blocks.AIR.getDefaultState());
                require(modern.getStateForNeighborUpdate(placed, outward.getOpposite(), Blocks.AIR.getDefaultState(),
                        world, owner, supportPos).isAir(), "Removed layer retained a floating Modern light");
                placements++;
            }
        System.out.println("ERYDON_MODERN_LIGHT_LAYERS_OK placements=" + placements
                + " depth=1..8 types=solid+translucent+multiface savedStates=512 unchanged=true");
    }

    private static void checkTranslatedShapes(BlockView world, BlockPos owner, BlockState state,
                                              BlockPos support, Vec3d face, Direction outward) {
        double x = support.getX() + face.x - owner.getX() - (1 - outward.getOffsetX()) / 2.0;
        double z = support.getZ() + face.z - owner.getZ() - (1 - outward.getOffsetZ()) / 2.0;
        VoxelShape unmounted = state.getOutlineShape(EmptyBlockView.INSTANCE, owner);
        VoxelShape expected = unmounted.offset(x, 0, z);
        VoxelShape mounted = state.getOutlineShape(world, owner);
        require(sameShape(expected, mounted),
                "Fixture outline did not meet the real support plane: " + state);
        require(state.getRaycastShape(world, owner) == mounted && state.getCollisionShape(world, owner) == mounted,
                "Fixture targeting and collision did not reuse the mounted outline: " + state);
        require(state.cycle(LightBlock.FRAME).cycle(LightBlock.LIT).getOutlineShape(world, owner) == mounted,
                "An equivalent frame or light level rebuilt the mounted outline: " + state);
    }

    private static boolean sameShape(VoxelShape first, VoxelShape second) {
        return !VoxelShapes.matchesAnywhere(first, second, BooleanBiFunction.NOT_SAME);
    }

    private static void checkModernStack(LightBlock modern, BlockItem item, Block vertical, Block multiface, BlockPos supportPos) {
        var world = CorniceAssemblyLaunchChecks.world();
        BlockPos upperSupport = supportPos.up();
        BlockPos bottom = supportPos.south();
        BlockPos top = bottom.up();
        BlockState matchingSupport = singleFace(multiface, Direction.NORTH, 2);
        world.states.put(supportPos, singleFace(vertical, Direction.NORTH, 2));
        world.states.put(upperSupport, matchingSupport);
        for (BlockPos support : new BlockPos[]{supportPos, upperSupport}) {
            ItemStack stack = new ItemStack(item, 2);
            var use = new ItemUsageContext(world, null, Hand.MAIN_HAND, stack,
                    new BlockHitResult(Vec3d.of(support).add(.5, .625, .25), Direction.SOUTH, support, false));
            require(item.useOnBlock(use).isAccepted() && stack.getCount() == 1, "Modern light stack missed a paid placement");
        }
        checkModernParts(world, bottom, top, true);

        world.states.put(upperSupport, matchingSupport.with(LayerMultifaceBlock.LAYERS, 4));
        modern.neighborUpdate(world.getBlockState(top), world, top, multiface, upperSupport, false);
        checkModernParts(world, bottom, top, false);

        world.states.put(upperSupport, matchingSupport);
        modern.neighborUpdate(world.getBlockState(top), world, top, multiface, upperSupport, false);
        checkModernParts(world, bottom, top, true);
    }

    private static void checkModernParts(BlockView world, BlockPos bottom, BlockPos top, boolean joined) {
        BlockState lower = world.getBlockState(bottom);
        BlockState upper = world.getBlockState(top);
        require(lower.get(LightBlock.PART) == (joined ? LightBlock.Part.BOTTOM : LightBlock.Part.SINGLE)
                        && upper.get(LightBlock.PART) == (joined ? LightBlock.Part.TOP : LightBlock.Part.SINGLE),
                "Modern lights must join only when their support offsets agree");
        require(lower.get(LightBlock.BRACKET) == (joined ? LightBlock.Bracket.HALF_TOP : LightBlock.Bracket.FULL)
                        && upper.get(LightBlock.BRACKET) == (joined ? LightBlock.Bracket.HALF_BOTTOM : LightBlock.Bracket.FULL),
                "Modern mounting brackets did not follow the updated stack");
    }

    private static void checkIneligibleMultiface(LightBlock wall, LightBlock modern, Block layer, BlockPos supportPos) {
        LightBlock[] lights = {wall, modern};
        for (int count = 1; count <= 8; count++) {
            BlockState empty = layer.getDefaultState().with(LayerMultifaceBlock.LAYERS, count);
            BlockState north = singleFace(layer, Direction.NORTH, count);
            BlockState[] supports = {empty, empty.with(LayerMultifaceBlock.UP, true), empty.with(LayerMultifaceBlock.DOWN, true),
                    north.with(LayerMultifaceBlock.SOUTH, true), north.with(LayerMultifaceBlock.EAST, true),
                    north.with(LayerMultifaceBlock.UP, true), north.with(LayerMultifaceBlock.DOWN, true)};
            for (BlockState support : supports) for (Direction outward : Direction.Type.HORIZONTAL) {
                var world = CorniceAssemblyLaunchChecks.world();
                world.states.put(supportPos, support);
                BlockPos owner = supportPos.offset(outward);
                boolean ordinarySupport = support.isSideSolidFullSquare(world, supportPos, outward);
                for (LightBlock light : lights) {
                    BlockState state = light.getDefaultState().with(LightBlock.FACING, outward.getOpposite());
                    require(state.canPlaceAt(world, owner) == ordinarySupport, "An ineligible multiface layer gained mounting support");
                    require(WallLightSupport.offset(world, owner, state) == WallLightMount.NONE,
                            "An ineligible multiface layer gained a displaced mounting plane: " + support);
                }
            }
        }
    }

    private static void checkMultifacePost(LightBlock wall, LightBlock modern, Block layer,
                                           MarkerEntity entity, BlockPos supportPos) {
        var world = CorniceAssemblyLaunchChecks.world();
        world.states.put(supportPos, singleFace(layer, Direction.NORTH, 1));
        BlockPos owner = supportPos.south();
        Vec3d start = Vec3d.of(supportPos).add(.5, .625, 1.75);
        Vec3d end = Vec3d.of(supportPos).add(.5, .625, .05);
        var ray = new RaycastContext(start, end, RaycastContext.ShapeType.OUTLINE,
                RaycastContext.FluidHandling.NONE, entity);
        var target = world.raycast(ray);
        require(target.getBlockPos().equals(supportPos) && target.getPos().z > supportPos.getZ() + .5,
                "The multiface edit post is no longer targetable where the fixture is absent");
        for (LightBlock light : new LightBlock[]{wall, modern}) {
            world.states.put(owner, light.getDefaultState().with(LightBlock.FACING, Direction.NORTH));
            require(world.raycast(ray).getBlockPos().equals(owner), "The virtual multiface post hid a mounted fixture");
            world.states.put(owner, Blocks.AIR.getDefaultState());
        }
        // From the opposite side the real veneer comes before the fixture and must remain selectable.
        var rear = new RaycastContext(Vec3d.of(supportPos).add(.5, .625, -.25), start,
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, entity);
        world.states.put(owner, modern.getDefaultState().with(LightBlock.FACING, Direction.NORTH));
        require(world.raycast(rear).getBlockPos().equals(supportPos), "Mounted light bypassed the real layer face");
    }

    static BlockState singleFace(Block layer, Direction layerFacing, int count) {
        BlockState state = layer.getDefaultState().with(LayerVerticalBlock.LAYERS, count);
        if (!(layer instanceof LayerMultifaceBlock)) return state.with(LayerVerticalBlock.FACING, layerFacing);
        return state.with(switch (layerFacing) {
            case NORTH -> LayerMultifaceBlock.NORTH;
            case SOUTH -> LayerMultifaceBlock.SOUTH;
            case EAST -> LayerMultifaceBlock.EAST;
            case WEST -> LayerMultifaceBlock.WEST;
            default -> throw new IllegalArgumentException("A single vertical face must be horizontal");
        }, true);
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
