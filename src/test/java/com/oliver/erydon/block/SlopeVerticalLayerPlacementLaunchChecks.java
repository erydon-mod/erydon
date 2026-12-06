package com.oliver.erydon.block;

import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.entity.EntityType;
import net.minecraft.entity.MarkerEntity;
import net.minecraft.fluid.Fluids;
import net.minecraft.item.BlockItem;
import net.minecraft.item.Item;
import net.minecraft.item.ItemStack;
import net.minecraft.item.ItemUsageContext;
import net.minecraft.nbt.NbtHelper;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.util.BlockMirror;
import net.minecraft.util.BlockRotation;
import net.minecraft.util.Hand;
import net.minecraft.util.Identifier;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.shape.VoxelShapes;
import net.minecraft.world.EmptyBlockView;
import net.minecraft.world.RaycastContext;

import static com.oliver.erydon.block.SlopeVerticalLayerBlock.*;

public final class SlopeVerticalLayerPlacementLaunchChecks {
    private SlopeVerticalLayerPlacementLaunchChecks() { }

    public static void run() {
        var layer = fixture("vertical_slope_layer_a");
        var other = fixture("vertical_slope_layer_b");
        BlockState a = layer.getBlock().getDefaultState(), b = other.getBlock().getDefaultState();
        require(a.getBlock().getStateManager().getStates().size() == 324, "Redundant slope-layer orientations were introduced");
        checkShapes(a, b);
        checkPlacement(layer, other);
        System.out.println("ERYDON_VERTICAL_SLOPE_LAYER_PLACEMENT_OK 162 poses, four placeable corners, eight paid steps per half, shared shapes and water/rotation/save checks");
    }

    private static void checkShapes(BlockState a, BlockState b) {
        var slope = new SlopeVerticalBlock(Block.Settings.copy(Blocks.STONE).nonOpaque());
        var view = EmptyBlockView.INSTANCE;
        var pos = BlockPos.ORIGIN;
        for (Diagonal diagonal : Diagonal.values()) for (int first = 0; first <= 8; first++) for (int second = 0; second <= 8; second++) {
            BlockState state = at(a, diagonal, first, second);
            var shape = state.getOutlineShape(view, pos);
            require(shape == at(b, diagonal, first, second).getCollisionShape(view, pos)
                            && shape == state.with(WATERLOGGED, true).getOutlineShape(view, pos),
                    "Geometry was duplicated between materials or water states");
            if (first == second) {
                var expected = first == 0 ? VoxelShapes.empty() : Block.createCuboidShape(0, 0, 0, 16, first * 2, 16);
                require(!VoxelShapes.matchesAnywhere(expected, shape, BooleanBiFunction.NOT_SAME), "Equal halves do not form a complete slab");
            } else {
                Direction corner = first > second ? diagonal.first() : diagonal.second();
                int tall = Math.max(first, second);
                var original = slope.getDefaultState().with(SlopeVerticalBlock.FACING, corner).getOutlineShape(view, pos);
                var upper = VoxelShapes.combine(original, Block.createCuboidShape(0, 0, 0, 16, tall * 2, 16), BooleanBiFunction.AND);
                if (Math.min(first, second) > 0) upper = VoxelShapes.union(upper,
                        Block.createCuboidShape(0, 0, 0, 16, Math.min(first, second) * 2, 16));
                require(!VoxelShapes.matchesAnywhere(upper, shape, BooleanBiFunction.NOT_SAME), "Half did not follow the existing slope footprint");
            }
            for (BlockRotation rotation : BlockRotation.values()) {
                BlockState rotated = state.rotate(rotation);
                require(layersAt(rotated, rotation.rotate(diagonal.first())) == first
                                && layersAt(rotated, rotation.rotate(diagonal.second())) == second,
                        "Rotation separated a slope corner from its height");
            }
            for (BlockMirror mirror : BlockMirror.values()) {
                BlockState mirrored = state.mirror(mirror);
                require(mirrored.mirror(mirror) == state, "A slope-layer mirror was not reversible");
                require(layersAt(mirrored, reflectedCorner(diagonal.first(), mirror)) == first
                                && layersAt(mirrored, reflectedCorner(diagonal.second(), mirror)) == second,
                        "Mirror separated a slope corner from its height");
            }
            require(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), NbtHelper.fromBlockState(state)) == state,
                    "A slope-layer state did not round-trip through saved block state NBT");
        }
    }

    private static void checkPlacement(BlockItem layer, BlockItem other) {
        var entity = new MarkerEntity(EntityType.MARKER, null);
        for (Direction first : Direction.Type.HORIZONTAL) {
            var world = CorniceAssemblyLaunchChecks.world();
            BlockPos owner = new BlockPos(15, 8, 15);
            world.states.put(owner.down(), Blocks.STONE.getDefaultState());
            world.states.put(owner, Blocks.WATER.getDefaultState());
            ItemStack stack = new ItemStack(layer, 17);
            Vec3d firstCentre = centre(owner, first);
            Vec3d secondCentre = centre(owner, first.getOpposite());
            require(use(world, stack, new BlockHitResult(firstCentre, Direction.UP, owner.down(), false)), "Failed first paid slope-layer placement");
            require(layersAt(world.getBlockState(owner), first) == 1, "Initial quadrant did not select the expected triangle");
            require(world.getFluidState(owner).getFluid() == Fluids.WATER, "Partial layer did not preserve its water");
            BlockState initial = world.getBlockState(owner);

            ItemStack wrongMaterial = new ItemStack(other, 2);
            var emptyHalfHit = ray(world, entity, secondCentre);
            require(emptyHalfHit.getBlockPos().equals(owner.down()), "Empty diagonal half blocked the floor ray");
            require(!use(world, wrongMaterial, emptyHalfHit) && wrongMaterial.getCount() == 2 && world.getBlockState(owner) == initial,
                    "Different material was accepted into an existing cell");
            require(use(world, stack, emptyHalfHit), "Could not start the opposite half using its floor");
            for (int height = 1; height < 8; height++) {
                require(use(world, stack, ray(world, entity, firstCentre)), "A top click did not add one paid layer");
                require(layersAt(world.getBlockState(owner), first) == height + 1
                        && layersAt(world.getBlockState(owner), first.getOpposite()) == 1,
                        "Growing the first half changed the opposite half");
            }

            var diagonal = world.getBlockState(owner).get(DIAGONAL);
            Vec3d middle = Vec3d.ofCenter(owner);
            Vec3d from = middle.add(secondCentre.subtract(firstCentre));
            Vec3d toward = middle.add(firstCentre.subtract(secondCentre));
            var step = world.raycast(new RaycastContext(from, toward, RaycastContext.ShapeType.OUTLINE,
                    RaycastContext.FluidHandling.NONE, entity));
            require(step.getBlockPos().equals(owner) && step.getSide().getAxis().isHorizontal(), "Diagonal step ray missed its owning block");
            require(use(world, stack, step) && layersAt(world.getBlockState(owner), first.getOpposite()) == 2,
                    "Clicking the diagonal step did not grow the lower half");
            for (int height = 2; height < 8; height++) {
                require(use(world, stack, ray(world, entity, secondCentre)), "A top click did not add a paid layer to the second half");
                require(layersAt(world.getBlockState(owner), first.getOpposite()) == height + 1,
                        "Second half did not grow by exactly one eighth");
            }
            BlockState full = at(layer.getBlock().getDefaultState(), diagonal, 8, 8);
            require(world.getBlockState(owner) == full && world.getFluidState(owner).isEmpty(), "Full paid stack did not become a dry 8/8 + 8/8 cube");
            require(full.getCollisionShape(world, owner) == VoxelShapes.fullCube()
                            && full.getOpacity(world, owner) == world.getMaxLightLevel()
                            && !full.isTransparent(world, owner)
                            && !((SlopeVerticalLayerBlock) layer.getBlock()).canFillWithFluid(world, owner, full, Fluids.WATER),
                    "Full cube did not have its solid collision, light, or fluid behavior");
            require(stack.getCount() == 1 && world.writes.size() == 1 && world.writes.contains(owner),
                    "A legal full stack did not consume exactly sixteen items inside one block space");
            require(use(world, stack, ray(world, entity, firstCentre)) && world.getBlockState(owner) == full
                            && world.getBlockState(owner.up()).isOf(layer.getBlock()),
                    "A full half should permit starting a new layer above");

            var blocked = CorniceAssemblyLaunchChecks.world();
            blocked.states.put(owner, initial);
            blocked.placementAllowed = false;
            ItemStack paid = new ItemStack(layer, 2);
            require(!use(blocked, paid, ray(blocked, entity, firstCentre)) && paid.getCount() == 2
                            && blocked.getBlockState(owner) == initial,
                    "Blocked growth consumed the item or changed the block");
        }
    }

    private static BlockItem fixture(String name) {
        var id = new Identifier("erydon_vertical_layer_probe", name);
        Block block = Registry.register(Registries.BLOCK, id, new SlopeVerticalLayerBlock(Block.Settings.copy(Blocks.STONE).nonOpaque()));
        block.getStateManager().getStates().forEach(BlockState::initShapeCache);
        return Registry.register(Registries.ITEM, id, new BlockItem(block, new Item.Settings()));
    }

    private static BlockState at(BlockState state, Diagonal diagonal, int first, int second) {
        return state.with(DIAGONAL, diagonal).with(FIRST_LAYERS, first).with(SECOND_LAYERS, second);
    }

    private static Direction reflectedCorner(Direction corner, BlockMirror mirror) {
        return switch (mirror) {
            case NONE -> corner;
            case LEFT_RIGHT -> switch (corner) {
                case NORTH -> Direction.WEST;
                case SOUTH -> Direction.EAST;
                case EAST -> Direction.SOUTH;
                default -> Direction.NORTH;
            };
            case FRONT_BACK -> switch (corner) {
                case NORTH -> Direction.EAST;
                case SOUTH -> Direction.WEST;
                case EAST -> Direction.NORTH;
                default -> Direction.SOUTH;
            };
        };
    }

    private static Vec3d centre(BlockPos pos, Direction corner) {
        double x = corner == Direction.NORTH || corner == Direction.WEST ? .2 : .8;
        double z = corner == Direction.NORTH || corner == Direction.EAST ? .2 : .8;
        return Vec3d.of(pos).add(x, 0, z);
    }

    private static BlockHitResult ray(CorniceAssemblyLaunchChecks.MemoryWorld world, MarkerEntity entity, Vec3d point) {
        return world.raycast(new RaycastContext(point.add(0, 2.5, 0), point.add(0, -1, 0),
                RaycastContext.ShapeType.OUTLINE, RaycastContext.FluidHandling.NONE, entity));
    }

    private static boolean use(CorniceAssemblyLaunchChecks.MemoryWorld world, ItemStack stack, BlockHitResult hit) {
        return stack.getItem().useOnBlock(new ItemUsageContext(world, null, Hand.MAIN_HAND, stack, hit)).isAccepted();
    }

    private static void require(boolean valid, String message) {
        if (!valid) throw new AssertionError(message);
    }
}
