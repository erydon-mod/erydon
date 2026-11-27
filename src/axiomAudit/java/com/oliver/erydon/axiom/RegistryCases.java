package com.oliver.erydon.axiom;

import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.EktabronLayout;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.registry.Registries;
import net.minecraft.state.property.Property;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;

import java.util.ArrayList;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/** Enumerates actual registrations, including internal and itemless blocks, from both running mods. */
final class RegistryCases {
    final Map<BlockPos, BlockState> samples = new LinkedHashMap<>();
    final Map<Identifier, Integer> ids = new LinkedHashMap<>();
    final Set<String> families = new LinkedHashSet<>();
    static final BlockPos MIN = new BlockPos(3, 96, 3);
    static final int WIDTH = 32;

    RegistryCases() {
        var keys = Registries.BLOCK.getIds().stream()
                .filter(id -> id.getNamespace().equals("erydon") || id.getNamespace().equals("daedalon"))
                .sorted(Comparator.comparing(Identifier::toString)).toList();
        for (var id : keys) {
            Block block = Registries.BLOCK.get(id);
            // Preserve alias lineage without counting one registered object twice.
            if (!id.equals(Registries.BLOCK.getId(block))) continue;
            BlockState defaultState = block.getDefaultState();
            Set<BlockState> states = new LinkedHashSet<>();
            states.add(defaultState);
            var props = defaultState.getProperties().stream().sorted(Comparator.comparing(Property::getName)).toList();
            String family = block.getClass().getName() + props;
            // One simultaneous asymmetric sample for every material, style and registration.
            BlockState asymmetric = defaultState;
            for (Property<?> p : props) asymmetric = alternate(asymmetric, p);
            states.add(asymmetric);
            // Include every value of each property on each distinct implementation and state schema.
            if (families.add(family)) {
                for (Property<?> p : props) for (Object v : p.getValues()) {
                    states.add(with(defaultState, p, (Comparable<?>) v));
                }
            }
            ids.put(id, states.size());
            for (BlockState state : states) {
                int i = samples.size();
                samples.put(MIN.add(i % WIDTH, i / (WIDTH * WIDTH), (i / WIDTH) % WIDTH), state);
            }
        }
        for (String namespace : List.of("erydon", "daedalon")) {
            if (ids.keySet().stream().noneMatch(id -> id.getNamespace().equals(namespace)))
                throw new AssertionError("Missing registered namespace " + namespace);
        }
    }

    private static <T extends Comparable<T>> BlockState alternate(BlockState state, Property<T> p) {
        for (T value : p.getValues()) if (!value.equals(state.get(p))) return state.with(p, value);
        return state;
    }

    @SuppressWarnings({"unchecked","rawtypes"})
    private static BlockState with(BlockState state, Property p, Comparable value) { return state.with(p, value); }

    static String registryId(BlockState state) { return Registries.BLOCK.getId(state.getBlock()).toString(); }

    /** Independent quarter-turn: map world directions, connection slots, axes and square footprint offsets. */
    static List<String> rotationErrors(BlockState original, BlockState actual) {
        List<String> problems = new ArrayList<>();
        if (actual == null || actual.getBlock() != original.getBlock()) {
            problems.add("ID changed");
            return problems;
        }
        var manager = original.getBlock().getStateManager();
        for (Property<?> src : original.getProperties()) {
            String name = src.getName();
            String value = propertyValue(original, src);
            String into = switch (name) {
                case "north" -> "east"; case "east" -> "south";
                case "south" -> "west"; case "west" -> "north";
                case "north_east" -> "south_east"; case "south_east" -> "south_west";
                case "south_west" -> "north_west"; case "north_west" -> "north_east";
                default -> name;
            };
            String mask = MaskRotationOracle.expected(original, src);
            if (mask != null) {
                value = mask;
            } else if (original.get(src) instanceof Direction d) {
                if (d.getAxis().isHorizontal()) value = d.rotateYClockwise().asString();
            } else if (name.equals("axis")) {
                if (value.equals("x")) value = "z";
                else if (value.equals("z")) value = "x";
            } else if (name.equals("rotation") && src.getValues().size() == 16 && original.get(src) instanceof Integer v) {
                value = Integer.toString((v + 4) % 16);
            } else if (src == EktabronBlock.PART) {
                var part = EktabronLayout.part(original.get(EktabronBlock.PART));
                value = Integer.toString(EktabronLayout.partIndex(part.diameter(), -part.z(), part.x()));
            } else if (name.equals("part_x") || name.equals("offset_x")) {
                Property<?> z = manager.getProperty(name.replace("_x", "_z"));
                if (z != null) {
                    int max = src.getValues().stream().mapToInt(v -> (Integer) v).max().orElseThrow();
                    value = Integer.toString(max - (Integer) original.get(z));
                }
            } else if (name.equals("part_z") || name.equals("offset_z")) {
                Property<?> x = manager.getProperty(name.replace("_z", "_x"));
                if (x != null) value = propertyValue(original, x);
            } else if (name.equals("capital_orientation") && src.getValues().size() == 4
                    && src.parse("diagonal_135").isPresent()) {
                value = switch (value) {
                    case "straight" -> "straight_90";
                    case "straight_90" -> "straight";
                    case "diagonal" -> "diagonal_135";
                    case "diagonal_135" -> "diagonal";
                    default -> throw new AssertionError(value);
                };
            }
            Property<?> dest = manager.getProperty(into);
            if (dest != null && !propertyValue(actual, dest).equals(value)) {
                problems.add(into + " expected " + value + " got " + propertyValue(actual, dest));
            }
        }
        return problems;
    }

    private static <T extends Comparable<T>> String propertyValue(BlockState state, Property<T> p) {
        return p.name(state.get(p));
    }
}
