package com.oliver.erydon.state;

import com.google.common.collect.ImmutableMap;
import com.mojang.datafixers.util.Pair;
import com.oliver.erydon.block.ArchGeorgianBlock;
import com.oliver.erydon.block.ArchGothicBlock;
import com.oliver.erydon.block.ArchModernBlock;
import com.oliver.erydon.block.ArchRomanesqueBlock;
import net.minecraft.state.property.Property;
import net.minecraft.util.math.Direction;

import java.util.List;
import java.util.concurrent.atomic.AtomicReferenceArray;

import static com.oliver.erydon.block.ArchRomanesqueBlock.*;

public final class ArchPropertyMaps {
    private ArchPropertyMaps() { }

    // StateManager supplies tuples in property-name order. Never share a tuple
    // with a different schema or order, including changes introduced by mods.
    public static int key(Object owner, List<Pair<Property<?>, Comparable<?>>> tuple) {
        Class<?> type = owner.getClass();
        if (type != ArchRomanesqueBlock.class && type != ArchModernBlock.class
                && type != ArchGothicBlock.class && type != ArchGeorgianBlock.class) return -1;
        if (tuple.size() != 5 || tuple.get(0).getFirst() != ARRANGEMENT
                || tuple.get(1).getFirst() != FACING || tuple.get(2).getFirst() != REFLECTED
                || tuple.get(3).getFirst() != WATERLOGGED || tuple.get(4).getFirst() != WIDTH) return -1;

        int arrangement = ((Arrangement) tuple.get(0).getSecond()).ordinal();
        int facing = ((Direction) tuple.get(1).getSecond()).getHorizontal();
        int reflected = (Boolean) tuple.get(2).getSecond() ? 1 : 0;
        int wet = (Boolean) tuple.get(3).getSecond() ? 1 : 0;
        int width = (Integer) tuple.get(4).getSecond();
        return (((arrangement * 4 + facing) * 2 + reflected) * 2 + wet) * 6 + width - 1;
    }

    // Initialize only after a matching arch is constructed, outside vanilla bootstrap.
    private static final class Pool {
        static final AtomicReferenceArray<ImmutableMap<?, ?>> MAPS =
                new AtomicReferenceArray<>(Arrangement.values().length * 4 * 2 * 2 * 6);
    }

    public static ImmutableMap<?, ?> get(int key) {
        return Pool.MAPS.get(key);
    }

    public static ImmutableMap<?, ?> remember(int key, ImmutableMap<?, ?> map) {
        var existing = Pool.MAPS.compareAndExchange(key, null, map);
        return existing == null ? map : existing;
    }
}
