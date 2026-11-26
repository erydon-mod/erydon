package com.oliver.erydon.client.pom.ordinary;

import com.mojang.blaze3d.systems.RenderSystem;
import com.oliver.erydon.client.pom.MetallicLookupTexture;
import me.jellysquid.mods.sodium.client.gl.arena.GlBufferSegment;
import me.jellysquid.mods.sodium.client.gl.util.VertexRange;
import me.jellysquid.mods.sodium.client.model.quad.properties.ModelQuadFacing;
import me.jellysquid.mods.sodium.client.render.chunk.RenderSection;
import me.jellysquid.mods.sodium.client.render.chunk.compile.ChunkBuildOutput;
import me.jellysquid.mods.sodium.client.render.chunk.data.BuiltSectionMeshParts;
import me.jellysquid.mods.sodium.client.render.chunk.data.SectionRenderDataStorage;
import me.jellysquid.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import me.jellysquid.mods.sodium.client.render.chunk.region.RenderRegion;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.minecraft.client.MinecraftClient;
import net.minecraft.client.texture.NativeImageBackedTexture;

import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Collection;
import java.util.IdentityHashMap;
import java.util.Map;

/** Certifies the loaded ordinary material lookup against the mesh bytes accepted by Sodium's SOLID storage. */
public final class OrdinaryTerrainCertificate {
    private static final int FACES = ModelQuadFacing.COUNT;
    private static final int MIN_QUAD_RUN = 24;
    private static final int MAX_QUAD_RUNS = 128;
    private static final UploadScope NO_UPLOAD = () -> {};

    private static volatile AtlasSnapshot atlas;
    private static long atlasEpoch;
    private static Map<VertexRange[], Prepared> preparing;

    private OrdinaryTerrainCertificate() {}

    public interface MeshFormat {
        void erydon$setXhfp(boolean matches);
        boolean erydon$isXhfp();
    }

    public interface Storage {
        Evidence erydon$metalCertificate(int section);
    }

    @FunctionalInterface
    public interface UploadScope extends AutoCloseable {
        @Override
        void close();
    }

    private record AtlasSnapshot(
            long epoch, long profileGeneration, NativeImageBackedTexture texture, long revision, int glId, PackedMetalAtlas table
    ) {}

    private record Prepared(
            long atlasEpoch, RenderSection section, int[] starts, int[] counts,
            OrdinaryRanges[] ranges, int vertexCount
    ) {}

    /** Immutable sorted spans in the original face draw, counted in quads. */
    public static final class OrdinaryRanges {
        private final int[] pairs;

        private OrdinaryRanges(int[] pairs) {
            this.pairs = pairs;
        }

        public int size() {
            return pairs.length / 2;
        }

        public int firstQuad(int index) {
            return pairs[index * 2];
        }

        public int quadCount(int index) {
            return pairs[index * 2 + 1];
        }
    }

    public static final class Evidence {
        private final Prepared prepared;
        private final GlBufferSegment segment;

        private Evidence(Prepared prepared, GlBufferSegment segment) {
            this.prepared = prepared;
            this.segment = segment;
        }
    }

    private static AtlasSnapshot currentAtlas() {
        if (!RenderSystem.isOnRenderThread() || !TerrainRouteProfile.enabled()
                || !OrdinaryTerrainRoute.hasLinkedProgram()) return null;
        long generation = TerrainRouteProfile.generation();
        var texture = MinecraftClient.getInstance().getTextureManager().getTexture(MetallicLookupTexture.TEXTURE_ID);
        if (!(texture instanceof NativeImageBackedTexture backed)) {
            atlas = null;
            return null;
        }
        long revision = MetallicLookupTexture.uploadRevision(backed);
        if (revision == 0) {
            atlas = null;
            return null;
        }
        int glId = backed.getGlId();
        AtlasSnapshot previous = atlas;
        if (previous != null && previous.profileGeneration == generation
                && previous.texture == backed && previous.revision == revision && previous.glId == glId) {
            return previous;
        }
        atlas = null;
        try {
            var table = UploadedMetalAtlas.read(glId);
            TerrainRouteProfile.trace("GPU lookup upload " + revision + " certified=" + (table != null));
            AtlasSnapshot next = new AtlasSnapshot(++atlasEpoch, generation, backed, revision, glId, table);
            atlas = next;
            return next;
        } catch (RuntimeException unavailable) {
            return null;
        }
    }

    /** Compare this identity to the actual bound shader sampler before routing a draw. */
    public static int expectedMetalTextureId() {
        AtlasSnapshot active = currentAtlas();
        return active == null || active.table == null ? 0 : active.glId;
    }

    public static UploadScope prepareUpload(RenderRegion region, Collection<ChunkBuildOutput> outputs) {
        Map<VertexRange[], Prepared> previous = preparing;
        if (previous != null) {
            // A nested upload cannot adopt an outer upload's prepared ranges.
            preparing = Map.of();
            return () -> preparing = previous;
        }
        AtlasSnapshot snapshot = currentAtlas();
        if (snapshot == null || snapshot.table == null) return NO_UPLOAD;
        Map<VertexRange[], Prepared> prepared = new IdentityHashMap<>();
        for (ChunkBuildOutput output : outputs) {
            if (output.render.getRegion() != region) continue;
            BuiltSectionMeshParts mesh = output.getMesh(DefaultTerrainRenderPasses.SOLID);
            if (!(mesh instanceof MeshFormat format) || !format.erydon$isXhfp()) continue;
            VertexRange[] ranges = mesh.getVertexRanges();
            if (prepared.containsKey(ranges)) {
                prepared.put(ranges, null);
                continue;
            }
            Prepared result;
            try {
                result = inspect(snapshot, output.render, mesh, ranges);
            } catch (RuntimeException unsupported) {
                result = null;
            }
            prepared.put(ranges, result);
        }
        preparing = prepared;
        return () -> preparing = previous;
    }

    private static Prepared inspect(AtlasSnapshot snapshot, RenderSection section,
                                    BuiltSectionMeshParts mesh, VertexRange[] ranges) {
        if (ranges == null || ranges.length != FACES) return null;
        int[] starts = new int[FACES];
        int[] counts = new int[FACES];
        int total = 0;
        for (int face = 0; face < FACES; face++) {
            VertexRange range = ranges[face];
            if (range == null) continue;
            int count = range.vertexCount();
            // Sodium uses cumulative spans. Require both representations to agree.
            if (range.vertexStart() != total || count < 0 || (count & 3) != 0
                    || (long)total + count > Integer.MAX_VALUE / PackedMetalAtlas.STRIDE) {
                return null;
            }
            starts[face] = total;
            counts[face] = count;
            total += count;
        }
        var nativeData = mesh.getVertexData();
        if (nativeData == null || total == 0 || nativeData.getLength() != total * PackedMetalAtlas.STRIDE) return null;
        ByteBuffer data = nativeData.getDirectBuffer().duplicate().order(ByteOrder.nativeOrder());
        if (data.position() != 0 || data.remaining() != nativeData.getLength()) return null;

        var selectable = new OrdinaryRanges[FACES];
        for (int face = 0; face < FACES; face++) {
            if (counts[face] == 0) continue;
            int[] pairs = snapshot.table.ordinaryRuns(data, starts[face], counts[face], MIN_QUAD_RUN, MAX_QUAD_RUNS);
            if (pairs != null) selectable[face] = new OrdinaryRanges(pairs);
        }
        return new Prepared(snapshot.epoch, section, starts, counts, selectable, total);
    }

    /** Called only after Sodium has installed the accepted native buffer segment. */
    public static Evidence adoptUpload(SectionRenderDataStorage storage, int index, GlBufferSegment segment,
                                       VertexRange[] ranges) {
        AtlasSnapshot active = atlas;
        if (preparing == null || active == null) return null;
        Prepared prepared = preparing.get(ranges);
        if (prepared == null || prepared.atlasEpoch != active.epoch
                || prepared.section.getSectionIndex() != index || prepared.section.isDisposed()
                || prepared.section.getRegion().getStorage(DefaultTerrainRenderPasses.SOLID) != storage
                || segment == null || segment.getLength() != prepared.vertexCount) {
            return null;
        }
        return new Evidence(prepared, segment);
    }

    public static OrdinaryRanges ordinaryRanges(RenderRegion region, int section, int face, int baseVertex, int indexCount) {
        Evidence evidence = exactSlot(region, section, face, baseVertex, indexCount);
        return evidence == null ? null : evidence.prepared.ranges[face];
    }

    private static Evidence exactSlot(RenderRegion region, int section, int face, int baseVertex, int indexCount) {
        AtlasSnapshot active = atlas;
        if (active == null || active.profileGeneration != TerrainRouteProfile.generation()
                || region == null || section < 0 || section >= RenderRegion.REGION_SIZE
                || face < 0 || face >= FACES || indexCount <= 0) {
            return null;
        }
        SectionRenderDataStorage raw = region.getStorage(DefaultTerrainRenderPasses.SOLID);
        if (!(raw instanceof Storage storage)) return null;
        Evidence evidence = storage.erydon$metalCertificate(section);
        if (evidence == null) return null;
        Prepared prepared = evidence.prepared;
        if (prepared.atlasEpoch != active.epoch || prepared.section != region.getSection(section)
                || prepared.section.isDisposed() || prepared.ranges[face] == null) {
            return null;
        }
        long vertex = (long)evidence.segment.getOffset() + prepared.starts[face];
        if (vertex != Integer.toUnsignedLong(baseVertex) || indexCount != (prepared.counts[face] / 4) * 6) return null;
        long pointer = raw.getDataPointer(section);
        return SectionRenderDataUnsafe.getVertexOffset(pointer, face) == vertex
                && SectionRenderDataUnsafe.getElementCount(pointer, face) == indexCount ? evidence : null;
    }
}
