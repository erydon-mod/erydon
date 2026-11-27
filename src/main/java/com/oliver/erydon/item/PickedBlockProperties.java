package com.oliver.erydon.item;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.block.DoubleCircularColumnBlock;
import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.EktabronLayout;
import com.oliver.erydon.block.LayerMultifaceBlock;
import com.oliver.erydon.block.StairsSpiralLargeBlock;
import com.oliver.erydon.state.AuthoredBlockSettings;
import com.oliver.erydon.util.BlockStateTagHelper;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.BlockItem;
import net.minecraft.item.ItemStack;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.registry.Registries;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;

public final class PickedBlockProperties {
    private static final String SETTINGS = "erydon:authored_settings";
    private static final String COPIED_FACES = "erydon:copied_faces";
    private static final String DIAMETER = "erydon:ektabron_diameter";

    private PickedBlockProperties() { }

    public static boolean owns(BlockState state) {
        return Erydon.MOD_ID.equals(Registries.BLOCK.getId(state.getBlock()).getNamespace());
    }

    public static ItemStack stackFor(BlockView world, BlockPos pos, BlockState state, boolean copy) {
        ItemStack stack = new ItemStack(state.getBlock());
        if (!copy || stack.isEmpty()) return stack;
        NbtCompound properties = new NbtCompound();
        for (Property<?> property : state.getProperties()) {
            if (canPlace(state.getBlock(), property)) putProperty(properties, state, property);
        }
        if (!properties.isEmpty()) stack.setSubNbt("BlockStateTag", properties);
        if (state.getBlock() instanceof LayerMultifaceBlock) stack.getOrCreateNbt().putBoolean(COPIED_FACES, true);
        if (state.getBlock() instanceof EktabronBlock) {
            stack.getOrCreateNbt().putByte(DIAMETER, (byte) EktabronLayout.part(state.get(EktabronBlock.PART)).diameter());
        }
        NbtCompound settings = AuthoredBlockSettings.capture(world, pos, state);
        if (settings != null) stack.setSubNbt(SETTINGS, settings);
        return stack;
    }

    // These coordinates belong to the structure assembled at the destination.
    private static boolean canPlace(Block block, Property<?> property) {
        if (block instanceof DoubleCircularColumnBlock) return property != DoubleCircularColumnBlock.X
                && property != DoubleCircularColumnBlock.Z && property != DoubleCircularColumnBlock.SECTION;
        if (block instanceof EktabronBlock) return property != EktabronBlock.PART && property != EktabronBlock.SECTION;
        return !(block instanceof StairsSpiralLargeBlock) || property != StairsSpiralLargeBlock.PART;
    }

    private static <T extends Comparable<T>> void putProperty(NbtCompound out, BlockState state, Property<T> property) {
        out.putString(property.getName(), property.name(state.get(property)));
    }

    public static boolean copiedFaces(ItemStack stack) {
        return stack.getNbt() != null && stack.getNbt().getBoolean(COPIED_FACES);
    }

    public static int ektabronDiameter(ItemStack stack) {
        return stack.getNbt() != null ? stack.getNbt().getByte(DIAMETER) : 0;
    }

    public static void restoreSettings(ServerWorld world, BlockPos pos, ItemStack stack) {
        NbtCompound nbt = stack.getNbt();
        if (nbt == null || !nbt.contains(SETTINGS, NbtElement.COMPOUND_TYPE)) return;
        BlockState placed = world.getBlockState(pos);
        if (!(stack.getItem() instanceof BlockItem item) || !placed.isOf(item.getBlock()) || !owns(placed)) return;
        BlockState picked = BlockStateTagHelper.applyBlockStateTag(placed, stack);
        // Several families settle their shape in onPlaced. Install the copied lock
        // before exposing the selected shape to neighbours, including in Axiom.
        AuthoredBlockSettings.apply(world, pos, picked, nbt.getCompound(SETTINGS));
        if (picked != placed) world.setBlockState(pos, picked, Block.NOTIFY_ALL);
    }
}
