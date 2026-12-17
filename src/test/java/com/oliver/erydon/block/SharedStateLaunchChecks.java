package com.oliver.erydon.block;

import com.oliver.erydon.state.ArchStateTransitions;
import net.fabricmc.loader.api.FabricLoader;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.registry.Registry;
import net.minecraft.state.State;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.function.Supplier;
import java.util.function.UnaryOperator;

import static com.oliver.erydon.block.DoubleColumnRepairLaunchProbe.require;
import static com.oliver.erydon.block.WideArchLaunchProbe.verifiedShapeCache;

/** Property values may be shared across stones, but transitions must stay on the selected stone. */
final class SharedStateLaunchChecks {
    private SharedStateLaunchChecks() { }

    static void run() throws Exception {
        pair("wall_georgian", 5184, () -> new DiagonalWallBlock(AbstractBlock.Settings.create()), null);
        pair("ektabron", 1792, () -> new EktabronBlock(AbstractBlock.Settings.create()),
                state -> state.with(EktabronBlock.PART, 223).with(EktabronBlock.WATERLOGGED, true));
        pair("window_arch", 512, () -> new WindowArchBlock(AbstractBlock.Settings.create().nonOpaque()),
                state -> state.with(WindowArchBlock.OPEN, true).with(WindowArchBlock.SILL, true));
        pair("column_square", 128, () -> new ColumnBlock(AbstractBlock.Settings.create()),
                state -> state.with(ColumnBlock.PART, ColumnBlock.ColumnPart.CAPITAL));
        pair("column_circular", 128, () -> new ColumnBlock(AbstractBlock.Settings.create().nonOpaque()),
                state -> state.with(ColumnBlock.BASE_ORIENTATION, ColumnBlock.Orientation.DIAGONAL));
        pair("column_circular_pilaster", 512, () -> new CircularPilasterBlock(AbstractBlock.Settings.create().nonOpaque()),
                state -> state.with(CircularPilasterBlock.FACING, Direction.WEST));
    }

    private static void pair(String suffix, int count, Supplier<Block> create, UnaryOperator<BlockState> shape)
            throws Exception {
        Block first = Registry.register(Registries.BLOCK, new Identifier("erydon", "borealis_" + suffix), create.get());
        Block second = Registry.register(Registries.BLOCK, new Identifier("erydon", "brectite_" + suffix), create.get());
        verifyStates(first, second, count);
        if (shape != null) {
            require(verifiedShapeCache(shape.apply(first.getDefaultState()))
                            == verifiedShapeCache(shape.apply(second.getDefaultState())),
                    "Equivalent stones duplicated a shape cache for " + suffix);
        }
    }

    static void verifyStates(Block first, Block second, int count) throws Exception {
        var source = first.getStateManager().getStates();
        var target = second.getStateManager().getStates();
        var id = Registries.BLOCK.getId(second);
        require(source.size() == count && target.size() == count, "State count changed for " + id);
        boolean ferrite = FabricLoader.getInstance().isModLoaded("ferritecore");
        boolean pooled = !ferrite && Boolean.parseBoolean(System.getProperty("erydon.arch.sharePropertyMaps", "true"));
        if (!ferrite && !(second instanceof EktabronBlock && Boolean.getBoolean("erydon.arch.foreignInitializer"))) {
            var field = State.class.getDeclaredField("withTable");
            field.setAccessible(true);
            require(field.get(second.getDefaultState()) instanceof ArchStateTransitions, "Dense transitions for " + id);
        }

        // Rebuild each matching state through with(), including high part indices and unusual wall connections.
        for (int i = 0; i < count; i++) {
            BlockState original = source.get(i), expected = target.get(i);
            if (pooled) require(original.getEntries() == expected.getEntries(), "Duplicate property maps for " + id);
            BlockState actual = second.getDefaultState();
            for (Property<?> property : first.getStateManager().getProperties()) {
                actual = copyProperty(actual, original, property);
            }
            require(original.isOf(first) && actual.isOf(second) && actual == expected
                            && actual.getEntries().equals(original.getEntries()),
                    "Material transition changed owner or values for " + id + " at state " + i);
        }
    }

    private static <T extends Comparable<T>> BlockState copyProperty(BlockState target, BlockState source, Property<T> key) {
        return target.with(key, source.get(key));
    }
}
