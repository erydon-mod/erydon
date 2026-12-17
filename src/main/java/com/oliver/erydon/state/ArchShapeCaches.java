package com.oliver.erydon.state;

import com.oliver.erydon.block.AlcoveBlock;
import com.oliver.erydon.block.ArchRomanesqueBlock;
import com.oliver.erydon.block.ArchModernBlock;
import com.oliver.erydon.block.ArchGothicBlock;
import com.oliver.erydon.block.ArchGeorgianBlock;
import com.oliver.erydon.block.CeilingBlock;
import com.oliver.erydon.block.CircularPilasterBlock;
import com.oliver.erydon.block.ColumnBlock;
import com.oliver.erydon.block.EktabronBlock;
import com.oliver.erydon.block.WindowArchBlock;
import net.minecraft.block.AbstractBlock;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.ShapeContext;
import net.minecraft.fluid.FluidState;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.world.EmptyBlockView;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;

/** Shares immutable collision/light metadata for explicitly supported state-only family geometry. */
public final class ArchShapeCaches {
    private static final Map<Key, Object> CACHE = new ConcurrentHashMap<>();
    private static final MethodHandle CONSTRUCTOR = constructor();

    private ArchShapeCaches() { }

    // Within each supported class, geometry, fluid and opacity determine the light fields.
    // CeilingBlock always returns zero opacity. Emitted light stays on the individual state.
    private record Key(Class<?> family, VoxelShape collision, VoxelShape sides, VoxelShape culling,
                       VoxelShape outline, FluidState fluid, boolean opaque, boolean modelOffset) { }

    public static Object create(BlockState state) {
        Block block = state.getBlock();
        Class<?> family = block.getClass();
        boolean singleShape = family == AlcoveBlock.class || family == CeilingBlock.class
                || family == WindowArchBlock.class || family == EktabronBlock.class
                || family == ColumnBlock.class || family == CircularPilasterBlock.class;
        if (!singleShape && family != ArchRomanesqueBlock.class && family != ArchModernBlock.class
                && family != ArchGothicBlock.class && family != ArchGeorgianBlock.class)
            return construct(state);
        var view = EmptyBlockView.INSTANCE;
        var pos = BlockPos.ORIGIN;
        boolean opaque = state.isOpaque();
        VoxelShape collision = block.getCollisionShape(state, view, pos, ShapeContext.absent());
        // Some families use one interaction shape for all three queries. Vanilla
        // skips culling faces for non-opaque states, so leave their render shapes lazy.
        Key key = new Key(family, collision,
                singleShape ? collision : state.getSidesShape(view, pos),
                singleShape && !opaque ? null : block.getCullingShape(state, view, pos),
                singleShape ? collision : state.getOutlineShape(view, pos),
                state.getFluidState(), opaque, state.hasModelOffset());
        return CACHE.computeIfAbsent(key, ignored -> construct(state));
    }

    public static int size() { return CACHE.size(); }

    private static Object construct(BlockState state) {
        try { return CONSTRUCTOR.invokeExact(state); }
        catch (RuntimeException | Error failure) { throw failure; }
        catch (Throwable failure) { throw new IllegalStateException("Cannot construct block shape cache", failure); }
    }

    private static MethodHandle constructor() {
        // Resolve by signature, avoiding hard-coded private names that differ between dev and production.
        for (Class<?> inner : AbstractBlock.AbstractBlockState.class.getDeclaredClasses()) {
            try {
                var constructor = inner.getDeclaredConstructor(BlockState.class);
                constructor.setAccessible(true);
                return MethodHandles.lookup().unreflectConstructor(constructor)
                        .asType(MethodType.methodType(Object.class, BlockState.class));
            } catch (NoSuchMethodException ignored) {
                // Other inner classes do not represent shape caches.
            } catch (IllegalAccessException failure) {
                throw new ExceptionInInitializerError(failure);
            }
        }
        throw new ExceptionInInitializerError("Block shape cache constructor not found");
    }
}
