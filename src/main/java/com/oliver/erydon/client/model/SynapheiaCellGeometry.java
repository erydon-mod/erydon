package com.oliver.erydon.client.model;

import net.fabricmc.fabric.api.renderer.v1.mesh.MutableQuadView;
import net.fabricmc.fabric.api.renderer.v1.mesh.QuadView;
import net.minecraft.util.math.Direction;

/** Fast test and UV projection for a quad contained in one world texture cell. */
final class SynapheiaCellGeometry {
    private SynapheiaCellGeometry() {
    }

    static Cell singleCell(Direction face, QuadView quad) {
        if (face == null) {
            return null;
        }
        float minS = Float.POSITIVE_INFINITY;
        float maxS = Float.NEGATIVE_INFINITY;
        float minT = Float.POSITIVE_INFINITY;
        float maxT = Float.NEGATIVE_INFINITY;
        for (int vertex = 0; vertex < 4; vertex++) {
            float s = SpiralStairCtmGeometry.snapToCell(SpiralStairCtmGeometry.textureS(
                    face, quad.x(vertex), quad.y(vertex), quad.z(vertex)));
            float t = SpiralStairCtmGeometry.snapToCell(SpiralStairCtmGeometry.textureT(
                    face, quad.x(vertex), quad.y(vertex), quad.z(vertex)));
            minS = Math.min(minS, s);
            maxS = Math.max(maxS, s);
            minT = Math.min(minT, t);
            maxT = Math.max(maxT, t);
        }
        return singleCell(minS, maxS, minT, maxT);
    }

    /**
     * Read and snap the two in-plane coordinates once. Keep the original atlas UVs
     * intact until all four vertices pass the existing splitter boundary test.
     */
    static Cell projectSingleCell(Direction face, MutableQuadView quad) {
        if (face == null) return null;
        boolean sIsZ = face.getAxis() == Direction.Axis.X;
        boolean tIsZ = face.getAxis() == Direction.Axis.Y;
        float s0 = SpiralStairCtmGeometry.snapToCell(sIsZ ? quad.z(0) : quad.x(0));
        float s1 = SpiralStairCtmGeometry.snapToCell(sIsZ ? quad.z(1) : quad.x(1));
        float s2 = SpiralStairCtmGeometry.snapToCell(sIsZ ? quad.z(2) : quad.x(2));
        float s3 = SpiralStairCtmGeometry.snapToCell(sIsZ ? quad.z(3) : quad.x(3));
        float t0 = SpiralStairCtmGeometry.snapToCell(tIsZ ? quad.z(0) : quad.y(0));
        float t1 = SpiralStairCtmGeometry.snapToCell(tIsZ ? quad.z(1) : quad.y(1));
        float t2 = SpiralStairCtmGeometry.snapToCell(tIsZ ? quad.z(2) : quad.y(2));
        float t3 = SpiralStairCtmGeometry.snapToCell(tIsZ ? quad.z(3) : quad.y(3));
        Cell cell = singleCell(Math.min(Math.min(s0, s1), Math.min(s2, s3)),
                Math.max(Math.max(s0, s1), Math.max(s2, s3)),
                Math.min(Math.min(t0, t1), Math.min(t2, t3)),
                Math.max(Math.max(t0, t1), Math.max(t2, t3)));
        if (cell != null) {
            project(face, quad, 0, cell, s0, t0);
            project(face, quad, 1, cell, s1, t1);
            project(face, quad, 2, cell, s2, t2);
            project(face, quad, 3, cell, s3, t3);
        }
        return cell;
    }

    private static void project(Direction face, MutableQuadView quad, int vertex, Cell cell, float s, float t) {
        quad.uv(vertex, SpiralStairCtmGeometry.u(face, SpiralStairCtmGeometry.clamp01(s - cell.cellS)),
                SpiralStairCtmGeometry.v(face, SpiralStairCtmGeometry.clamp01(t - cell.cellT)));
    }

    private static Cell singleCell(float minS, float maxS, float minT, float maxT) {
        int minCellS = SpiralStairCtmGeometry.floorCell(minS);
        int maxCellS = SpiralStairCtmGeometry.floorCell(
                maxS - SpiralStairCtmGeometry.RANGE_EPSILON);
        int minCellT = SpiralStairCtmGeometry.floorCell(minT);
        int maxCellT = SpiralStairCtmGeometry.floorCell(
                maxT - SpiralStairCtmGeometry.RANGE_EPSILON);
        if (maxCellS < minCellS) {
            maxCellS = minCellS;
        }
        if (maxCellT < minCellT) {
            maxCellT = minCellT;
        }
        return minCellS == maxCellS && minCellT == maxCellT
                ? new Cell(minCellS, minCellT) : null;
    }

    static float u(Direction face, QuadView quad, int vertex, Cell cell) {
        float localS = SpiralStairCtmGeometry.clamp01(
                SpiralStairCtmGeometry.snapToCell(SpiralStairCtmGeometry.textureS(
                        face, quad.x(vertex), quad.y(vertex), quad.z(vertex))) - cell.cellS);
        return SpiralStairCtmGeometry.u(face, localS);
    }

    static float v(Direction face, QuadView quad, int vertex, Cell cell) {
        float localT = SpiralStairCtmGeometry.clamp01(
                SpiralStairCtmGeometry.snapToCell(SpiralStairCtmGeometry.textureT(
                        face, quad.x(vertex), quad.y(vertex), quad.z(vertex))) - cell.cellT);
        return SpiralStairCtmGeometry.v(face, localT);
    }

    static float u(Direction face, SpiralStairCtmGeometry.Vertex vertex, Cell cell) {
        float localS = SpiralStairCtmGeometry.clamp01(
                SpiralStairCtmGeometry.snapToCell(SpiralStairCtmGeometry.textureS(
                        face, vertex.x(), vertex.y(), vertex.z())) - cell.cellS);
        return SpiralStairCtmGeometry.u(face, localS);
    }

    static float v(Direction face, SpiralStairCtmGeometry.Vertex vertex, Cell cell) {
        float localT = SpiralStairCtmGeometry.clamp01(
                SpiralStairCtmGeometry.snapToCell(SpiralStairCtmGeometry.textureT(
                        face, vertex.x(), vertex.y(), vertex.z())) - cell.cellT);
        return SpiralStairCtmGeometry.v(face, localT);
    }

    record Cell(int cellS, int cellT) {
        int offsetX(Direction face) {
            return SpiralStairCtmGeometry.offsetX(face, cellS, cellT);
        }

        int offsetY(Direction face) {
            return SpiralStairCtmGeometry.offsetY(face, cellS, cellT);
        }

        int offsetZ(Direction face) {
            return SpiralStairCtmGeometry.offsetZ(face, cellS, cellT);
        }
    }
}
