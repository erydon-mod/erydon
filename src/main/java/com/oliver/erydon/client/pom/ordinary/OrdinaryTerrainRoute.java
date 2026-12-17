package com.oliver.erydon.client.pom.ordinary;

import com.llamalad7.mixinextras.injector.wrapoperation.Operation;
import java.util.Arrays;
import me.jellysquid.mods.sodium.client.gl.device.CommandList;
import me.jellysquid.mods.sodium.client.gl.device.MultiDrawBatch;
import me.jellysquid.mods.sodium.client.gl.shader.GlProgram;
import me.jellysquid.mods.sodium.client.gl.tessellation.GlTessellation;
import me.jellysquid.mods.sodium.client.render.chunk.ChunkRenderMatrices;
import me.jellysquid.mods.sodium.client.render.chunk.data.SectionRenderDataUnsafe;
import me.jellysquid.mods.sodium.client.render.chunk.lists.ChunkRenderList;
import me.jellysquid.mods.sodium.client.render.chunk.terrain.DefaultTerrainRenderPasses;
import net.irisshaders.iris.compat.sodium.impl.shader_overrides.IrisChunkShaderInterface;
import net.irisshaders.iris.gl.program.ProgramSamplers;
import net.irisshaders.iris.gl.program.ProgramUniforms;
import net.irisshaders.iris.pipeline.SodiumTerrainPipeline;
import org.lwjgl.opengl.GL11;
import org.lwjgl.opengl.GL13;
import org.lwjgl.opengl.GL20;
import org.lwjgl.opengl.GL30;
import org.lwjgl.system.MemoryUtil;
import org.lwjgl.system.Pointer;

public final class OrdinaryTerrainRoute {
    private static final int MIN_SLOTS = 3;
    private static final int MAX_RUNS = 24;
    private static final int PARTIAL_BUDGET = 4;
    private static final int EXTRA_SLOTS = 512;
    private static LinkedTerrainState fastLink;
    private static boolean fastScope, fastReady, fastFailure;
    private static boolean activityLogged;
    private static Pair linked;
    private static boolean[] flags = new boolean[0];
    private static OrdinaryTerrainCertificate.OrdinaryRanges[] spans = new OrdinaryTerrainCertificate.OrdinaryRanges[0];
    private static final TerrainDrawPlan plan = new TerrainDrawPlan();
    private static final TerrainRangeSelector selector = new TerrainRangeSelector();
    private static final int[] selectedRanges = new int[128];
    private static MultiDrawBatch segment;

    private OrdinaryTerrainRoute() {}

    static boolean hasLinkedProgram() {
        return linked != null && !fastFailure && linked.generation == TerrainRouteProfile.generation();
    }

    public static void beginFastScope() {
        fastScope = fastLink != null && !fastFailure;
        fastReady = false;
    }

    public static void endFastScope() {
        fastScope = false;
        fastReady = false;
    }

    public static boolean install(SodiumTerrainPipeline pipeline, GlProgram<IrisChunkShaderInterface> stock,
                                  GlProgram<IrisChunkShaderInterface> ordinary, OrdinaryTerrainShaders.Candidate prepared) {
        if (stock == null || ordinary == null) return false;
        if (!OrdinaryTerrainShaders.matchLinked(stock.handle(), ordinary.handle(), prepared)) {
            TerrainRouteProfile.trace("post-link source pair differs");
            return false;
        }
        int stockSampler = GL20.glGetUniformLocation(stock.handle(),"erydonMetalLookup");
        int ordinarySampler = GL20.glGetUniformLocation(ordinary.handle(),"erydonMetalLookup");
        if (stockSampler<0 || ordinarySampler<0) return false;
        fastLink = new LinkedTerrainState(stock.handle(), ordinary.handle());
        fastFailure = false;
        linked = new Pair(pipeline, stock, ordinary, stockSampler, ordinarySampler, TerrainRouteProfile.generation());
        TerrainRouteProfile.trace("linked both exact SOLID programs");
        return true;
    }

    public static void delete(GlProgram<IrisChunkShaderInterface> ordinary) {
        if (ordinary == null) return;
        if (linked != null && linked.ordinary == ordinary) {
            linked = null;
            fastLink = null;
            fastScope = fastReady = false;
            if (segment != null) {
                segment.delete();
                segment = null;
            }
            Arrays.fill(spans, null);
        }
        ordinary.delete();
    }

    public static void fallback(String reason) {
        TerrainRouteProfile.fallback(reason);
    }

    @FunctionalInterface
    public interface RegionOffset {
        void set(IrisChunkShaderInterface shader);
    }

    public static void draw(CommandList commands, GlTessellation tessellation, MultiDrawBatch batch,
                            Operation<Void> original, ChunkRenderList list, ChunkRenderMatrices matrices,
                            RegionOffset offset) {
        Pair programs = linked;
        if (!fastScope || programs == null || fastFailure || !TerrainRouteProfile.enabled()
                || programs.generation != TerrainRouteProfile.generation()
                || batch.size<MIN_SLOTS || !programs.acceptsActiveState()) {
            original.call(commands, tessellation, batch);
            return;
        }
        if (flags.length < batch.size) {
            flags = new boolean[batch.capacity()];
            spans = new OrdinaryTerrainCertificate.OrdinaryRanges[batch.capacity()];
        }
        int certified = classify(batch, list, flags, spans);
        if (certified >= 0 && planMixedRanges(batch)) {
            drawPlan(programs, commands, tessellation, batch, original, matrices, offset);
            return;
        }
        if (certified < MIN_SLOTS) {
            original.call(commands, tessellation, batch);
            return;
        }
        suppressSmallRuns(flags, batch.size);
        int runs = countOrdinaryRuns(flags, batch.size);
        if (runs == 0 || runs > MAX_RUNS) {
            original.call(commands, tessellation, batch);
            return;
        }
        if (certified == batch.size) {
            drawOrdinary(programs, commands, tessellation, batch, original, matrices, offset);
            return;
        }
        for (int start = 0; start < batch.size;) {
            boolean ordinary = flags[start];
            int end = start + 1;
            while (end < batch.size && flags[end] == ordinary) end++;
            var run = copy(batch, start, end);
            if (ordinary) drawOrdinary(programs, commands, tessellation, run, original, matrices, offset);
            else original.call(commands, tessellation, run);
            start = end;
        }
    }

    private static void drawOrdinary(Pair programs, CommandList commands, GlTessellation tessellation, MultiDrawBatch batch,
                                      Operation<Void> original, ChunkRenderMatrices matrices, RegionOffset offset) {
        if (!fastScope || fastFailure) {
            original.call(commands, tessellation, batch);
            return;
        }
        if (!fastReady) prepareFastLink(programs, matrices, offset);
        if (!fastReady) {
            original.call(commands, tessellation, batch);
            return;
        }
        try {
            programs.ordinary.bind();
            offset.set(programs.ordinary.getInterface());
            original.call(commands, tessellation, batch);
            if (!activityLogged) {
                activityLogged = true;
                com.oliver.erydon.Erydon.LOGGER.info("[erydon] Ordinary stone is using the verified terrain shader.");
            }
        } finally {
            programs.stock.bind();
        }
    }

    private static void prepareFastLink(Pair programs, ChunkRenderMatrices matrices, RegionOffset offset) {
        try {
            var proof = fastLink.captureStock();
            bind(programs.ordinary, matrices, offset);
            fastLink.compareAndMap(proof);
        } catch (IllegalStateException refused) {
            fastFailure = true;
            fallback(refused.getMessage());
        } finally {
            bind(programs.stock, matrices, offset);
        }
        fastReady = !fastFailure && isExpectedAtlas(programs.ordinary, programs.ordinarySampler);
        if (!fastReady && !fastFailure) {
            fastFailure = true;
            fallback("ordinary shader's atlas binding differs");
        }
    }

    private static void bind(GlProgram<IrisChunkShaderInterface> program, ChunkRenderMatrices matrices, RegionOffset offset) {
        ProgramUniforms.clearActiveUniforms();
        ProgramSamplers.clearActiveSamplers();
        program.bind();
        var shader = program.getInterface();
        shader.setupState();
        shader.setProjectionMatrix(matrices.projection());
        shader.setModelViewMatrix(matrices.modelView());
        offset.set(shader);
    }

    private static int classify(MultiDrawBatch batch, ChunkRenderList list, boolean[] flags,
                                OrdinaryTerrainCertificate.OrdinaryRanges[] spans) {
        int slot = 0;
        int accepted = 0;
        var region = list.getRegion();
        var storage = region.getStorage(DefaultTerrainRenderPasses.SOLID);
        var geometry = list.sectionsWithGeometryIterator(false);
        if (storage == null || geometry == null) return -1;
        while (geometry.hasNext() && slot < batch.size) {
            int section = geometry.nextByteAsInt();
            long mesh = storage.getDataPointer(section);
            int faces = SectionRenderDataUnsafe.getSliceMask(mesh);
            for (int face = 0; face < 7 && slot < batch.size; face++) {
                if ((faces & (1 << face)) == 0) continue;
                int base = (int) SectionRenderDataUnsafe.getVertexOffset(mesh, face);
                int count = (int) SectionRenderDataUnsafe.getElementCount(mesh, face);
                if (MemoryUtil.memGetInt(batch.pBaseVertex + (long)slot * 4) != base
                        || MemoryUtil.memGetInt(batch.pElementCount + (long)slot * 4) != count) continue;
                var evidence = OrdinaryTerrainCertificate.ordinaryRanges(region, section, face, base, count);
                if (MemoryUtil.memGetAddress(batch.pElementPointer + (long)slot * Pointer.POINTER_SIZE) != 0) {
                    evidence = null;
                }
                boolean whole = evidence != null && evidence.size() == 1
                        && evidence.firstQuad(0) == 0 && (long)evidence.quadCount(0)*6 == count;
                flags[slot] = whole;
                spans[slot++] = whole ? null : evidence;
                if (whole) accepted++;
            }
        }
        if (slot == batch.size) return accepted;
        Arrays.fill(flags, 0, batch.size, false);
        Arrays.fill(spans, 0, batch.size, null);
        return -1;
    }

    private static boolean planMixedRanges(MultiDrawBatch batch) {
        boolean hasPartial = false;
        for (int i = 0; i < batch.size; i++) {
            if (spans[i] != null && spans[i].size() != 0) {
                hasPartial = true;
                break;
            }
        }
        if (!hasPartial) return false;

        // Retain the already-validated whole-slot policy. Score only extra switches.
        suppressSmallRuns(flags, batch.size);
        int coarseRuns = countOrdinaryRuns(flags, batch.size);
        if (coarseRuns > MAX_RUNS) return false;
        selector.begin(batch.size, Math.min(PARTIAL_BUDGET, MAX_RUNS-coarseRuns));
        for (int slot = 0; slot < batch.size; slot++) {
            var partial = spans[slot];
            if (partial == null || partial.size() == 0) continue;
            int indexCount = MemoryUtil.memGetInt(batch.pElementCount + (long) slot*4);
            long pointer = MemoryUtil.memGetAddress(batch.pElementPointer + (long) slot*Pointer.POINTER_SIZE);
            if (indexCount <= 0 || indexCount % 6 != 0 || pointer != 0 || partial.size() > 128) continue;
            int quads = indexCount / 6;
            for (int i = 0; i < partial.size(); i++) {
                int start = partial.firstQuad(i), count = partial.quadCount(i);
                if (start < 0 || count < 1 || start > quads-count) return false;
                boolean joinsWholeRun = start == 0 && slot > 0 && flags[slot - 1]
                        || start + count == quads && slot + 1 < batch.size && flags[slot + 1];
                selector.consider(slot, i, count, joinsWholeRun);
            }
        }
        selector.finish();
        if (selector.keptRanges() == 0) return false;

        plan.clear();
        for (int slot = 0; slot < batch.size; slot++) {
            int base = MemoryUtil.memGetInt(batch.pBaseVertex + (long) slot*4);
            int count = MemoryUtil.memGetInt(batch.pElementCount + (long) slot*4);
            long pointer = MemoryUtil.memGetAddress(batch.pElementPointer + (long) slot*Pointer.POINTER_SIZE);
            int selectedCount = selector.selected(slot, selectedRanges);
            if (selectedCount == 0) {
                plan.add(base, count, pointer, flags[slot], false);
                continue;
            }
            var partial = spans[slot];
            if (!plan.addRanges(base, count, pointer, selectedCount,
                    i -> partial.firstQuad(selectedRanges[i]), i -> partial.quadCount(selectedRanges[i]))) {
                return false;
            }
        }
        if (plan.size() > batch.size + EXTRA_SLOTS || plan.ordinaryRuns() > MAX_RUNS) {
            return false;
        }
        return plan.partialIndices() > 0;
    }

    private static void drawPlan(Pair programs, CommandList commands, GlTessellation tessellation,
                                 MultiDrawBatch nativeBatch, Operation<Void> original,
                                 ChunkRenderMatrices matrices, RegionOffset offset) {
        for (int start = 0; start < plan.size();) {
            boolean ordinary = plan.ordinaryAt(start);
            int end = start + 1;
            while (end < plan.size() && plan.ordinaryAt(end) == ordinary) end++;
            ensureSegment(Math.max(end-start, nativeBatch.capacity()));
            plan.copyTo(segment, start, end);
            if (ordinary) {
                drawOrdinary(programs, commands, tessellation, segment, original, matrices, offset);
            } else {
                original.call(commands, tessellation, segment);
            }
            start = end;
        }
    }

    private static void suppressSmallRuns(boolean[] flags, int size) {
        for (int i = 0; i<size;) {
            int start = i++;
            if (!flags[start]) continue;
            while (i<size && flags[i]) i++;
            if (i-start < MIN_SLOTS) Arrays.fill(flags, start, i, false);
        }
    }

    private static int countOrdinaryRuns(boolean[] flags, int size) {
        int count = 0;
        boolean active = false;
        for (int i = 0;i<size;i++) {
            if (flags[i] && !active) count++;
            active = flags[i];
        }
        return count;
    }

    private static MultiDrawBatch copy(MultiDrawBatch batch, int from, int to) {
        int count = to-from;
        ensureSegment(batch.capacity());
        MemoryUtil.memCopy(batch.pBaseVertex + (long)from * 4, segment.pBaseVertex, (long)count * 4);
        MemoryUtil.memCopy(batch.pElementCount + (long)from * 4, segment.pElementCount, (long)count * 4);
        MemoryUtil.memCopy(batch.pElementPointer + (long)from * Pointer.POINTER_SIZE, segment.pElementPointer,
                (long)count * Pointer.POINTER_SIZE);
        segment.size = count;
        return segment;
    }

    private static void ensureSegment(int capacity) {
        if (segment == null || segment.capacity() < capacity) {
            if (segment != null) segment.delete();
            segment = new MultiDrawBatch(capacity);
        }
    }

    private static boolean isExpectedAtlas(GlProgram<IrisChunkShaderInterface> program, int location) {
        int expected = OrdinaryTerrainCertificate.expectedMetalTextureId();
        if (expected <= 0) return false;
        int unit = GL20.glGetUniformi(program.handle(), location);
        if (unit < 0 || unit >= GL11.glGetInteger(GL20.GL_MAX_COMBINED_TEXTURE_IMAGE_UNITS)) return false;
        int previousUnit = GL11.glGetInteger(GL13.GL_ACTIVE_TEXTURE);
        try {
            GL13.glActiveTexture(GL13.GL_TEXTURE0 + unit);
            return GL11.glGetInteger(GL11.GL_TEXTURE_BINDING_2D) == expected;
        } finally {
            GL13.glActiveTexture(previousUnit);
        }
    }

    private record Pair(SodiumTerrainPipeline pipeline, GlProgram<IrisChunkShaderInterface> stock,
                        GlProgram<IrisChunkShaderInterface> ordinary, int stockSampler, int ordinarySampler, long generation) {
        boolean acceptsActiveState() {
            return pipeline.getTerrainSolidFramebuffer().getId() == GL11.glGetInteger(GL30.GL_DRAW_FRAMEBUFFER_BINDING)
                    && stock.handle() == GL11.glGetInteger(GL20.GL_CURRENT_PROGRAM)
                    && isExpectedAtlas(stock, stockSampler);
        }
    }
}
