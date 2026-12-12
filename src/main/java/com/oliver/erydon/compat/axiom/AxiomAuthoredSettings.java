package com.oliver.erydon.compat.axiom;

import com.oliver.erydon.Erydon;
import com.oliver.erydon.mixin.compat.axiom.CompressedSettingsAccessor;
import com.oliver.erydon.state.AuthoredBlockSettings;
import it.unimi.dsi.fastutil.longs.Long2ObjectMap;
import it.unimi.dsi.fastutil.shorts.Short2ObjectMap;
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
        static final MethodHandle COMPRESS;
        static final MethodHandle DECOMPRESS;

        static {
            try {
                Class<?> type = Class.forName("com.moulberry.axiom.world_modification.CompressedBlockEntity");
                var signature = MethodType.methodType(type, NbtCompound.class, ByteArrayOutputStream.class);
                COMPRESS = MethodHandles.publicLookup().findStatic(type, "compress", signature)
                        .asType(signature.changeReturnType(Object.class));
                DECOMPRESS = decompressor(type);
            } catch (ReflectiveOperationException e) {
                throw new IllegalStateException("Axiom custom data codec unavailable", e);
            }
        }

        private static MethodHandle decompressor(Class<?> type) throws ReflectiveOperationException {
            var signature = MethodType.methodType(NbtCompound.class, Object.class, Object.class);
            var lookup = MethodHandles.publicLookup();
            try {
                var legacy = lookup.findVirtual(type, "decompress", MethodType.methodType(NbtCompound.class));
                return MethodHandles.dropArguments(legacy, 1, Object.class).asType(signature);
            } catch (NoSuchMethodException legacyMethodAbsent) {
                Class<?> limiter = Class.forName(type.getName() + "$DecompressionLimiter");
                Class<?> handler = Class.forName("com.moulberry.axiom.packets.AxiomServerboundSetBuffer$SetBlockBufferChunkProcessHandler");
                // Use the same decompression budget as the rest of this server edit.
                var readLimiter = MethodHandles.privateLookupIn(handler, MethodHandles.lookup())
                        .findGetter(handler, "decompressionLimiter", limiter);
                var decode = lookup.findVirtual(type, "decompress", MethodType.methodType(NbtCompound.class, limiter));
                return MethodHandles.filterArguments(decode, 1, readLimiter).asType(signature);
            }
        }
    }

    public static @Nullable NbtCompound envelope(ServerWorld world, BlockPos pos, BlockState state) {
        NbtCompound settings = AuthoredBlockSettings.capture(world, pos, state);
        if (settings == null) return null;
        NbtCompound payload = new NbtCompound();
        payload.put(KEY, settings);
        return payload;
    }

    public static boolean capture(ServerWorld world, BlockPos pos, BlockState state, Long2ObjectMap<Object> result) {
        NbtCompound payload = envelope(world, pos, state);
        if (payload == null) return false;
        Object encoded = ENCODED.computeIfAbsent(payload, value -> {
            try {
                return (Object)Codec.COMPRESS.invokeExact(value, new ByteArrayOutputStream());
            } catch (Throwable e) {
                throw new IllegalStateException("Could not encode Axiom authored settings", e);
            }
        });
        result.put(pos.asLong(), encoded);
        return true;
    }

    public static void edited(ServerWorld world, int x, int y, int z, BlockState before, BlockState after,
                              @Nullable Short2ObjectMap<?> editableData, short index, @Nullable Object chunkHandler) {
        boolean clear = before.getBlock() != after.getBlock() && AuthoredBlockSettings.supports(before.getBlock())
                && !AuthoredBlockSettings.sameFamily(before.getBlock(), after.getBlock());
        Object raw = editableData != null && AuthoredBlockSettings.supports(after.getBlock()) ? editableData.get(index) : null;
        CompressedSettingsAccessor compressed = raw instanceof CompressedSettingsAccessor data ? data : null;
        if (!clear && compressed == null) return;
        BlockPos pos = new BlockPos(x, y, z);
        if (clear) AuthoredBlockSettings.apply(world, pos, before, null);
        if (compressed == null || compressed.erydon$originalSize() <= 0 || compressed.erydon$originalSize() > 1024) return;

        NbtCompound payload;
        try {
            payload = (NbtCompound)Codec.DECOMPRESS.invokeExact(raw, chunkHandler);
        } catch (RuntimeException malformed) {
            // A damaged blueprint entry must not interrupt the rest of an accepted world edit.
            Erydon.LOGGER.debug("Invalid Axiom authored settings at {}", pos, malformed);
            return;
        } catch (Error fatal) {
            throw fatal;
        } catch (Throwable e) {
            throw new IllegalStateException("Could not decode Axiom authored settings", e);
        }
        if (payload != null && payload.contains(KEY, NbtElement.COMPOUND_TYPE)) {
            AuthoredBlockSettings.apply(world, pos, after, payload.getCompound(KEY));
        }
    }
}
