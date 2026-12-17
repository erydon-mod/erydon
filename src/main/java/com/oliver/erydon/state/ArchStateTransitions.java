package com.oliver.erydon.state;

import com.google.common.collect.ForwardingTable;
import com.google.common.collect.ImmutableTable;
import com.google.common.collect.Table;
import net.minecraft.state.property.Property;

import java.lang.ref.WeakReference;
import java.util.Map;

/** Shares canonical destinations instead of allocating a dense matrix for every state. */
public final class ArchStateTransitions<S> extends ForwardingTable<Property<?>, Comparable<?>, S> {
    private static final ThreadLocal<Factory<?>> FACTORY = new ThreadLocal<>();
    private final Index<S> index;
    private final int state;

    private ArchStateTransitions(Index<S> index, int state) {
        this.index = index;
        this.state = state;
    }

    public static <S> Table<Property<?>, Comparable<?>, S> create(
            Map<Map<Property<?>, Comparable<?>>, S> states, Map<Property<?>, Comparable<?>> entries) {
        return create(null, states, entries);
    }

    @SuppressWarnings("unchecked")
    public static <S> Table<Property<?>, Comparable<?>, S> create(Object owner,
            Map<Map<Property<?>, Comparable<?>>, S> states, Map<Property<?>, Comparable<?>> entries) {
        Factory<S> factory = (Factory<S>) FACTORY.get();
        if (factory == null || factory.source.get() != states) {
            factory = new Factory<>(states, ArchPropertyMaps.layout(owner, entries));
            FACTORY.set(factory);
        }
        return new ArchStateTransitions<>(factory.index, factory.index.layout.slot(entries, factory.next++));
    }

    @Override public S get(Object row, Object column) {
        var layout = index.layout;
        for (int i = 0; i < layout.properties.size(); i++) {
            if (!layout.properties.get(i).equals(row)) continue;
            int next = layout.valueIndex(i, column);
            if (next < 0) return null;
            int current = state / layout.strides[i] % layout.values.get(i).size();
            return next == current ? null : index.destination(state + (next-current) * layout.strides[i]);
        }
        return null;
    }

    // Vanilla only calls get(). Preserve the complete read-only Table contract for integrations.
    @Override protected Table<Property<?>, Comparable<?>, S> delegate() {
        ImmutableTable.Builder<Property<?>, Comparable<?>, S> builder = ImmutableTable.builder();
        var layout = index.layout;
        for (int i = 0; i < layout.properties.size(); i++) {
            Property<?> property = layout.properties.get(i);
            for (Comparable<?> value : layout.values.get(i)) {
                S target = get(property, value);
                if (target != null) builder.put(property, value, target);
            }
        }
        return builder.build();
    }

    private static final class Factory<S> {
        final WeakReference<Map<Map<Property<?>, Comparable<?>>, S>> source;
        final Index<S> index;
        int next;

        Factory(Map<Map<Property<?>, Comparable<?>>, S> states, ArchPropertyMaps layout) {
            source = new WeakReference<>(states);
            index = new Index<>(states, layout);
        }
    }

    private static final class Index<S> {
        final ArchPropertyMaps layout;
        final Object[] states;

        Index(Map<Map<Property<?>, Comparable<?>>, S> source, ArchPropertyMaps layout) {
            this.layout = layout;
            states = new Object[layout.size];
            int expected = 0;
            for (var entry : source.entrySet()) {
                states[layout.slot(entry.getKey(), expected++)] = entry.getValue();
            }
        }

        @SuppressWarnings("unchecked") S destination(int encoded) { return (S) states[encoded]; }
    }
}
