package com.oliver.erydon.options;

import com.oliver.erydon.block.*;
import com.oliver.erydon.util.ClusterRecalcSafety;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.entity.player.PlayerEntity;
import net.minecraft.server.network.ServerPlayerEntity;
import net.minecraft.state.property.Properties;
import net.minecraft.state.property.Property;
import net.minecraft.util.Hand;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;
import net.minecraft.world.World;

import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Only expose settings a player can change without assigning structural roles by hand. */
public final class OptionPolicy {
    private OptionPolicy() {}

    public static BlockPos anchor(BlockView world, BlockPos pos) {
        BlockState state = world.getBlockState(pos);
        if (state.getBlock() instanceof DoubleCircularColumnBlock) {
            var corner = pos.add(-state.get(DoubleCircularColumnBlock.X), 0, -state.get(DoubleCircularColumnBlock.Z));
            if (world instanceof World level && !level.isChunkLoaded(corner)) return pos;
            var root = world.getBlockState(corner);
            if (root.isOf(state.getBlock()) && root.get(DoubleCircularColumnBlock.X) == 0
                    && root.get(DoubleCircularColumnBlock.Z) == 0) return corner;
        }
        if (state.getBlock() instanceof LightPendantBlock) {
            while (pos.getY() > world.getBottomY() && world.getBlockState(pos.down()).isOf(state.getBlock()))
                pos = pos.down();
        }
        return pos;
    }

    public static List<Property<?>> controls(BlockView world, BlockPos pos, BlockState state) {
        Block block = state.getBlock();
        if (block instanceof WindowArchBlock)
            return List.of(WindowArchBlock.GLASS, WindowArchBlock.SILL_ENABLED, WindowArchBlock.OPEN);
        if (block instanceof WindowFrenchGeorgianBlock || block instanceof WindowGothicBlock)
            return List.of(WindowArchBlock.GLASS, WindowFrenchGeorgianBlock.SILL_SIDE, WindowArchBlock.OPEN);
        if (block instanceof DoubleCircularColumnBlock) return List.of(ColumnBlock.CAPITAL, ColumnBlock.BASE);
        if (block instanceof ColumnBlock) {
            var family = ColumnComponents.family(state);
            if (state.get(ColumnBlock.PART) == ColumnBlock.ColumnPart.PLINTH)
                return List.of(ColumnComponents.turnsTogether(state) ? ColumnBlock.CAPITAL_ORIENTATION : ColumnBlock.BASE_ORIENTATION);
            if (family == ColumnComponents.Family.GOTHIC)
                return List.of(ColumnBlock.CAPITAL, ColumnBlock.CAPITAL_ORIENTATION);
            if (family == ColumnComponents.Family.SQUARE)
                return List.of(ColumnBlock.CAPITAL, ColumnBlock.BASE, ColumnBlock.CAPITAL_ORIENTATION);
            return state.get(ColumnBlock.CAPITAL).hasCapital()
                    ? List.of(ColumnBlock.CAPITAL, ColumnBlock.BASE, ColumnBlock.CAPITAL_ORIENTATION, ColumnBlock.BASE_ORIENTATION)
                    : List.of(ColumnBlock.CAPITAL, ColumnBlock.BASE, ColumnBlock.BASE_ORIENTATION);
        }
        if (block instanceof LightPendantBlock) return List.of(LightBlock.LIT, LightBlock.FRAME, LightPendantBlock.BODY);
        if (block instanceof WallLightBlock) return List.of(LightBlock.LIT, LightBlock.STYLE, LightBlock.FRAME);
        if (block instanceof LightBlock) return List.of(LightBlock.LIT, LightBlock.FRAME);
        if (block instanceof CoverBlock) return List.of(CoverBlock.LIGHT, CoverBlock.FINISH, CoverBlock.SIZE);
        if (block instanceof CeilingBlock) return List.of(CeilingBlock.LIGHT, CeilingBlock.FINISH);
        if (block instanceof OilBurnerBlock) return List.of(OilBurnerBlock.OFFSET, OilBurnerBlock.FACING);
        if (block instanceof SlopeVerticalLayerBlock)
            return List.of(SlopeVerticalLayerBlock.FIRST_LAYERS, SlopeVerticalLayerBlock.SECOND_LAYERS);
        if (block instanceof StackableLayer && state.contains(Properties.LAYERS)) return List.of(Properties.LAYERS);
        return List.of();
    }

    public static List<BlockState> choices(BlockView world, BlockPos pos, BlockState state, Property<?> property) {
        if (!controls(world, pos, state).contains(property)) return List.of();
        if (property == ColumnBlock.CAPITAL && state.getBlock() instanceof ColumnBlock) {
            var family = ColumnComponents.family(state);
            var visible = new ArrayList<BlockState>();
            var seen = new java.util.HashSet<String>();
            String current = ColumnComponents.capitalSuffix(state.get(ColumnBlock.CAPITAL), family);
            for (var capital : ColumnBlock.CapitalStyle.values()) {
                String suffix = ColumnComponents.capitalSuffix(capital, family);
                // Retain a saved alias as the representative of its actual model.
                if (seen.add(suffix)) visible.add(suffix.equals(current) ? state : state.with(ColumnBlock.CAPITAL, capital));
            }
            return List.copyOf(visible);
        }
        var values = Options.values(state, property);
        if (state.getBlock() instanceof SlopeVerticalLayerBlock) {
            return values.stream().filter(v -> {
                int sum = v.get(SlopeVerticalLayerBlock.FIRST_LAYERS) + v.get(SlopeVerticalLayerBlock.SECOND_LAYERS);
                return sum > 0 && (sum < 16 || !v.get(Properties.WATERLOGGED));
            }).toList();
        }
        return values;
    }

    public static BlockState cycle(BlockView world, BlockPos pos, BlockState state, Property<?> property, boolean reverse) {
        var values = choices(world, pos, state, property);
        int index = values.indexOf(state);
        return index < 0 ? state : values.get(Math.floorMod(index + (reverse ? -1 : 1), values.size()));
    }

    /** Let the off hand place its matching item when the primary hand is empty. */
    public static boolean primary(BlockState state, PlayerEntity player, Hand hand) {
        if (hand != Hand.MAIN_HAND || player.isSneaking()) return false;
        var held = player.getStackInHand(hand);
        return Options.primary(state, held) && (!held.isEmpty() || Options.primary(state, player.getStackInHand(Hand.OFF_HAND)));
    }

    public static boolean apply(ServerPlayerEntity player, BlockPos pos, BlockState expected, BlockState desired) {
        var world = player.getServerWorld();
        if (!editable(player, pos) || world.getBlockState(pos) != expected || !desired.isOf(expected.getBlock())
                || expected == desired) return false;
        var block = expected.getBlock();
        return ClusterRecalcSafety.run(world, () -> {
            if (block instanceof ColumnBlock column) return column.applyOptions(player, pos, expected, desired);
            if (block instanceof DoubleCircularColumnBlock wide) return wide.applyOptions(player, pos, expected, desired);
            if (block instanceof LightPendantBlock pendant) return pendant.applyOptions(player, pos, desired);
            if (block instanceof LightBlock lamp) return lamp.applyOptions(player, pos, expected, desired);
            if (block instanceof WindowArchBlock arch) return arch.applyOptions(player, pos, expected, desired);
            if (block instanceof WindowFrenchGeorgianBlock french) return french.applyOptions(player, pos, desired);
            if (block instanceof WindowGothicBlock gothic) return gothic.applyOptions(player, pos, desired);
            if (!(block instanceof CeilingBlock || block instanceof CoverBlock || block instanceof OilBurnerBlock
                    || block instanceof StackableLayer)) return false;
            return world.setBlockState(pos, desired, Block.NOTIFY_ALL);
        });
    }

    public static boolean editable(ServerPlayerEntity player, BlockPos pos) {
        var world = player.getServerWorld();
        return player.canModifyBlocks() && !world.isOutOfHeightLimit(pos) && world.isChunkLoaded(pos)
                && world.getWorldBorder().contains(pos) && world.canPlayerModifyAt(player, pos);
    }

    /** Complete every permission and chunk check before writing the first member. */
    public static boolean editable(ServerPlayerEntity player, Set<BlockPos> members) {
        return !members.isEmpty() && ClusterRecalcSafety.unsafeResult(members) == null
                && members.stream().allMatch(p -> editable(player, p));
    }
}
