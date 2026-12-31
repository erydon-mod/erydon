package com.oliver.erydon.block;

import com.oliver.erydon.block.entity.ArchLayerBlockEntity;
import com.oliver.erydon.block.entity.ModBlockEntities;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.ShapeContext;
import net.minecraft.client.render.block.BlockModels;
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
import net.minecraft.util.hit.BlockHitResult;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.EmptyBlockView;

import java.util.ArrayList;

import static com.oliver.erydon.block.ArchRomanesqueBlock.*;
import static com.oliver.erydon.block.DoubleColumnRepairLaunchProbe.require;
import static net.minecraft.state.property.Properties.LAYERS;

final class ArchLayerLaunchChecks {
    private ArchLayerLaunchChecks() {}

    static void fullStartup() {
        ModBlockEntities.registerArchLayers();
        int count = 0;
        for (var block : Registries.BLOCK) if (block instanceof ArchLayerBlock layer) {
            var id = Registries.BLOCK.getId(layer);
            var original = layer.sourceState(layer.getDefaultState(), ArchLayerBlock.Cell.SINGLE).getBlock();
            require(id.getPath().replace("_arch_layer_", "_arch_").equals(Registries.BLOCK.getId(original).getPath()),
                    "Wrong source " + id);
            require(layer.getLootTableId().getPath().equals("blocks/" + id.getPath()), "Wrong drops " + id);
            require(Registries.ITEM.get(id) instanceof BlockItem item && item.getBlock() == block, "Missing item " + id);
            require(ModBlockEntities.archLayer().supports(layer.getDefaultState()), "Unknown arch layer " + id);
            var states = layer.getStateManager().getStates();
            require(states.size() == 128, "Layout multiplied states " + id);
            var shared = BlockModels.getModelId(layer.getDefaultState());
            for (var state : states) {
                state.initShapeCache();
                require(shared.equals(BlockModels.getModelId(state)), "Model per pose " + id);
            }
            count++;
        }
        require(count == 648, "Incomplete stone range " + count);
        System.out.println("ERYDON_ARCH_LAYER_REGISTRY_OK items=" + count + " states=" + count * 128);
    }

    static void run(ArchRomanesqueBlock[] families) throws Exception {
        var layers = new ArrayList<ArchLayerBlock>();
        for (var family : families) for (int i = 0; i < 2; i++) {
            var id = new Identifier("erydon_test", "arch_layer_" + layers.size());
            var layer = Registry.register(Registries.BLOCK, id, new ArchLayerBlock(Block.Settings.copy(Blocks.STONE), family));
            layer.getStateManager().getStates().forEach(BlockState::initShapeCache);
            Registry.register(Registries.ITEM, id, new BlockItem(layer, new Item.Settings()));
            layers.add(layer);
        }
        ModBlockEntities.registerArchLayers();
        for (int i = 0; i < families.length; i++) for (var front : Direction.Type.HORIZONTAL) {
            var first = layers.get(2*i);
            var second = layers.get(2*i+1);
            placement(first, second, front);
            for (int width = 1; width <= 7; width++) layout(families[i], first, second, front, width);
        }
        System.out.println("ERYDON_ARCH_LAYERS_OK 4 styles, 4 facings, 8 depths, mixed finishes, spans 1..7, removal, wet and mirrored NBT");
    }

    private static void placement(ArchLayerBlock layer, ArchLayerBlock other, Direction front) throws Exception {
        var world = CorniceAssemblyLaunchChecks.world();
        var pos = new BlockPos(15, 20, 15);
        var board = new LayerVerticalBlock(Block.Settings.copy(Blocks.STONE));
        var upright = pos.up(5);
        world.states.put(upright, board.getDefaultState().with(FACING, front.getOpposite()));
        use(world, new ItemStack(layer), upright, Direction.UP);
        require(world.getBlockState(upright.up()).get(FACING) == front, "Failed to follow vertical layer");
        var back = pos.offset(front.getOpposite());
        world.states.put(back, Blocks.STONE.getDefaultState());
        world.states.put(pos, Blocks.WATER.getDefaultState());
        var stack = new ItemStack(layer, 10);
        use(world, stack, back, front);
        for (int depth = 1; depth <= 8; depth++) {
            if (depth > 1) use(world, stack, pos, front);
            var state = world.getBlockState(pos);
            require(state.isOf(layer) && state.get(FACING) == front && state.get(LAYERS) == depth
                    && state.get(WATERLOGGED) && stack.getCount() == 10 - depth, "Paid wet stack lost pose at " + depth);
            var shape = state.getCollisionShape(world, pos);
            var axis = front.getAxis();
            var source = layer.sourceState(state, world, pos).getCollisionShape(EmptyBlockView.INSTANCE, pos);
            require(Math.abs(shape.getMin(axis) - ArchLayerBlock.depth(front, depth, source.getMin(axis))) < 1e-7
                    && Math.abs(shape.getMax(axis) - ArchLayerBlock.depth(front, depth, source.getMax(axis))) < 1e-7,
                    "Collision drifted from depth");
            if (depth == 2) {
                var player = LayerPlacementLaunchChecks.player(world);
                player.sneaking = true;
                player.held = new ItemStack(layer, 3);
                var hit = new BlockHitResult(Vec3d.ofCenter(pos), front, pos, false);
                var separate = new ItemUsageContext(world, player, Hand.MAIN_HAND, player.held, hit);
                require(player.held.getItem().useOnBlock(separate).isAccepted()
                        && world.getBlockState(pos) == state && world.getBlockState(pos.offset(front)).isOf(layer)
                        && world.getBlockState(pos.offset(front)).get(LAYERS) == 1 && player.held.getCount() == 2,
                        "Sneaking with the same arch should place the next arch separately");
                use(world, new ItemStack(other), pos, front.rotateYClockwise());
                var edge = world.getBlockState(pos.offset(front.rotateYClockwise()));
                require(edge.isOf(other) && edge.get(FACING) == front && edge.get(LAYERS) == 1, "Edge turned away");
                require(layer.sourceState(state, world, pos).get(WIDTH) == 2, "Mixed finish failed to join");
            }
        }
        use(world, stack, pos, Direction.UP);
        require(world.getBlockState(pos.up()).get(FACING) == front && world.getBlockState(pos).get(LAYERS) == 8,
                "Full stack wrapped to one");
        world.lifecycle = true;
        world.setBlockState(pos.offset(front.rotateYClockwise()), Blocks.AIR.getDefaultState(), Block.NOTIFY_ALL);
        var state = world.getBlockState(pos);
        require(layer.sourceState(state, world, pos).get(WIDTH) == 1 && state.get(LAYERS) == 8, "Removal lost depth or width");
    }

    private static void use(CorniceAssemblyLaunchChecks.MemoryWorld world, ItemStack stack, BlockPos pos, Direction face) {
        var hit = new BlockHitResult(Vec3d.ofCenter(pos), face, pos, false);
        require(stack.getItem().useOnBlock(new ItemUsageContext(world, null, Hand.MAIN_HAND, stack, hit)).isAccepted(),
                "Layer placement failed " + pos + " " + face);
    }

    private static void layout(ArchRomanesqueBlock family, ArchLayerBlock a, ArchLayerBlock b, Direction front, int width) {
        var world = CorniceAssemblyLaunchChecks.world();
        var right = family.getClusterRightDirection(front);
        var origin = new BlockPos(15, 100, 15);
        for (int x = 0; x < width; x++) for (int row = 0; row < 6; row++) {
            var block = x % 2 == 0 ? a : b;
            var pos = origin.offset(right, x).down(row);
            world.setBlockState(pos, block.getDefaultState().with(FACING, front).with(LAYERS, (x+row)%8+1), Block.NOTIFY_ALL);
        }
        require(a.recalcCluster(world, origin).positions().size() == width * 6, "Disconnected layer grid");
        for (int x = 0; x < width; x++) for (int row = 0; row < 6; row++) {
            var pos = origin.offset(right, x).down(row);
            var state = world.getBlockState(pos);
            var owner = (ArchLayerBlock) state.getBlock();
            var entity = (ArchLayerBlockEntity) world.getBlockEntity(pos);
            var full = owner.sourceState(state, world, pos);
            int span = Math.min(6, width - x/6*6);
            require(full.get(WIDTH) == span && full.get(ARRANGEMENT) == family.computeArrangement(span, 6, x%6, row, StyleSet.BASE)
                    && state.get(LAYERS) == (x+row)%8+1 && entity.getRenderAttachmentData() == full, "Wrong fitted section");
            require(NbtHelper.toBlockState(Registries.BLOCK.getReadOnlyWrapper(), NbtHelper.fromBlockState(state)) == state,
                    "State lost on save");
            if (full.getCollisionShape(world, pos).isEmpty()) {
                require(state.getCollisionShape(world, pos).isEmpty()
                        && !state.getOutlineShape(world, pos, ShapeContext.absent()).isEmpty(), "Void blocked or untargetable");
            }
            var saved = entity.createNbt();
            var moved = state.rotate(BlockRotation.CLOCKWISE_90).mirror(BlockMirror.FRONT_BACK);
            var copy = new ArchLayerBlockEntity(pos, moved);
            copy.readNbt(saved);
            require(copy.sourceState(moved) == full.rotate(BlockRotation.CLOCKWISE_90).mirror(BlockMirror.FRONT_BACK),
                    "Mirrored layer lost its owner " + full);
        }
    }
}
