package com.oliver.erydon.block;

import com.oliver.erydon.block.ArchRomanesqueBlock.Arrangement;
import net.minecraft.util.function.BooleanBiFunction;
import net.minecraft.util.math.Direction;
import net.minecraft.util.shape.VoxelShape;
import net.minecraft.util.shape.VoxelShapes;

import java.lang.invoke.MethodHandles;
import java.lang.invoke.VarHandle;
import java.util.Arrays;
import java.util.function.Function;
import java.util.function.UnaryOperator;

/** Opt-in experiment reusing only fixed, class-owned arch geometry. */
final class ArchShapeTransformSharing {
    static final boolean ENABLED = Boolean.parseBoolean(System.getProperty("erydon.perf.share_arch_shape_transforms", "true"));
    static final boolean VERIFY = Boolean.getBoolean("erydon.perf.verify_arch_shape_transforms");
    private static final VarHandle SHAPE_SLOT = MethodHandles.arrayElementVarHandle(VoxelShape[].class);

    private ArchShapeTransformSharing() {}

    static VoxelShape shapeAt(VoxelShape[] shapes, int index) {
        return (VoxelShape) SHAPE_SLOT.getAcquire(shapes, index);
    }

    static void publish(VoxelShape[] shapes, int index, VoxelShape shape) {
        SHAPE_SLOT.setRelease(shapes, index, shape);
    }

    static void verifyEquivalent(VoxelShape candidate, VoxelShape reference, String key) {
        // Check both occupied volumes and the exact coordinates and order of the returned boxes.
        if (VoxelShapes.matchesAnywhere(candidate, reference, BooleanBiFunction.NOT_SAME)
                || !candidate.getBoundingBoxes().equals(reference.getBoundingBoxes())) {
            throw new IllegalStateException("Arch transform differs from original: " + key);
        }
    }

    static final class Legacy {
        private final String name;
        private final VoxelShape[] finalShapes;
        private final Function<Arrangement, VoxelShape> north;
        private final UnaryOperator<VoxelShape> quarterTurn;
        // At most four retained intermediate shapes per family, only for the latest arrangement.
        private final VoxelShape[] rotationPrefix = new VoxelShape[4];
        private Arrangement previousArrangement;
        private int largestComputedTurn;

        Legacy(String name, VoxelShape[] finalShapes, Function<Arrangement, VoxelShape> north,
               UnaryOperator<VoxelShape> quarterTurn) {
            this.name = name;
            this.finalShapes = finalShapes;
            this.north = north;
            this.quarterTurn = quarterTurn;
        }

        VoxelShape shape(Arrangement arrangement, Direction facing, int turns, boolean reflected, int index) {
            VoxelShape cached = shapeAt(finalShapes, index);
            if (cached != null) return cached;
            synchronized (this) {
                cached = shapeAt(finalShapes, index);
                if (cached != null) return cached;

                if (previousArrangement != arrangement) {
                    VoxelShape base = north.apply(arrangement);
                    Arrays.fill(rotationPrefix, null);
                    rotationPrefix[0] = base;
                    previousArrangement = arrangement;
                    largestComputedTurn = 0;
                }
                while (largestComputedTurn < turns) {
                    VoxelShape previous = rotationPrefix[largestComputedTurn];
                    rotationPrefix[largestComputedTurn + 1] = rotationPrefix[0].isEmpty()
                            ? previous : quarterTurn.apply(previous);
                    largestComputedTurn++;
                }

                VoxelShape result = finish(rotationPrefix[turns], arrangement, facing, reflected);
                if (VERIFY) {
                    VoxelShape reference = north.apply(arrangement);
                    if (!reference.isEmpty()) {
                        for (int turn = 0; turn < turns; turn++) {
                            reference = quarterTurn.apply(reference);
                        }
                    }
                    verifyEquivalent(result, finish(reference, arrangement, facing, reflected),
                            name + " " + arrangement + " " + facing + " reflected=" + reflected);
                }
                publish(finalShapes, index, result);
                return result;
            }
        }

        private static VoxelShape finish(VoxelShape rotated, Arrangement arrangement, Direction facing, boolean reflected) {
            if (reflected) rotated = ArchRomanesqueBlock.reflectWorldShape(rotated, facing, arrangement.hasTopLarge());
            return rotated.simplify();
        }
    }
}
