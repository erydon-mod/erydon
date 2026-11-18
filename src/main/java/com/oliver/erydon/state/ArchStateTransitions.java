package com.oliver.erydon.state;

import com.google.common.collect.ForwardingTable;
import com.google.common.collect.ImmutableTable;
import com.google.common.collect.Table;
import com.oliver.erydon.block.ArchRomanesqueBlock;
import com.oliver.erydon.block.ArchRomanesqueBlock.Arrangement;
import net.minecraft.state.property.Property;

import java.lang.ref.WeakReference;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/** Shares canonical destinations instead of allocating a dense matrix for every arch state. */
public final class ArchStateTransitions<S> extends ForwardingTable<Property<?>, Comparable<?>, S> {
    private static final ThreadLocal<Factory<?>> FACTORY = new ThreadLocal<>();
    private final Index<S> index;
    private final int state;

    private ArchStateTransitions(Index<S> index, int state) {
        this.index = index;
        this.state = state;
    }

    @SuppressWarnings("unchecked")
    public static <S> Table<Property<?>, Comparable<?>, S> create(
            Map<Map<Property<?>, Comparable<?>>, S> states, Map<Property<?>, Comparable<?>> entries) {
        Factory<S> factory = (Factory<S>) FACTORY.get();
        if (factory == null || factory.source.get() != states) {
            factory = new Factory<>(new WeakReference<>(states), new Index<>(states, entries));
            FACTORY.set(factory);
        }
        return new ArchStateTransitions<>(factory.index, factory.index.encode(entries));
    }

    @Override public S get(Object row, Object column) {
        for (int i = 0; i < index.properties.size(); i++) {
            if (!index.properties.get(i).equals(row)) continue;
            int next = index.valueIndex(i, column);
            if (next < 0) return null;
            int current = state / index.strides[i] % index.values.get(i).size();
            return next == current ? null : index.destination(state + (next-current) * index.strides[i]);
        }
        return null;
    }

    // Vanilla only calls get(). Preserve the complete read-only Table contract for integrations.
    @Override protected Table<Property<?>, Comparable<?>, S> delegate() {
        ImmutableTable.Builder<Property<?>, Comparable<?>, S> builder = ImmutableTable.builder();
        for (int i = 0; i < index.properties.size(); i++) {
            Property<?> property = index.properties.get(i);
            for (Comparable<?> value : index.values.get(i)) {
                S target = get(property, value);
                if (target != null) builder.put(property, value, target);
            }
        }
        return builder.build();
    }

    private record Factory<S>(WeakReference<Map<Map<Property<?>, Comparable<?>>, S>> source, Index<S> index) { }

    private static final class ArrangementLookup {
        private static final int[] INDEXES = create();

        private static int[] create() {
            // EnumProperty may enumerate values in a different order from Enum.ordinal().
            int[] indexes = new int[Arrangement.values().length];
            Arrays.fill(indexes, -1);
            int index = 0;
            for (Arrangement value : ArchRomanesqueBlock.ARRANGEMENT.getValues()) {
                indexes[value.ordinal()] = index++;
            }
            return indexes;
        }
    }

    private static final class Index<S> {
        final List<Property<?>> properties;
        final List<List<? extends Comparable<?>>> values = new ArrayList<>();
        final int[] strides;
        final Object[] states;
        final int arrangementProperty;

        Index(Map<Map<Property<?>, Comparable<?>>, S> source, Map<Property<?>, Comparable<?>> sample) {
            properties = List.copyOf(sample.keySet());
            strides = new int[properties.size()];
            int arrangement = -1;
            int size = 1;
            for (int i = 0; i < properties.size(); i++) {
                strides[i] = size;
                Property<?> property = properties.get(i);
                List<? extends Comparable<?>> choices = List.copyOf(property.getValues());
                if (choices.get(0) instanceof Arrangement && property == ArchRomanesqueBlock.ARRANGEMENT) {
                    arrangement = i;
                }
                values.add(choices);
                size = Math.multiplyExact(size, choices.size());
            }
            arrangementProperty = arrangement;
            states = new Object[size];
            source.forEach((entries, target) -> states[encode(entries)] = target);
        }

        int valueIndex(int propertyIndex, Object value) {
            if (propertyIndex == arrangementProperty && value instanceof Arrangement arrangement) {
                return ArrangementLookup.INDEXES[arrangement.ordinal()];
            }
            return values.get(propertyIndex).indexOf(value);
        }

        int encode(Map<Property<?>, Comparable<?>> entries) {
            int result = 0;
            for (int i = 0; i < properties.size(); i++) {
                int value = valueIndex(i, entries.get(properties.get(i)));
                if (value < 0) throw new IllegalArgumentException("Invalid arch state");
                result += value * strides[i];
            }
            return result;
        }

        @SuppressWarnings("unchecked") S destination(int encoded) { return (S) states[encoded]; }
    }
}
