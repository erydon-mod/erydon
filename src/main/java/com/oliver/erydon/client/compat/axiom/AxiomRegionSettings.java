package com.oliver.erydon.client.compat.axiom;

import com.oliver.erydon.state.AuthoredBlockSettings;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.block.Block;
import net.minecraft.util.math.BlockPos;

import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.ArrayList;
import java.util.List;
import java.util.Set;

/** Bridges Axiom's own region history without a required Axiom dependency. */
public final class AxiomRegionSettings {
    private static final MethodHandle CUSTOM_BLOCKS;
    private static final MethodHandle UNDO_TARGET;
    private static final MethodHandle CAN_READ;

    static {
        try {
            var lookup = MethodHandles.publicLookup();
            ClassLoader loader = AxiomRegionSettings.class.getClassLoader();
            Class<?> config = Class.forName("com.moulberry.axiom.ServerConfig", false, loader);
            Class<?> client = Class.forName("com.moulberry.axiom.AxiomClient", false, loader);
            Class<?> permission = Class.forName("com.moulberry.axiom.restrictions.AxiomPermission", false, loader);
            Object readPermission = permission.getField("CHUNK_REQUESTBLOCKENTITY").get(null);
            CAN_READ = MethodHandles.insertArguments(
                    lookup.findStatic(client, "hasPermission", MethodType.methodType(boolean.class, permission)), 0, readPermission);
            MethodHandle getConfig;
            try {
                getConfig = lookup.findStaticGetter(client, "serverConfig", config);
            } catch (NoSuchFieldException olderAxiom) {
                Class<?> axiom = Class.forName("com.moulberry.axiom.Axiom", false, loader);
                var instance = lookup.findStatic(axiom, "getInstance", MethodType.methodType(axiom));
                getConfig = MethodHandles.filterReturnValue(instance, lookup.findGetter(axiom, "serverConfig", config));
            }
            CUSTOM_BLOCKS = MethodHandles.filterReturnValue(getConfig,
                    lookup.findVirtual(config, "blocksWithCustomData", MethodType.methodType(Set.class)));
            Class<?> target = Class.forName("com.moulberry.axiom.utils.RegionHelper$NbtTarget", false, loader);
            UNDO_TARGET = lookup.findConstructor(target, MethodType.methodType(void.class, boolean.class, int.class, int.class, int.class))
                    .asType(MethodType.methodType(Object.class, boolean.class, int.class, int.class, int.class));
        } catch (ReflectiveOperationException e) {
            throw new IllegalStateException("Axiom region settings API unavailable", e);
        }
    }

    private AxiomRegionSettings() {}

    public static boolean captures(Block block) {
        if (!AuthoredBlockSettings.supports(block)) return false;
        try {
            return (boolean)CAN_READ.invokeExact() && ((Set<?>)CUSTOM_BLOCKS.invokeExact()).contains(block);
        } catch (Throwable e) {
            throw new IllegalStateException("Could not read Axiom custom block-data registry", e);
        }
    }

    public static void queueUndo(Long2ObjectMap<List<Object>> requests, int x, int y, int z) {
        try {
            Object target = UNDO_TARGET.invokeExact(false, x, y, z);
            requests.computeIfAbsent(BlockPos.asLong(x, y, z), ignored -> new ArrayList<>()).add(target);
        } catch (Throwable e) {
            throw new IllegalStateException("Could not queue Axiom undo settings", e);
        }
    }
}
