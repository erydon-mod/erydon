package com.oliver.erydon.client.compat.sodium;

import com.oliver.erydon.mixin.ErydonMixinPlugin;
import me.jellysquid.mods.sodium.client.gl.attribute.GlVertexAttributeFormat;
import me.jellysquid.mods.sodium.client.gl.attribute.GlVertexFormat;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.builder.ChunkMeshBufferBuilder;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkMeshAttribute;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexEncoder;
import me.jellysquid.mods.sodium.client.render.chunk.vertex.format.ChunkVertexType;
import org.apache.logging.log4j.LogManager;
import org.apache.logging.log4j.core.LogEvent;
import org.apache.logging.log4j.core.appender.AbstractAppender;
import org.apache.logging.log4j.core.config.Property;
import org.apache.logging.log4j.core.layout.PatternLayout;
import org.lwjgl.system.MemoryUtil;

import java.lang.reflect.InvocationTargetException;
import java.nio.ByteBuffer;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.concurrent.atomic.AtomicBoolean;

/** Actual Fabric-woven Sodium allocation calls; the largest real buffer is only 640 bytes. */
public final class SodiumChunkBufferDiagnosticsLaunchChecks {
    private SodiumChunkBufferDiagnosticsLaunchChecks() { }

    public static void run() throws Exception {
        boolean enabled = !Boolean.getBoolean(SodiumChunkBufferDiagnostics.DISABLE_PROPERTY);
        var plugin = new ErydonMixinPlugin();
        String mixin = "com.oliver.erydon.mixin.client.compat.sodium.SodiumChunkBufferAllocationMixin";
        require(plugin.shouldApplyMixin(SodiumChunkBufferDiagnostics.BUILDER.replace('/', '.'), mixin) == enabled, "Diagnostic gate");
        String previous = System.getProperty(SodiumArenaUploadCompat.DISABLE_PROPERTY);
        try {
            System.setProperty(SodiumArenaUploadCompat.DISABLE_PROPERTY, "true");
            require(plugin.shouldApplyMixin(SodiumChunkBufferDiagnostics.BUILDER.replace('/', '.'), mixin) == enabled,
                    "Allocation diagnostics must be independent of the arena backport");
        } finally {
            if (previous == null) System.clearProperty(SodiumArenaUploadCompat.DISABLE_PROPERTY);
            else System.setProperty(SodiumArenaUploadCompat.DISABLE_PROPERTY, previous);
        }
        var logger = (org.apache.logging.log4j.core.Logger) LogManager.getLogger(SodiumChunkBufferDiagnostics.LOGGER_NAME);
        var capture = new Capture(); capture.start();
        boolean additive = logger.isAdditive(); logger.setAdditive(false); logger.addAppender(capture);
        try {
            growth(20); growth(40);
            require(capture.events.isEmpty(), "Successful allocations emitted diagnostics");
            failure(enabled, capture);
        } finally {
            FailureControl.fail = false;
            logger.removeAppender(capture); logger.setAdditive(additive); capture.stop();
        }
        System.out.println("ERYDON_SODIUM_CHUNK_ALLOCATION_DIAGNOSTICS_OK enabled=" + enabled
                + " actualMixedBuilder=true strides=20/40 maximumRealBufferBytes=640"
                + " preservedPayload=true originalOomeIdentity=true allocationCalls=exactlyOnce logging=bounded");
    }

    private static void growth(int stride) throws Exception {
        ChunkMeshBufferBuilder builder = builder(stride);
        FailureControl.calls = 0;
        try {
            builder.start(7);
            var vertices = ChunkVertexEncoder.Vertex.uninitializedQuad();
            for (int quad = 0; quad < 3; quad++) builder.push(vertices, null);
            require(FailureControl.calls == 3, "Original allocation must execute once for each start/growth");
            require(builder.count() == 12, "Vertex count changed");
            require(integer(builder, "vertexCapacity") == 16, "Growth capacity changed");
            byte[] actual = new byte[12 * stride]; builder.slice().get(actual);
            byte[] expected = new byte[actual.length];
            for (int quad = 0; quad < 3; quad++) for (int index = 0; index < 4 * stride; index++)
                expected[quad * 4 * stride + index] = (byte) (quad + index * 31);
            require(Arrays.equals(expected, actual), "Growth changed native payload bytes");
        } finally { builder.destroy(); }
    }

    private static void failure(boolean enabled, Capture capture) throws Exception {
        ChunkMeshBufferBuilder builder = builder(40);
        try {
            builder.start(7);
            for (int quad = 0; quad < 3; quad++) builder.push(ChunkVertexEncoder.Vertex.uninitializedQuad(), null);
            ByteBuffer originalBuffer = buffer(builder);
            var reallocate = ChunkMeshBufferBuilder.class.getDeclaredMethod("reallocate", int.class); reallocate.setAccessible(true);
            FailureControl.fail = true;
            for (int attempt = 0; attempt < 2; attempt++) {
                FailureControl.calls = 0;
                try {
                    reallocate.invoke(builder, 32);
                    throw new AssertionError("Controlled failure did not reach the actual allocation call");
                } catch (InvocationTargetException error) {
                    require(error.getCause() == FailureControl.FAILURE, "Diagnostic replaced the original OOME");
                }
                require(FailureControl.calls == 1, "Failed allocation was retried or duplicated");
                require(buffer(builder) == originalBuffer && integer(builder, "vertexCapacity") == 16
                        && builder.count() == 12, "Failure changed existing builder storage or counts");
            }
            require(capture.events.size() == (enabled ? 1 : 0), "Diagnostic must emit once, or not at all when disabled");
            if (enabled) {
                String message = capture.events.get(0).getMessage().getFormattedMessage();
                require(message.contains("currentVertices=12 previousVertexCapacity=16 requestedVertexCapacity=32 stride=40")
                                && message.contains("requestedBytes=1280 mathematicalBytes=1280 previousBufferBytes=640 integerOverflow=false"),
                        "Actual captured allocation fields differ: " + message);
                var reported = SodiumChunkBufferDiagnostics.class.getDeclaredField("REPORTED"); reported.setAccessible(true);
                ((AtomicBoolean) reported.get(null)).set(false); // Isolated probe only; production has no reset path.
                capture.failWrites = true;
                try {
                    reallocate.invoke(builder, 32);
                    throw new AssertionError("Controlled failure was swallowed");
                } catch (InvocationTargetException error) {
                    require(error.getCause() == FailureControl.FAILURE, "Logging failure replaced the allocation OOME");
                }
            }
        } finally { FailureControl.fail = false; builder.destroy(); }
    }

    private static ChunkMeshBufferBuilder builder(int stride) {
        var format = GlVertexFormat.builder(ChunkMeshAttribute.class, stride);
        // Test encoder uses raw bytes; complete but overlapping attributes never reach a graphics command.
        for (var attribute : ChunkMeshAttribute.values())
            format.addElement(attribute, 0, GlVertexAttributeFormat.UNSIGNED_BYTE, 1, false, false);
        var vertexFormat = format.build(); int[] quad = {0};
        ChunkVertexEncoder encoder = (pointer, material, vertices, section) -> {
            int seed = quad[0]++;
            for (int index = 0; index < 4 * stride; index++) MemoryUtil.memPutByte(pointer + index, (byte) (seed + index * 31));
            return pointer + 4L * stride;
        };
        return new ChunkMeshBufferBuilder(new ChunkVertexType() {
            @Override public GlVertexFormat<ChunkMeshAttribute> getVertexFormat() { return vertexFormat; }
            @Override public ChunkVertexEncoder getEncoder() { return encoder; }
        }, 4);
    }

    private static int integer(ChunkMeshBufferBuilder builder, String name) throws Exception {
        var field = ChunkMeshBufferBuilder.class.getDeclaredField(name); field.setAccessible(true); return field.getInt(builder);
    }
    private static ByteBuffer buffer(ChunkMeshBufferBuilder builder) throws Exception {
        var field = ChunkMeshBufferBuilder.class.getDeclaredField("buffer"); field.setAccessible(true); return (ByteBuffer) field.get(builder);
    }
    private static void require(boolean condition, String message) { if (!condition) throw new AssertionError(message); }

    public static final class FailureControl {
        public static final OutOfMemoryError FAILURE = new OutOfMemoryError("Controlled CPU staging allocation failure");
        public static boolean fail;
        public static int calls;
        public static void beforeAllocation() { calls++; if (fail) throw FAILURE; }
    }
    private static final class Capture extends AbstractAppender {
        final List<LogEvent> events = new ArrayList<>();
        boolean failWrites;
        Capture() { super("SodiumChunkAllocationProbe", null, PatternLayout.createDefaultLayout(), false, Property.EMPTY_ARRAY); }
        @Override public void append(LogEvent event) {
            if (failWrites) throw new AssertionError("Controlled diagnostic logging failure");
            events.add(event.toImmutable());
        }
    }
}
