package com.oliver.erydon.compat.axiom;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.mixin.compat.axiom.CompressedSettingsAccessor;
import com.oliver.erydon.state.AuthoredBlockSettings;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import net.minecraft.block.BlockState;
import net.minecraft.nbt.NbtCompound;
import net.minecraft.nbt.NbtElement;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import org.jetbrains.annotations.Nullable;

import java.io.ByteArrayOutputStream;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import java.util.concurrent.ConcurrentHashMap;

/** Axiom's normal, position-transformed NBT stream also carries registered non-block-entity custom data. */
public final class AxiomAuthoredSettings {
    private static final String KEY = "erydon:authored_settings";
    // Equal envelopes share compression. All values come from seven bounded, server-owned controls.
    private static final ConcurrentHashMap<NbtCompound, Object> ENCODED = new ConcurrentHashMap<>();

    private AxiomAuthoredSettings() {}

    private static final class Codec {
        static final MethodHandle COMPRESS = compressor();

        private static MethodHandle compressor() {
            try {
                Class<?> type = Class.forName("com.moulberry.axiom.world_modification.CompressedBlockEntity");
                var signature = MethodType.methodType(type, NbtCompound.class, ByteArrayOutputStream.class);
                return MethodHandles.publicLookup().findStatic(type, "compress", signature)
                        .asType(signature.changeReturnType(Object.class));
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Axiom custom data codec unavailable", e);
            }
        }
    }

    public static boolean capture(ServerWorld world, BlockPos pos, BlockState state, Long2ObjectMap<Object> result) {
        NbtCompound settings = AuthoredBlockSettings.capture(world, pos, state);
        if (settings == null) return false;
        Object encoded = ENCODED.computeIfAbsent(settings, value -> {
            NbtCompound payload = new NbtCompound();
            payload.put(KEY, value);
            try {
                return (Object)Codec.COMPRESS.invokeExact(payload, new ByteArrayOutputStream());
            } catch (Throwable e) {
                throw new IllegalStateException("Could not encode Axiom authored settings", e);
            }
        });
        result.put(pos.asLong(), encoded);
        return true;
    }

    public static void edited(ServerWorld world, BlockPos pos, BlockState before, BlockState after, @Nullable Object raw) {
        if (AuthoredBlockSettings.supports(before.getBlock()) && !AuthoredBlockSettings.sameFamily(before.getBlock(), after.getBlock())) {
            AuthoredBlockSettings.apply(world, pos, before, null);
        }
        if (raw instanceof CompressedSettingsAccessor compressed && AuthoredBlockSettings.supports(after.getBlock())
                && compressed.erydon$originalSize() > 0 && compressed.erydon$originalSize() <= 1024) {
            NbtCompound payload;
            try {
                payload = compressed.erydon$decompress();
            } catch (RuntimeException malformed) {
                // A damaged blueprint entry must not interrupt the rest of an accepted world edit.
                Erydon.LOGGER.debug("Invalid Axiom authored settings at {}", pos, malformed);
                return;
            }
            if (payload != null && payload.contains(KEY, NbtElement.COMPOUND_TYPE)) {
                AuthoredBlockSettings.apply(world, pos, after, payload.getCompound(KEY));
            }
        }
    }
}
