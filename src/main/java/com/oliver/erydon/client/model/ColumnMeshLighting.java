package com.oliver.erydon.client.model;

import com.oliver.erydon.block.StoneLightOcclusion;
import com.oliver.erydon.client.pom.ColumnMeshNormalTransport;
import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.minecraft.block.BlockState;
import net.minecraft.block.enums.BlockHalf;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.world.BlockRenderView;
import net.minecraft.world.LightType;
import net.minecraft.world.chunk.light.ChunkLightProvider;

import java.util.ArrayList;
import java.util.List;

/** World-light sampling for shaped meshes, scoped to their synchronous block emission. */
public final class ColumnMeshLighting {
    private static final int FULL_BRIGHT = 0x00F000F0;
    private static final int CAP_CENTRE = 1;
    private static final int CAP_X = 2;
    private static final int CAP_Z = 4;
    private static final int CAP_CORNER = 8;
    private static final ThreadLocal<Stack> CURRENT = new ThreadLocal<>();

    private ColumnMeshLighting() { }

    /** Returns the depth to restore in a finally block; null-world inventory/probe draws stay native. */
    public static int push(BlockRenderView world, BlockPos pos) {
        return push(world, pos, false, null);
    }

    static int pushPlinth(BlockRenderView world, BlockPos pos) {
        return push(world, pos, true, null);
    }

    static int pushRoof(BlockRenderView world, BlockPos pos, BlockHalf half) {
        return push(world, pos, false, half == BlockHalf.TOP ? Direction.DOWN : Direction.UP);
    }

    private static int push(BlockRenderView world, BlockPos pos, boolean plinth, Direction roofFace) {
        Stack stack = CURRENT.get();
        if ((world == null || pos == null) && (stack == null || stack.depth == 0)) return -1;
        if (stack == null) { stack = new Stack(); CURRENT.set(stack); }
        int previous = stack.depth;
        if (stack.frames.size() == previous) stack.frames.add(new Frame());
        Frame frame = stack.frames.get(stack.depth++);
        frame.world = pos == null ? null : world;
        frame.plinth = plinth;
        frame.roofFace = roofFace;
        if (pos != null) {
            frame.x = pos.getX(); frame.y = pos.getY(); frame.z = pos.getZ();
        }
        frame.validSamples = 0;
        frame.validCapStates = 0;
        frame.validCapConnections = 0;
        frame.sampleCount = 0;
        frame.ownerChecked = false;
        frame.ownerEmissive = false;
        frame.roofChecked = false;
        frame.roofExposed = false;
        return previous;
    }

    /** Releases world/quad references on normal completion and renderer/world-query failures alike. */
    public static void restore(int previousDepth) {
        if (previousDepth == -1) return;
        Stack stack = CURRENT.get();
        if (stack == null && previousDepth == 0) return;
        if (stack == null || previousDepth < 0 || previousDepth > stack.depth)
            throw new IllegalArgumentException("Invalid column lighting scope");
        while (stack.depth > previousDepth) {
            Frame frame = stack.frames.get(--stack.depth);
            frame.world = null;
            while (frame.quadDepth > 0) frame.quads.get(--frame.quadDepth).quad = null;
        }
    }

    public static boolean hasScope() { return frame() != null; }

    /** Renderer entry bookkeeping only: sampling occurs at the flat native-light max operation. */
    public static void beginQuad(QuadView quad, boolean flatNonEmissive) {
        Frame frame = frame();
        if (frame == null) return;
        if (frame.quads.size() == frame.quadDepth) frame.quads.add(new QuadState());
        QuadState state = frame.quads.get(frame.quadDepth++);
        state.quad = quad;
        state.vertex = 0;
        state.eligible = flatNonEmissive && ColumnMeshNormalTransport.isColumn(quad.tag());
        state.cap = frame.plinth && state.eligible ? quad.cullFace() : null;
        state.roof = frame.roofFace != null && quad.nominalFace() == frame.roofFace && quad.cullFace() == null;
        state.authoredBlockLight = 0;
        // Validate the complete quad before changing any lightmap corner.
        if (state.eligible || state.roof) for (int vertex = 0; vertex < 4; vertex++) {
            if (!coordinate(quad.x(vertex)) || !coordinate(quad.y(vertex)) || !coordinate(quad.z(vertex))) {
                state.eligible = false;
                state.roof = false;
                break;
            }
            if (state.roof) state.authoredBlockLight |= (quad.lightmap(vertex) & 255) << (vertex * 8);
        }
    }

    public static void endQuad(QuadView quad) {
        finishQuad(quad, null, true);
    }

    public static void finishQuad(MutableQuadView quad, boolean emissive) {
        finishQuad(quad, quad, emissive);
    }

    private static void finishQuad(QuadView quad, MutableQuadView mutable, boolean emissive) {
        Frame frame = frame();
        if (frame == null || frame.quadDepth == 0) return;
        QuadState state = frame.quads.get(frame.quadDepth - 1);
        if (state.quad == quad) {
            state.quad = null;
            frame.quadDepth--;
            if (state.roof && !emissive && mutable != null && frame.roofExposed() && !frame.ownerEmissive()) {
                // Native inset shading blends the light inside and outside a sloped face.
                // Keep native sky and AO, but use only the exposed plane for block light.
                int dy = frame.roofFace.getOffsetY();
                for (int vertex = 0; vertex < 4; vertex++) {
                    int exposed = frame.capLight(quad.x(vertex) - .5, dy, quad.z(vertex) - .5) & 255;
                    int authored = (state.authoredBlockLight >>> (vertex * 8)) & 255;
                    mutable.lightmap(vertex, (quad.lightmap(vertex) & ~255) | Math.max(exposed, authored));
                }
            }
        }
    }

    /** Replacement for only the native flat-light floor; -1 retains the renderer's original floor. */
    public static int next() {
        Frame frame = frame();
        if (frame == null || frame.quadDepth == 0) return -1;
        QuadState state = frame.quads.get(frame.quadDepth - 1);
        if (!state.eligible || state.vertex >= 4) return -1;
        QuadView quad = state.quad;
        int vertex = state.vertex++;
        if (frame.ownerEmissive()) return FULL_BRIGHT;
        double x = quad.x(vertex) - .5, z = quad.z(vertex) - .5;
        if (state.cap == Direction.UP || state.cap == Direction.DOWN) {
            return frame.capLight(x, state.cap.getOffsetY(), z);
        }
        double y = quad.y(vertex) - .5;
        int ix = (int) Math.floor(x), iy = (int) Math.floor(y), iz = (int) Math.floor(z);
        double fx = x - ix, fy = y - iy, fz = z - iz;
        double block = 0, sky = 0;
        for (int dx = 0; dx <= 1; dx++) for (int dy = 0; dy <= 1; dy++) for (int dz = 0; dz <= 1; dz++) {
            double weight = (dx == 0 ? 1 - fx : fx) * (dy == 0 ? 1 - fy : fy) * (dz == 0 ? 1 - fz : fz);
            if (weight == 0) continue;
            int light = frame.sample(ix + dx, iy + dy, iz + dz);
            block += (light & 255) * weight;
            sky += (light >>> 16) * weight;
        }
        return (int) Math.round(block) | ((int) Math.round(sky) << 16);
    }

    // A clipped cell is in 0..1. The wider finite interval also tolerates boundary round-off,
    // while keeping all eight interpolation centers inside the same reusable 3x3x3 lattice.
    private static boolean coordinate(float value) { return Float.isFinite(value) && value >= -.5f && value < 1.5f; }

    static int sampleCount() { Frame frame = frame(); return frame == null ? 0 : frame.sampleCount; }

    private static Frame frame() {
        Stack stack = CURRENT.get();
        if (stack == null || stack.depth == 0) return null;
        Frame frame = stack.frames.get(stack.depth - 1);
        return frame.world == null ? null : frame;
    }

    private static final class Stack {
        final List<Frame> frames = new ArrayList<>(1);
        int depth;
    }

    private static final class QuadState {
        QuadView quad;
        Direction cap;
        int vertex, authoredBlockLight;
        boolean eligible, roof;
    }

    private static final class Frame {
        final int[] samples = new int[27];
        final BlockState[] capStates = new BlockState[27];
        final byte[] capConnections = new byte[8];
        final BlockPos.Mutable cursor = new BlockPos.Mutable();
        final BlockPos.Mutable nextCursor = new BlockPos.Mutable();
        final List<QuadState> quads = new ArrayList<>(1);
        BlockRenderView world;
        Direction roofFace;
        int x, y, z, validSamples, sampleCount, quadDepth, validCapStates, validCapConnections;
        boolean plinth, ownerChecked, ownerEmissive, roofChecked, roofExposed;

        boolean roofExposed() {
            if (!roofChecked) {
                int dy = roofFace.getOffsetY();
                BlockState neighbour = capState(0, dy, 0);
                cursor.set(x, y + dy, z);
                // Light can reach a ramp from the side beneath a solid overhang.
                roofExposed = !neighbour.isOpaqueFullCube(world, cursor)
                        && !StoneLightOcclusion.blocksFace(neighbour, roofFace.getOpposite());
                roofChecked = true;
            }
            return roofExposed;
        }

        boolean ownerEmissive() {
            if (!ownerChecked) {
                cursor.set(x, y, z);
                ownerEmissive = world.getBlockState(cursor).hasEmissiveLighting(world, cursor);
                ownerChecked = true;
            }
            return ownerEmissive;
        }

        int capLight(double x, int dy, double z) {
            int dx = x < 0 ? -1 : 1;
            int dz = z < 0 ? -1 : 1;
            double fx = Math.abs(x);
            double fz = Math.abs(z);
            int connected = capConnections(dx, dy, dz);
            double block = 0, sky = 0, total = 0;
            for (int corner = 0; corner < 4; corner++) {
                if ((connected & (1 << corner)) == 0) continue;
                boolean alongX = (corner & 1) != 0;
                boolean alongZ = (corner & 2) != 0;
                double weight = (alongX ? fx : 1 - fx) * (alongZ ? fz : 1 - fz);
                if (weight == 0) continue;
                int light = sample(alongX ? dx : 0, dy, alongZ ? dz : 0);
                block += (light & 255) * weight;
                sky += (light >>> 16) * weight;
                total += weight;
            }
            // The cap blends only exposed cells in the same connected part of the stencil.
            // For a shared vertex on an open seam both owners see the same component and weights.
            return total == 0 ? sample(0, dy, 0) : (int) Math.round(block / total) | ((int) Math.round(sky / total) << 16);
        }

        private int capConnections(int dx, int dy, int dz) {
            int index = (dy > 0 ? 4 : 0) | (dx > 0 ? 2 : 0) | (dz > 0 ? 1 : 0);
            int bit = 1 << index;
            if ((validCapConnections & bit) == 0) {
                Direction alongX = dx > 0 ? Direction.EAST : Direction.WEST;
                Direction alongZ = dz > 0 ? Direction.SOUTH : Direction.NORTH;
                boolean xOpen = transmits(0, dy, 0, alongX);
                boolean zOpen = transmits(0, dy, 0, alongZ);
                boolean xToCorner = transmits(dx, dy, 0, alongZ);
                boolean zToCorner = transmits(0, dy, dz, alongX);
                boolean cornerOpen = (xOpen && xToCorner) || (zOpen && zToCorner);
                capConnections[index] = (byte) (CAP_CENTRE
                        | (xOpen || cornerOpen && xToCorner ? CAP_X : 0)
                        | (zOpen || cornerOpen && zToCorner ? CAP_Z : 0)
                        | (cornerOpen ? CAP_CORNER : 0));
                validCapConnections |= bit;
            }
            return capConnections[index];
        }

        private boolean transmits(int dx, int dy, int dz, Direction face) {
            int nextX = dx + face.getOffsetX();
            int nextZ = dz + face.getOffsetZ();
            BlockState from = capState(dx, dy, dz);
            BlockState to = capState(nextX, dy, nextZ);
            if (from.isAir() && to.isAir()) return true;
            cursor.set(x + dx, y + dy, z + dz);
            nextCursor.set(x + nextX, y + dy, z + nextZ);
            int opacity = Math.max(from.getOpacity(world, cursor), to.getOpacity(world, nextCursor));
            return ChunkLightProvider.getRealisticOpacity(world, from, cursor, to, nextCursor, face, opacity) < 15;
        }

        private BlockState capState(int dx, int dy, int dz) {
            int index = sampleIndex(dx, dy, dz);
            int bit = 1 << index;
            if ((validCapStates & bit) == 0) {
                capStates[index] = world.getBlockState(cursor.set(x + dx, y + dy, z + dz));
                validCapStates |= bit;
            }
            return capStates[index];
        }

        int sample(int dx, int dy, int dz) {
            int index = sampleIndex(dx, dy, dz);
            int bit = 1 << index;
            if ((validSamples & bit) == 0) {
                cursor.set(x + dx, y + dy, z + dz);
                BlockState state = (validCapStates & bit) == 0 ? world.getBlockState(cursor) : capStates[index];
                int block = Math.max(world.getLightLevel(LightType.BLOCK, cursor), state.getLuminance());
                int sky = world.getLightLevel(LightType.SKY, cursor);
                samples[index] = Math.max(0, Math.min(15, block)) * 16 | (Math.max(0, Math.min(15, sky)) * 16 << 16);
                validSamples |= bit;
                sampleCount++;
            }
            return samples[index];
        }

        private static int sampleIndex(int dx, int dy, int dz) {
            return (dx + 1) * 9 + (dy + 1) * 3 + dz + 1;
        }
    }
}
