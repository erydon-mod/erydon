package com.oliver.erydon.client.model;

import com.oliver.erydon.client.pom.ColumnMeshNormalTransport;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.EncodingFormat;
import net.fabricmc.fabric.impl.client.indigo.renderer.mesh.MutableQuadViewImpl;
import net.fabricmc.loader.api.entrypoint.PreLaunchEntrypoint;
import net.minecraft.Bootstrap;
import net.minecraft.SharedConstants;
import net.minecraft.util.Identifier;
import net.minecraft.util.math.Direction;

import java.util.Arrays;
import java.util.Locale;

/** CPU projection only. Excludes sprite discovery, lighting, terrain upload and drawing. */
public final class SynapheiaProjectionBenchmark implements PreLaunchEntrypoint {
    private static final Identifier SOURCE = new Identifier("erydon", "block/aganite");
    private static final Identifier PARTICLE = new Identifier("erydon", "block/aganite_aged");
    private static volatile long checksum;

    private static final class Quad extends MutableQuadViewImpl {
        Quad() { data = new int[EncodingFormat.TOTAL_STRIDE]; }
        @Override public void emitDirectly() { throw new AssertionError("Unexpected emission"); }
    }

    private record Sample(Identifier id, SynapheiaProjection projection, Identifier override,
                          Direction lighting, Direction nominal, int tag, Quad quad) { }

    @Override
    public void onPreLaunch() {
        SharedConstants.createGameVersion();
        Bootstrap.initialize();
        benchmark();
        System.exit(0);
    }

    private static void benchmark() {
        String[] paths = {"aganite_block", "aganite_trim_bronze_slope", "aganite_cornice_georgian",
                "aganite_aged_column_circular_double", "aganite_coping_georgian_grand",
                "aganite_stairs_spiral_large", "aganite_ektabron", "aganite_slope_vertical_layer"};
        var samples = new java.util.ArrayList<Sample>();
        for (String path : paths) {
            Identifier id = new Identifier("erydon", path);
            var projection = SynapheiaProjection.forBlock(id);
            var override = ErydonSlopeModelClassifier.isHandledSlopeId(id) ? PARTICLE : null;
            for (Direction face : Direction.values()) for (int i = 0; i < 8; i++) {
                int tag = switch (i % 4) {
                    case 1 -> ColumnMeshNormalTransport.tag(face.getOpposite());
                    case 2 -> CopingTexturePlane.tag(face);
                    case 3 -> CopingTexturePlane.corniceTag(face);
                    default -> 0;
                };
                Quad quad = new Quad();
                float lo = i == 0 ? -0.25F : 0.0005F;
                float hi = 1F - i / 32F;
                quad.pos(0, lo, lo, 0F).pos(1, hi, lo, 0F).pos(2, hi, hi, 1F).pos(3, lo, hi, 1F);
                samples.add(new Sample(id, projection, override, face, face.getOpposite(), tag, quad));
            }
        }
        Sample[] input = samples.toArray(Sample[]::new);
        int repeats = 1000;
        double[][] timings = new double[2][9];
        for (int trial = -6; trial < timings[0].length; trial++) {
            long first = 0;
            for (int pass = 0; pass < 2; pass++) {
                int mode = (trial + pass) & 1;
                long start = System.nanoTime();
                checksum = run(input, repeats, mode == 1);
                long elapsed = System.nanoTime() - start;
                if (pass == 0) first = checksum;
                else if (first != checksum) throw new AssertionError("Different projection result");
                if (trial >= 0) timings[mode][trial] = (double) elapsed / (repeats * input.length);
            }
        }
        for (var row : timings) Arrays.sort(row);
        System.out.printf(Locale.ROOT, "Synapheia projection median ns/quad, baseline %.2f, prepared %.2f "
                        + "(%d inputs, %d repeats, %d alternating trials, checksum %d)%n",
                timings[0][4], timings[1][4], input.length, repeats, timings[0].length, checksum);
    }

    private static long run(Sample[] input, int repeats, boolean prepared) {
        long value = 0;
        for (int r = 0; r < repeats; r++) for (Sample sample : input) {
            var sprite = prepared ? (sample.override != null ? sample.override : SOURCE)
                    : SynapheiaRepeatBakedModel.resolveOverlaySourceSprite(sample.id, SOURCE, sample.override);
            var face = SynapheiaProjection.face(sample.id, prepared ? sample.projection : null,
                    sample.lighting, sample.nominal, sample.tag);
            value = 31 * value + face.getId() + sprite.hashCode();
            Quad quad = sample.quad;
            var cell = prepared ? SynapheiaCellGeometry.projectSingleCell(face, quad)
                    : SynapheiaCellGeometry.singleCell(face, quad);
            if (cell == null) continue;
            for (int i = 0; i < 4; i++) {
                if (!prepared) quad.uv(i, SynapheiaCellGeometry.u(face, quad, i, cell),
                        SynapheiaCellGeometry.v(face, quad, i, cell));
                value = 31 * value + Float.floatToRawIntBits(quad.u(i));
                value = 31 * value + Float.floatToRawIntBits(quad.v(i));
            }
        }
        return value;
    }
}
