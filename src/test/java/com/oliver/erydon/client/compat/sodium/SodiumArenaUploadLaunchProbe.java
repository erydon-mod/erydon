package com.oliver.erydon.client.compat.sodium;

import com.oliver.erydon.mixin.ErydonMixinPlugin;
import me.jellysquid.mods.sodium.client.gl.arena.GlBufferArena;
import me.jellysquid.mods.sodium.client.gl.arena.PendingUpload;
import me.jellysquid.mods.sodium.client.gl.arena.staging.StagingBuffer;
import me.jellysquid.mods.sodium.client.gl.buffer.GlBuffer;
import me.jellysquid.mods.sodium.client.gl.buffer.GlMutableBuffer;
import me.jellysquid.mods.sodium.client.gl.device.CommandList;
import me.jellysquid.mods.sodium.client.util.NativeBuffer;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;

import java.lang.reflect.Proxy;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.stream.Stream;

/** Real Fabric/Mixin + Sodium allocator, with CPU storage standing in for every GPU command. */
public final class SodiumArenaUploadLaunchProbe implements PreLaunchEntrypoint {
    @Override public void onPreLaunch() {
        try {
            // NativeBuffer consults this flag before client initialization. Supply defaults only in memory.
            Class<?> options = Class.forName("me.jellysquid.mods.sodium.client.gui.SodiumGameOptions");
            var constructor = options.getDeclaredConstructor(); constructor.setAccessible(true);
            var config = Class.forName("me.jellysquid.mods.sodium.client.SodiumClientMod").getDeclaredField("CONFIG");
            config.setAccessible(true); config.set(null, constructor.newInstance());
            boolean enabled = !Boolean.getBoolean(SodiumArenaUploadCompat.DISABLE_PROPERTY);
            require(new ErydonMixinPlugin().shouldApplyMixin(SodiumArenaUploadCompat.ARENA.replace('/', '.'),
                    "com.oliver.erydon.mixin.client.compat.sodium.SodiumArenaUploadMixin") == enabled, "Plugin gate");
            for (int stride : new int[]{20, 40}) {
                growth(stride, enabled);
                fragmentation(stride, enabled);
            }
            SodiumChunkBufferDiagnosticsLaunchChecks.run();
            System.out.println("ERYDON_SODIUM_ARENA_PROBE_OK: fix=" + enabled
                    + "; actual Sodium mixed in; strides20/40; multiple uploads, compaction, exact capacities and all payload bytes preserved; no GL context");
            System.exit(0);
        } catch (Throwable failure) {
            failure.printStackTrace(); System.exit(1);
        }
    }

    private static void growth(int stride, boolean enabled) throws Exception {
        FakeDevice device = new FakeDevice();
        GlBufferArena arena = new GlBufferArena(device.commands, 16, stride, device);
        List<NativeBuffer> nativeBuffers = new ArrayList<>();
        try {
            PendingUpload first = upload(nativeBuffers, stride, 12, 11), second = upload(nativeBuffers, stride, 12, 37);
            require(arena.upload(device.commands, Stream.of(first, second)), "Resize expected");
            // First12 vertices fit. Remaining12 vertices require capacity24, or the original12*stride over-allocation.
            long capacity = enabled ? 24 : 12L + 12L * stride;
            require(arena.getDeviceAllocatedMemory() == capacity * stride, "Growth capacity stride=" + stride);
            require(arena.getDeviceUsedMemory() == 24L * stride, "Used bytes");
            device.verify(arena, first, pattern(12 * stride, 11)); device.verify(arena, second, pattern(12 * stride, 37));
        } finally { arena.delete(device.commands); nativeBuffers.forEach(NativeBuffer::free); }
    }

    private static void fragmentation(int stride, boolean enabled) throws Exception {
        FakeDevice device = new FakeDevice();
        GlBufferArena arena = new GlBufferArena(device.commands, 32, stride, device);
        List<NativeBuffer> nativeBuffers = new ArrayList<>();
        try {
            PendingUpload a = upload(nativeBuffers, stride, 8, 3), b = upload(nativeBuffers, stride, 8, 17),
                    c = upload(nativeBuffers, stride, 8, 29), d = upload(nativeBuffers, stride, 8, 53);
            require(!arena.upload(device.commands, Stream.of(a, b, c, d)), "Initial exact fit");
            arena.free(a.getResult()); arena.free(c.getResult());
            PendingUpload large = upload(nativeBuffers, stride, 12, 71), tail = upload(nativeBuffers, stride, 8, 89);
            require(arena.upload(device.commands, Stream.of(large, tail)), "Fragmented region must compact");
            // Tail consumes one free8 segment before resize; large12 remains. used24+required12=36.
            long capacity = enabled ? 36 : 24L + 12L * stride;
            require(arena.getDeviceAllocatedMemory() == capacity * stride, "Compaction capacity stride=" + stride);
            require(arena.getDeviceUsedMemory() == 36L * stride, "Compacted used bytes");
            device.verify(arena, b, pattern(8 * stride, 17)); device.verify(arena, d, pattern(8 * stride, 53));
            device.verify(arena, large, pattern(12 * stride, 71)); device.verify(arena, tail, pattern(8 * stride, 89));
        } finally { arena.delete(device.commands); nativeBuffers.forEach(NativeBuffer::free); }
    }

    private static PendingUpload upload(List<NativeBuffer> buffers, int stride, int vertices, int seed) {
        NativeBuffer buffer = new NativeBuffer(vertices * stride); buffers.add(buffer);
        buffer.getDirectBuffer().put(pattern(vertices * stride, seed)).flip(); return new PendingUpload(buffer);
    }
    private static byte[] pattern(int length, int seed) {
        byte[] bytes = new byte[length]; for (int i = 0; i < length; i++) bytes[i] = (byte) (i * 31 + seed); return bytes;
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    private static final class FakeDevice implements StagingBuffer {
        final Map<GlBuffer, byte[]> storage = new IdentityHashMap<>();
        final CommandList commands = (CommandList) Proxy.newProxyInstance(getClass().getClassLoader(), new Class[]{CommandList.class},
                (proxy, method, args) -> switch (method.getName()) {
                    case "createMutableBuffer" -> {
                        // Its real constructor calls glGenBuffers. This CPU fixture must never initialize OpenGL.
                        var field = sun.misc.Unsafe.class.getDeclaredField("theUnsafe"); field.setAccessible(true);
                        yield ((sun.misc.Unsafe) field.get(null)).allocateInstance(GlMutableBuffer.class);
                    }
                    case "allocateStorage" -> {
                        var buffer = (GlMutableBuffer) args[0]; long bytes = (Long) args[1];
                        require(bytes < 100_000, "Fixture unexpectedly requested a large allocation");
                        storage.put(buffer, new byte[Math.toIntExact(bytes)]); buffer.setSize(bytes); yield null;
                    }
                    case "copyBufferSubData" -> {
                        System.arraycopy(storage.get((GlBuffer) args[0]), Math.toIntExact((Long) args[2]),
                                storage.get((GlBuffer) args[1]), Math.toIntExact((Long) args[3]), Math.toIntExact((Long) args[4])); yield null;
                    }
                    case "deleteBuffer" -> { storage.remove((GlBuffer) args[0]); yield null; }
                    case "flush", "close" -> null;
                    default -> throw new AssertionError("Unexpected graphics operation: " + method.getName());
                });
        @Override public void enqueueCopy(CommandList command, ByteBuffer source, GlBuffer target, long offset) {
            ByteBuffer copy = source.duplicate(); copy.get(storage.get(target), Math.toIntExact(offset), copy.remaining());
        }
        @Override public void flush(CommandList commands) { }
        @Override public void delete(CommandList commands) { }
        @Override public void flip() { }
        void verify(GlBufferArena arena, PendingUpload upload, byte[] expected) {
            int offset = Math.toIntExact(upload.getResult().getOffset() * expected.length / upload.getResult().getLength());
            byte[] actual = Arrays.copyOfRange(storage.get(arena.getBufferObject()), offset, offset + expected.length);
            require(Arrays.equals(expected, actual), "Payload changed during upload or compaction");
        }
    }
}
