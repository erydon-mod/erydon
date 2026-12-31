package com.oliver.erydon.state;

import com.google.common.collect.ImmutableMap;
import com.mojang.datafixers.util.Pair;
import com.oliver.erydon.block.*;
import it.unimi.dsi.fastutil.objects.Object2IntOpenHashMap;
import net.minecraft.state.property.Property;

import java.util.ArrayList;
import java.util.Collection;
import java.util.List;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.concurrent.atomic.AtomicReferenceArray;

/** One immutable property map per tuple. Blocks and transition destinations stay owner-specific. */
public final class ArchPropertyMaps {
    private static final Map<Class<?>, ArchPropertyMaps> POOLS = new ConcurrentHashMap<>();

    // Only these exact classes have a fixed schema across finishes. The two arch
    // pairs differ by the reflected property and must never share the same pool.
    private static Class<?> family(Class<?> type) {
        if (type == ArchRomanesqueBlock.class || type == ArchGeorgianBlock.class) return ArchRomanesqueBlock.class;
        if (type == ArchModernBlock.class || type == ArchGothicBlock.class) return ArchModernBlock.class;
        if (type == ArchLayerBlock.class || type == DiagonalWallBlock.class || type == CeilingBlock.class || type == AlcoveBlock.class
                || type == EktabronBlock.class || type == WindowArchBlock.class
                || type == ColumnBlock.class || type == CircularPilasterBlock.class) return type;
        return null;
    }

    public static boolean compact(Object owner) {
        return owner instanceof ArchRomanesqueBlock || family(owner.getClass()) != null;
    }

    public static ArchPropertyMaps pool(Object owner, List<Pair<Property<?>, Comparable<?>>> tuple) {
        Class<?> family = family(owner.getClass());
        if (family == null) return null;
        ArchPropertyMaps pool = POOLS.get(family);
        if (pool != null) return pool;
        var properties = new ArrayList<Property<?>>(tuple.size());
        for (var pair : tuple) properties.add(pair.getFirst());
        var created = new ArchPropertyMaps(properties, true);
        var previous = POOLS.putIfAbsent(family, created);
        return previous == null ? created : previous;
    }

    static ArchPropertyMaps layout(Object owner, Map<Property<?>, Comparable<?>> sample) {
        Class<?> family = owner == null ? null : family(owner.getClass());
        ArchPropertyMaps pool = family == null ? null : POOLS.get(family);
        if (pool != null && pool.properties.size() == sample.size()) {
            int i = 0;
            for (var property : sample.keySet()) {
                if (pool.properties.get(i++) != property) return new ArchPropertyMaps(sample.keySet(), false);
            }
            return pool;
        }
        return new ArchPropertyMaps(sample.keySet(), false);
    }

    final List<Property<?>> properties;
    final List<List<? extends Comparable<?>>> values = new ArrayList<>();
    final int[] strides;
    final int size;
    private final List<Object2IntOpenHashMap<Object>> indexes = new ArrayList<>();
    private final AtomicReferenceArray<ImmutableMap<?, ?>> maps;

    private ArchPropertyMaps(Collection<Property<?>> schema, boolean pooled) {
        properties = List.copyOf(schema);
        strides = new int[properties.size()];
        for (Property<?> property : properties) {
            var choices = List.copyOf(property.getValues());
            values.add(choices);
            // Avoid scanning large domains (arches, Ektabron parts and ceiling layouts).
            Object2IntOpenHashMap<Object> lookup = null;
            if (choices.size() > 8) {
                lookup = new Object2IntOpenHashMap<>(choices.size());
                lookup.defaultReturnValue(-1);
                for (int i = 0; i < choices.size(); i++) lookup.put(choices.get(i), i);
            }
            indexes.add(lookup);
        }
        // Vanilla varies the last property fastest. This also lets the transition
        // builder reuse slots in order, after checking the actual map identity.
        int count = 1;
        for (int i = properties.size() - 1; i >= 0; i--) {
            strides[i] = count;
            count = Math.multiplyExact(count, values.get(i).size());
        }
        size = count;
        maps = pooled ? new AtomicReferenceArray<>(size) : null;
    }

    int valueIndex(int property, Object value) {
        var lookup = indexes.get(property);
        return lookup == null ? values.get(property).indexOf(value) : lookup.getInt(value);
    }

    public int key(List<Pair<Property<?>, Comparable<?>>> tuple) {
        if (tuple.size() != properties.size()) return -1;
        int result = 0;
        for (int i = 0; i < tuple.size(); i++) {
            var pair = tuple.get(i);
            if (pair.getFirst() != properties.get(i)) return -1;
            int value = valueIndex(i, pair.getSecond());
            if (value < 0) return -1;
            result += value * strides[i];
        }
        return result;
    }

    int slot(Map<Property<?>, Comparable<?>> entries, int expected) {
        if (maps != null && expected < size && maps.get(expected) == entries) return expected;
        int result = 0;
        for (int i = 0; i < properties.size(); i++) {
            int value = valueIndex(i, entries.get(properties.get(i)));
            if (value < 0) throw new IllegalArgumentException("Invalid property value for " + properties.get(i));
            result += value * strides[i];
        }
        return result;
    }

    public ImmutableMap<?, ?> get(int key) {
        return maps.get(key);
    }

    public ImmutableMap<?, ?> remember(int key, ImmutableMap<?, ?> map) {
        var existing = maps.compareAndExchange(key, null, map);
        return existing == null ? map : existing;
    }
}
