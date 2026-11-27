package com.oliver.erydon.axiom;

import com.oliver.erydon.block.CorniceAssemblyBlock;
import com.oliver.erydon.block.DoubleCircularColumnBlock;
import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.StairsSpiralLargeBlock;
import com.oliver.erydon.client.ErydonBlockPick;
import com.oliver.erydon.item.PickedBlockProperties;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.item.Items;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.BlockPos;
import net.minecraft.world.BlockView;

import java.util.function.Consumer;

final class ErydonPickChecks {
    private ErydonPickChecks() {}

    static int verify(ServerWorld world, RegistryCases cases, AuditAssemblies assembly, Consumer<String> problem) {
        int checked = 0;
        for (var entry : cases.samples.entrySet()) {
            BlockState state = entry.getValue();
            Block block = state.getBlock();
            if (!PickedBlockProperties.owns(state) || block instanceof CorniceAssemblyBlock || block.asItem() == Items.AIR) continue;
            var plain = ErydonBlockPick.pick(world, entry.getKey(), state, false);
            var copy = ErydonBlockPick.pick(world, entry.getKey(), state, true);
            if (plain.getItem() != block.asItem() || plain.hasNbt() || copy.getItem() != block.asItem()) {
                problem.accept("Incorrect plain or configured pick for " + state);
                continue;
            }
            var tag = copy.getSubNbt("BlockStateTag");
            for (Property<?> property : state.getProperties()) {
                String actual = tag == null ? "" : tag.getString(property.getName());
                String expected = internalCoordinate(block, property.getName()) ? "" : value(state, property);
                if (!actual.equals(expected)) problem.accept("Wrong " + property.getName() + " in property pick of " + state);
            }
            checked++;
        }
        verifySettings(world, assembly.authored, problem);
        return checked;
    }

    static void verifyClient(BlockView client, AuditAssemblies assembly, Consumer<String> problem) {
        verifySettings(client, assembly.authored, problem);
    }

    private static void verifySettings(BlockView world, BlockPos origin, Consumer<String> problem) {
        int[] values = {1, 1, 1, 1, 3, 5, 2, 0};
        for (int i = 0; i < values.length; i++) {
            BlockPos pos = origin.east(i);
            BlockState state = world.getBlockState(pos);
            var copy = ErydonBlockPick.pick(world, pos, state, true);
            var tag = copy.getSubNbt("erydon:authored_settings");
            if (tag == null || values[i] != tag.getInt("value") || i == 6 && tag.getInt("span") != 2) {
                problem.accept(world.getClass().getSimpleName() + " property pick lost a lock, width or span at " + pos);
            }
        }
    }

    private static boolean internalCoordinate(Block block, String name) {
        if (block instanceof DoubleCircularColumnBlock) return name.equals("part_x") || name.equals("part_z") || name.equals("section");
        if (block instanceof EktabronBlock) return name.equals("part") || name.equals("section");
        return block instanceof StairsSpiralLargeBlock && name.equals("part");
    }

    private static <T extends Comparable<T>> String value(BlockState state, Property<T> property) {
        return property.name(state.get(property));
    }
}
